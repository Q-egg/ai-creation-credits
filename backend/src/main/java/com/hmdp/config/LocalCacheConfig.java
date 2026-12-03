package com.hmdp.config;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.hmdp.entity.ShopType;
import com.hmdp.utils.RedisData;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.concurrent.TimeUnit;

@Configuration
public class LocalCacheConfig {

    @Bean
    public Cache<String, List<ShopType>> shopTypeLocalCache() {
        return Caffeine.newBuilder().maximumSize(1)
                .expireAfterWrite(60, TimeUnit.SECONDS).build();
    }

    @Bean
    public Cache<String, RedisData> shopDetailLocalCache() {
        return Caffeine.newBuilder().maximumSize(1024)
                .expireAfterWrite(30, TimeUnit.SECONDS).build();
    }
}
