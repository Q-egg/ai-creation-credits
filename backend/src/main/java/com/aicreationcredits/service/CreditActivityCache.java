package com.aicreationcredits.service;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONException;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.aicreationcredits.vo.CreditActivityVO;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.RequiredArgsConstructor;
import lombok.Value;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import javax.annotation.PreDestroy;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import static com.aicreationcredits.constants.CreditConstants.*;
import static com.aicreationcredits.constants.RedisConstants.*;
import static com.aicreationcredits.infra.Transactions.afterCommit;

@Slf4j
@Component
@RequiredArgsConstructor
public class CreditActivityCache {

    // 只向仍有效的活动写入资格。与下架删除、到期失效并发时不能重建旧缓存。
    private static final DefaultRedisScript<Long> MARK_ELIGIBLE = new DefaultRedisScript<>(
            "if redis.call('HEXISTS', KEYS[1], 'points') == 1 then " +
            "return redis.call('HSET', KEYS[1], ARGV[1], '1') end return 0", Long.class);

    private final StringRedisTemplate redis;
    private final Cache<String, ActivityList> localList = Caffeine.newBuilder().maximumSize(1)
            .expireAfterWrite(CREDIT_ACTIVITY_LOCAL_TTL_SECONDS, TimeUnit.SECONDS).build();
    private final ExecutorService refreshExecutor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean refreshing = new AtomicBoolean();
    private final Object listRebuildLock = new Object();

    public List<CreditActivityVO> getActivities(Supplier<List<CreditActivityVO>> loadFromDatabase) {
        ActivityList cached = localList.get(CREDIT_ACTIVITY_CACHE_KEY, key -> readActivities());
        if (cached == null) {
            synchronized (listRebuildLock) {
                cached = localList.getIfPresent(CREDIT_ACTIVITY_CACHE_KEY);
                if (cached == null) {
                    cached = rebuildActivities(loadFromDatabase);
                }
            }
        }
        if (cached.isExpired()) {
            refreshInBackground(loadFromDatabase);
        }
        return cached.getActivities();
    }

    public void eligibleAfterCommit(long activityId, long userId) {
        afterCommit(() -> {
            try {
                redis.execute(MARK_ELIGIBLE, Collections.singletonList(CREDIT_SECKILL_KEY_PREFIX + activityId),
                        Long.toString(userId));
            } catch (DataAccessException e) {
                log.warn("资格缓存失败，领取时查库，activityId={}, userId={}", activityId, userId, e);
            }
        });
    }

    public void refreshAfterChange(Supplier<List<CreditActivityVO>> loadFromDatabase) {
        afterCommit(() -> refreshActivity(loadFromDatabase));
    }

    private void refreshActivity(Supplier<List<CreditActivityVO>> loadFromDatabase) {
        synchronized (listRebuildLock) {
            try {
                rebuildActivities(loadFromDatabase);
            } catch (DataAccessException e) {
                log.warn("重查活动列表失败，清理活动缓存", e);
                evictRedisList();
                localList.invalidate(CREDIT_ACTIVITY_CACHE_KEY);
            }
        }
    }

    private ActivityList readActivities() {
        try {
            String json = redis.opsForValue().get(CREDIT_ACTIVITY_CACHE_KEY);
            if (StrUtil.isBlank(json)) {
                return null;
            }
            // 兼容上一版本写入的列表，先返回旧值，再异步刷新为新格式。
            if (json.startsWith("[")) {
                return new ActivityList(JSONUtil.toList(json, CreditActivityVO.class), 0);
            }
            JSONObject entry = JSONUtil.parseObj(json);
            JSONArray activities = entry.getJSONArray("activities");
            Long expiresAt = entry.getLong("expiresAt");
            if (activities != null && expiresAt != null) {
                return new ActivityList(activities.toList(CreditActivityVO.class), expiresAt);
            }
        } catch (DataAccessException | JSONException e) {
            log.warn("读取活动列表缓存失败，查询数据库", e);
        }
        return null;
    }

    private ActivityList rebuildActivities(Supplier<List<CreditActivityVO>> loadFromDatabase) {
        List<CreditActivityVO> activities = loadFromDatabase.get();
        long freshSeconds = CREDIT_ACTIVITY_REDIS_TTL_SECONDS
                + ThreadLocalRandom.current().nextLong(CREDIT_ACTIVITY_TTL_JITTER_SECONDS + 1);
        ActivityList entry = new ActivityList(activities, System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(freshSeconds));
        try {
            redis.opsForValue().set(CREDIT_ACTIVITY_CACHE_KEY, JSONUtil.toJsonStr(entry),
                    freshSeconds + CREDIT_ACTIVITY_STALE_GRACE_SECONDS, TimeUnit.SECONDS);
        } catch (DataAccessException | JSONException e) {
            log.warn("写入活动列表缓存失败", e);
            evictRedisList();
        }
        localList.put(CREDIT_ACTIVITY_CACHE_KEY, entry);
        return entry;
    }

    private void refreshInBackground(Supplier<List<CreditActivityVO>> loadFromDatabase) {
        if (!refreshing.compareAndSet(false, true)) {
            return;
        }
        try {
            refreshExecutor.execute(() -> {
                try {
                    synchronized (listRebuildLock) {
                        ActivityList previous = localList.getIfPresent(CREDIT_ACTIVITY_CACHE_KEY);
                        if (previous == null || previous.isExpired()) {
                            rebuildActivities(loadFromDatabase);
                        }
                    }
                } catch (DataAccessException e) {
                    log.warn("异步刷新活动缓存失败，继续使用旧列表", e);
                } finally {
                    refreshing.set(false);
                }
            });
        } catch (RejectedExecutionException e) {
            refreshing.set(false);
        }
    }

    private void evictRedisList() {
        try {
            redis.delete(CREDIT_ACTIVITY_CACHE_KEY);
        } catch (DataAccessException e) {
            log.warn("清理活动列表缓存失败", e);
        }
    }

    @PreDestroy
    void stopRefreshExecutor() {
        refreshExecutor.shutdown();
    }

    @Value
    private static class ActivityList {
        List<CreditActivityVO> activities;
        long expiresAt;

        boolean isExpired() {
            return System.currentTimeMillis() >= expiresAt;
        }
    }
}
