package com.hmdp.utils;


import cn.hutool.json.JSONUtil;
import com.hmdp.entity.Shop;
import com.hmdp.service.IShopService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static com.hmdp.utils.RedisConstants.CACHE_SHOP_KEY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

@SpringBootTest
public class CacheClientTest {

    @Resource
    private IShopService shopService;

    @Resource
    private CacheClient cacheClient;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Test
    public void testCacheAllShopsWithoutExpire() {
        // 直接查询数据库，将所有店铺预热到缓存。
        List<Shop> shops = shopService.list();
        assertFalse(shops.isEmpty(), "数据库中没有可缓存的店铺");

        for (Shop shop : shops) {
            String key = CACHE_SHOP_KEY + shop.getId();
            // 保持与当前逻辑过期查询兼容，逻辑有效期暂设为 9999 年。
            RedisData redisData = new RedisData();
            redisData.setData(shop);
            redisData.setExpireTime(LocalDateTime.of(9999, 12, 31, 23, 59, 59));

            // 不传 TTL，Redis key 永久保存；覆盖已有 key 时也会清除原 TTL。
            stringRedisTemplate.opsForValue().set(key, JSONUtil.toJsonStr(redisData));

            Shop cachedShop = cacheClient.queryWithLogicalExpire(
                    CACHE_SHOP_KEY, shop.getId(), Shop.class, id -> {
                        throw new AssertionError("应直接命中缓存，不应查询数据库");
                    }, 30L, TimeUnit.MINUTES);
            assertEquals(shop, cachedShop, "缓存中的店铺信息应与数据库一致");
            assertEquals(Long.valueOf(-1L), stringRedisTemplate.getExpire(key),
                    "Redis TTL 为 -1 才表示永久保存");
        }
    }

    @Test
    public void testCacheClient()
    {

        Long id = 1L;
        // 直接查询数据库，避免走尚未预热的缓存。
        Shop shop = shopService.getById(id);
        // 预热缓存，逻辑有效期为 30 分钟。
        cacheClient.setWithLogicalExpire(
                CACHE_SHOP_KEY + id, shop, 30L, TimeUnit.MINUTES);
    }
}
