package com.aicreationcredits.config;

import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.springframework.boot.autoconfigure.data.redis.RedisProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ModelRedisConfig {
    @Bean(destroyMethod = "shutdown")
    public RedissonClient redisson(RedisProperties redis) {
        Config config = new Config().setLazyInitialization(true).setThreads(2).setNettyThreads(2);
        config.useSingleServer()
                .setAddress((redis.isSsl() ? "rediss://" : "redis://") + redis.getHost() + ":" + redis.getPort())
                .setDatabase(redis.getDatabase()).setUsername(redis.getUsername()).setPassword(redis.getPassword())
                .setConnectionMinimumIdleSize(1).setConnectionPoolSize(8)
                .setSubscriptionConnectionMinimumIdleSize(1).setConnectTimeout(1500).setTimeout(1500).setRetryAttempts(0);
        return Redisson.create(config);
    }
}
