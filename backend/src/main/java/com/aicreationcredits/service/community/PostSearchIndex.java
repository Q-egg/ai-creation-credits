package com.aicreationcredits.service.community;

import com.aicreationcredits.mapper.PostSearchMapper;
import com.aicreationcredits.mapper.PostSearchMapper.Document;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.redisson.client.RedisException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import lombok.extern.slf4j.Slf4j;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
public class PostSearchIndex {
    private static final int MAX_HITS = 1000;
    private final PostSearchMapper posts;
    private final ObjectMapper json;
    private final RedissonClient redis;
    private final RestTemplate http;
    private final String index;

    public PostSearchIndex(PostSearchMapper posts, ObjectMapper json, RedissonClient redis,
                           RestTemplateBuilder builder,
                           @Value("${ai-creation-credits.search.url:}") String url,
                           @Value("${ai-creation-credits.search.api-key:}") String apiKey) {
        this.posts = posts;
        this.json = json;
        this.redis = redis;
        index = url.isBlank() ? "" : url.replaceAll("/+$", "") + "/zx-posts-v1";
        if (!apiKey.isBlank()) builder = builder.defaultHeader(HttpHeaders.AUTHORIZATION, "ApiKey " + apiKey);
        http = builder.setConnectTimeout(Duration.ofSeconds(1)).setReadTimeout(Duration.ofSeconds(3)).build();
    }

    // 只把候选编号交给 MySQL。节点故障、结果截断或没有候选时走原有检索。
    public List<Long> find(String[] keywords) {
        if (index.isEmpty()) return null;
        List<Object> terms = new ArrayList<>();
        for (String term : keywords) {
            String escaped = term.replace("\\", "\\\\").replace("*", "\\*").replace("?", "\\?");
            terms.add(Map.of("bool", Map.of("should", List.of(
                    Map.of("multi_match", Map.of("query", term, "type", "phrase",
                            "fields", List.of("title^3", "topics^2", "author", "body", "prompts"))),
                    Map.of("wildcard", Map.of("literal", Map.of("value", "*" + escaped + "*", "case_insensitive", true)))))));
        }
        try {
            JsonNode response = http.postForObject(index + "/_search", Map.of("_source", false, "size", MAX_HITS,
                    "query", Map.of("bool", Map.of("must", terms))), JsonNode.class);
            if (response == null || response.path("timed_out").asBoolean()
                    || response.at("/_shards/failed").asInt() > 0) return null;
            JsonNode hits = response.at("/hits/hits");
            if (hits.isEmpty() || hits.size() >= MAX_HITS) return null;
            List<Long> ids = new ArrayList<>();
            hits.forEach(hit -> ids.add(hit.path("_id").asLong()));
            return ids;
        } catch (RestClientException unavailable) {
            return null;
        }
    }

    @Scheduled(initialDelay = 2000, fixedDelayString = "${ai-creation-credits.search.interval-ms:5000}")
    public void sync() {
        if (index.isEmpty()) return;
        RLock lock = redis.getLock("community:search:sync");
        boolean acquired = false;
        try {
            acquired = lock.tryLock();
            if (!acquired) return;
            ensureIndex();
            List<Document> docs = posts.pending();
            if (docs.isEmpty()) return;
            StringBuilder batch = new StringBuilder();
            for (Document doc : docs) {
                boolean remove = doc.getTitle() == null;
                batch.append(json.writeValueAsString(Map.of(remove ? "delete" : "index",
                        Map.of("_id", Long.toString(doc.getId()), "version", doc.getVersion(),
                                "version_type", "external_gte")))).append('\n');
                if (!remove) {
                    var fields = json.createObjectNode().put("title", doc.getTitle()).put("body", doc.getBody())
                            .put("topics", doc.getTopics()).put("author", doc.getAuthor());
                    if (doc.getPrompts() != null) fields.set("prompts", json.readTree(doc.getPrompts()));
                    batch.append(fields).append('\n');
                }
            }
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.parseMediaType("application/x-ndjson;charset=UTF-8"));
            JsonNode response = http.postForObject(index + "/_bulk?refresh=wait_for",
                    new HttpEntity<>(batch.toString(), headers), JsonNode.class);
            if (response != null && !response.path("errors").asBoolean(true) && lock.isHeldByCurrentThread()) {
                posts.indexed(docs);
            }
        } catch (RestClientException | JsonProcessingException | RedisException unavailable) {
            log.warn("搜索索引更新延后，本轮变更仍由数据库检索");
        } finally {
            if (acquired && lock.isHeldByCurrentThread()) lock.unlock();
        }
    }

    private void ensureIndex() {
        try {
            http.headForHeaders(index);
        } catch (HttpClientErrorException.NotFound missing) {
            Map<String, Object> text = Map.of("type", "text", "copy_to", "literal");
            Map<String, Object> fields = Map.of("title", text, "body", text, "author", text, "topics", text,
                    "prompts", text, "literal", Map.of("type", "wildcard"));
            http.put(index, Map.of("settings", Map.of("number_of_replicas", 0),
                    "mappings", Map.of("dynamic", "strict", "properties", fields)));
            posts.rebuild();
        }
    }
}
