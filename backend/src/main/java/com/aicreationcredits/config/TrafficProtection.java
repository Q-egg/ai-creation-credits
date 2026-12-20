package com.aicreationcredits.config;

import com.aicreationcredits.infra.TrafficGate;
import com.aicreationcredits.interceptor.TrafficInterceptor;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@ConfigurationProperties("ai-creation-credits.traffic")
@RequiredArgsConstructor
public class TrafficProtection implements WebMvcConfigurer {
    private final ObjectMapper json;
    @Getter private final TrafficGate claims = new TrafficGate(4000, 112);
    @Getter private final TrafficGate participation = new TrafficGate(2000, 64);
    @Getter private final TrafficGate estimates = new TrafficGate(3500, 24);
    @Getter private final TrafficGate images = new TrafficGate(1000, 24);
    @Getter private final TrafficGate broker = new TrafficGate(2400, 112);
    @Getter private final TrafficGate provider = new TrafficGate(1000, 2);

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 先于会话查询，过载时无需访问 Redis 或数据库。查询结果、余额和任务状态不占写入额度。
        registry.addInterceptor(new TrafficInterceptor(claims, json, broker))
                .addPathPatterns("/credits/activities/*/claims").order(-1);
        registry.addInterceptor(new TrafficInterceptor(participation, json))
                .addPathPatterns("/credits/activities/*/participation").order(-1);
        registry.addInterceptor(new TrafficInterceptor(estimates, json))
                .addPathPatterns("/image-tasks/estimate").order(-1);
        registry.addInterceptor(new TrafficInterceptor(images, json, broker))
                .addPathPatterns("/image-tasks", "/image-tasks/*/retry", "/image-tasks/*/regenerate").order(-1);
    }
}
