package com.aicreationcredits.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class ModelLimits {
    private final TrafficProtection traffic;
    private final StringRedisTemplate redis;
    private volatile Map<String, Integer> rules = Map.of();

    // 管理端可一次 HSET 多条规则。删除覆盖值即恢复配置，非法批次不替换当前规则。
    @Scheduled(fixedDelay = 3000)
    public void refresh() {
        try {
            Map<String, Integer> next = new HashMap<>();
            redis.<String, String>opsForHash().entries("zx:limits").forEach((key, raw) -> {
                int value = Integer.parseInt(raw);
                if (value < 1 || value > 100000000) throw new IllegalArgumentException(key);
                next.put(key, value);
            });
            if (!next.equals(rules)) {
                traffic.apply(next);
                rules = Map.copyOf(next);
            }
        } catch (DataAccessException | IllegalArgumentException e) {
            log.warn("流量规则未更新，沿用上次配置");
        }
    }

    public int limit(String scope, String metric, int defaultValue) {
        Map<String, Integer> current = rules;
        String stage = scope.split(":", 2)[0];
        return current.getOrDefault(scope + "." + metric, current.getOrDefault(stage + "." + metric, defaultValue));
    }
}
