package com.aicreationcredits.service;

import com.aicreationcredits.client.PromptRewriteClient;
import com.aicreationcredits.config.PromptRewriteProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PromptScoresTest {
    private final PromptRewriteProperties properties = new PromptRewriteProperties();
    private final PromptRewriteClient client = mock(PromptRewriteClient.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final RLock lock = mock(RLock.class);
    private final RedissonClient redisson = mock(RedissonClient.class);
    private final ModelCalls calls = mock(ModelCalls.class);
    private final PromptScores scores = new PromptScores(properties, client, calls, redisson, redis);
    private final ObjectMapper json = new ObjectMapper();

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() throws Exception {
        properties.setApiKey("local-only");
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(), anyString(), anyLong(), any())).thenReturn(true);
        when(redisson.getLock(anyString())).thenReturn(lock);
        when(lock.tryLock(anyLong(), anyLong(), any())).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);
        when(calls.text(eq("score"), anyLong(), isNull(), any())).thenAnswer(call ->
                call.getArgument(3, Supplier.class).get());
    }

    @Test
    void concurrentMissAndLocalReuseShareOneInference() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        when(client.score("雨后")).thenReturn(json.readTree("[2,2,2,2,2]"));
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return scores.level(7, "雨后");
                }));
            }
            start.countDown();
            for (Future<Integer> result : results) assertEquals(3, result.get(3, TimeUnit.SECONDS));
            assertEquals(3, scores.level(7, "雨后"));
            verify(client).score("雨后");
            scores.level(8, "雨后");
            properties.setScoreVersion("2");
            scores.level(7, "雨后");
            verify(client, times(3)).score("雨后");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void doubleCheckReusesAnotherInstanceResult() {
        when(redis.opsForValue().get(anyString())).thenReturn(null, "4");
        assertEquals(4, scores.level(7, "雨后"));
        verifyNoInteractions(client);
        verify(lock).unlock();
    }

    @Test
    void expiredOwnerCannotPublishOrUnlockAndFallbackIsNotCached() throws Exception {
        when(client.score("雨后")).thenReturn(json.readTree("[1,1,1,1,1]"));
        when(lock.isHeldByCurrentThread()).thenReturn(false);
        assertNull(scores.level(7, "雨后"));
        verify(lock, never()).unlock();
        verify(redis.opsForValue(), never()).setIfAbsent(anyString(), anyString(), anyLong(), any());
        when(lock.isHeldByCurrentThread()).thenReturn(true);
        assertEquals(2, scores.level(7, "雨后"));
        verify(client, times(2)).score("雨后");
    }
}
