package com.hmdp.utils;

import cn.hutool.json.JSONUtil;
import com.hmdp.config.LocalCacheConfig;
import com.hmdp.entity.Shop;
import com.hmdp.entity.ShopType;
import com.hmdp.service.impl.ShopServiceImpl;
import com.hmdp.service.impl.ShopTypeServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.Collections;

import static com.hmdp.utils.RedisConstants.CACHE_SHOP_KEY;
import static com.hmdp.utils.RedisConstants.CACHE_SHOP_TYPE_KEY;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ShopLocalCacheTest {
    private final LocalCacheConfig config = new LocalCacheConfig();
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final ValueOperations<String, String> values = mock(ValueOperations.class);
    private final ShopServiceImpl shops = spy(new ShopServiceImpl());
    private final String key = CACHE_SHOP_KEY + 1;

    @BeforeEach
    void setUp() {
        when(redis.opsForValue()).thenReturn(values);
        ReflectionTestUtils.setField(shops, "cacheClient", new CacheClient(redis, config.shopDetailLocalCache()));
    }

    @Test
    void categoriesReadRedisOnlyOnce() {
        ShopTypeServiceImpl service = new ShopTypeServiceImpl();
        ReflectionTestUtils.setField(service, "stringRedisTemplate", redis);
        ReflectionTestUtils.setField(service, "shopTypeLocalCache", config.shopTypeLocalCache());
        ShopType type = new ShopType().setId(1L).setName("美食");
        when(values.get(CACHE_SHOP_TYPE_KEY)).thenReturn(JSONUtil.toJsonStr(Collections.singletonList(type)));

        assertEquals(Collections.singletonList(type), service.queryShopList().getData());
        assertEquals(Collections.singletonList(type), service.queryShopList().getData());
        verify(values).get(CACHE_SHOP_TYPE_KEY);
    }

    @Test
    void updateEvictsWarmDetailAfterCommitAndColdReadUsesDatabaseOnce() {
        Shop oldShop = new Shop().setId(1L).setName("旧店名");
        Shop updated = new Shop().setId(1L).setName("新店名");
        RedisData entry = new RedisData();
        entry.setData(oldShop);
        entry.setExpireTime(LocalDateTime.now().plusHours(1));
        when(values.get(key)).thenReturn(JSONUtil.toJsonStr(entry), (String) null);
        doReturn(true).when(shops).updateById(updated);
        doReturn(updated).when(shops).getById(1L);

        assertEquals(oldShop, shops.queryById(1L).getData());
        TransactionSynchronizationManager.initSynchronization();
        try {
            shops.update(updated);
            assertEquals(oldShop, shops.queryById(1L).getData());
            verify(redis, never()).delete(key);
            TransactionSynchronizationManager.getSynchronizations().forEach(sync -> sync.afterCommit());
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
        verify(redis).delete(key);
        assertEquals(updated, shops.queryById(1L).getData());
        assertEquals(updated, shops.queryById(1L).getData());
        verify(values, times(2)).get(key);
        ArgumentCaptor<String> backfill = ArgumentCaptor.forClass(String.class);
        verify(values).setIfAbsent(eq(key), backfill.capture());
        when(values.get(key)).thenReturn(backfill.getValue());
        ReflectionTestUtils.setField(shops, "cacheClient", new CacheClient(redis, config.shopDetailLocalCache()));
        assertEquals(updated, shops.queryById(1L).getData());
        verify(values, times(3)).get(key);
        verify(shops).getById(1L);
    }

    @Test
    void staleDetailDoesNotHideRebuiltRedisValue() {
        RedisData entry = new RedisData();
        entry.setData(new Shop().setId(1L).setName("旧店名"));
        entry.setExpireTime(LocalDateTime.now().minusMinutes(1));
        String expired = JSONUtil.toJsonStr(entry);
        Shop updated = new Shop().setId(1L).setName("新店名");
        entry.setData(updated);
        entry.setExpireTime(LocalDateTime.now().plusMinutes(1));
        when(values.get(key)).thenReturn(expired, JSONUtil.toJsonStr(entry));

        assertEquals("旧店名", ((Shop) shops.queryById(1L).getData()).getName());
        assertEquals(updated, shops.queryById(1L).getData());
        verify(values, times(2)).get(key);
    }
}
