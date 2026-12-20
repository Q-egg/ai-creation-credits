package com.aicreationcredits.client;

import com.aicreationcredits.config.PromptRewriteProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

@Slf4j
@Component
public class PromptRewriteClient {

    private final PromptRewriteProperties properties;
    private final ObjectMapper objectMapper;
    private final RestTemplate http;

    public PromptRewriteClient(PromptRewriteProperties properties, ObjectMapper objectMapper,
                               ProviderRequestFactory factory) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.http = factory.create(3, properties.getTimeoutSeconds());
    }

    public String rewritePrompt(String original) {
        return complete(properties.systemPromptOrDefault(), "【待改写提示词】\n<<<\n" + original + "\n>>>", 0.7);
    }

    public JsonNode score(String original) {
        if (!properties.isConfigured()) {
            return null;
        }
        String system = "仅分析用户给出的生图提示词，重复要求只计一次。依次评估主体（数量、动作、互动）、"
                + "场景（环境、层次）、构图（视角、位置）、细节（材质、光影）、文字（内容、排版）。"
                + "每项为整数，0 无要求，1 单一要求，2 多项独立，3 多项关联，4 需精确协调多项约束。"
                + "只返回 JSON 数组 [主体分,场景分,构图分,细节分,文字分]。";
        long start = System.nanoTime();
        try {
            return objectMapper.readTree(complete(system, original, 0));
        } catch (RestClientException | JsonProcessingException e) {
            log.warn("提示词评分失败，按长度估价，elapsedMs={}，error={}",
                    (System.nanoTime() - start) / 1_000_000, ProviderFailure.describe(e));
            return null;
        }
    }

    private String complete(String system, String text, double temperature) {
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("model", properties.getModel());
        payload.put("temperature", temperature);
        payload.put("max_tokens", 1200);
        ArrayNode messages = payload.putArray("messages");
        messages.addObject().put("role", "system").put("content", system);
        messages.addObject().put("role", "user").put("content", text);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(properties.getApiKey());

        JsonNode response = http.postForObject(properties.getBaseUrl() + "/chat/completions",
                new HttpEntity<>(payload, headers), JsonNode.class);
        String content = response == null ? "" : response.at("/choices/0/message/content").textValue();
        if (!StringUtils.hasText(content)) {
            throw new ProviderFailure("提示词处理返回为空");
        }
        return content;
    }
}
