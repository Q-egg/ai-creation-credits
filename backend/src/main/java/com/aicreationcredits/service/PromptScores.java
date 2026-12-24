package com.aicreationcredits.service;

import cn.hutool.crypto.digest.DigestUtil;
import com.aicreationcredits.client.PromptRewriteClient;
import com.aicreationcredits.client.ProviderFailure;
import com.aicreationcredits.config.PromptRewriteProperties;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Slf4j
@Service
@RequiredArgsConstructor
public class PromptScores {
    private final PromptRewriteProperties properties;
    private final PromptRewriteClient client;
    private final ModelCalls calls;
    private final RedissonClient redisson;
    private final StringRedisTemplate redis;
    private final Cache<String, Integer> local = Caffeine.newBuilder()
            .maximumSize(4096).expireAfterWrite(5, TimeUnit.MINUTES).build();
    private final ConcurrentHashMap<String, CompletableFuture<Integer>> flights = new ConcurrentHashMap<>();

    String version() {
        return properties.getModel() + ":" + properties.getScoreVersion();
    }

    // SingleFlight 只合并同一用户的相同评分。null 表示本次按长度估价，不写入评分缓存。
    Integer level(long userId, String prompt) {
        if (!properties.isConfigured()) return null;
        String key = "image:score:" + userId + ":" + version() + ":" + DigestUtil.sha256Hex(prompt);
        Integer cached = local.getIfPresent(key);
        if (cached != null) return cached;
        CompletableFuture<Integer> mine = new CompletableFuture<>();
        CompletableFuture<Integer> owner = flights.putIfAbsent(key, mine);
        int wait = properties.getTimeoutSeconds() + 4;
        try {
            if (owner != null) return owner.get(wait, TimeUnit.SECONDS);
            Integer level = local.getIfPresent(key);
            if (level == null) level = load(key, userId, prompt, wait);
            if (level != null) local.put(key, level);
            mine.complete(level);
            return level;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return null;
        } catch (ExecutionException | TimeoutException | RuntimeException e) {
            log.warn("评分暂不可用，按长度估价，error={}", ProviderFailure.describe(e));
            return null;
        } finally {
            if (owner == null) {
                mine.complete(null);
                flights.remove(key, mine);
            }
        }
    }

    private Integer load(String key, long userId, String prompt, int wait) throws InterruptedException {
        String cached = redis.opsForValue().get(key);
        if (cached != null) return Integer.valueOf(cached);
        RLock lock = redisson.getLock(key + ":lock");
        boolean acquired = lock.tryLock(wait, wait + 2L, TimeUnit.SECONDS);
        try {
            cached = redis.opsForValue().get(key);
            if (cached != null) return Integer.valueOf(cached);
            if (!acquired) return null;
            Integer level = ImagePricingService.scoredLevel(calls.text("score", userId, null, () -> client.score(prompt)));
            if (level == null || !lock.isHeldByCurrentThread()) return null;
            if (Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(key, level.toString(), 30, TimeUnit.MINUTES))) {
                return level;
            }
            return Integer.valueOf(redis.opsForValue().get(key));
        } finally {
            if (acquired && lock.isHeldByCurrentThread()) lock.unlock();
        }
    }
}
