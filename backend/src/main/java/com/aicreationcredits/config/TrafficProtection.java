package com.aicreationcredits.config;

import com.aicreationcredits.infra.TrafficGate;
import com.aicreationcredits.interceptor.TrafficInterceptor;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeRule;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeRuleManager;
import com.alibaba.csp.sentinel.slots.block.degrade.circuitbreaker.EventObserverRegistry;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRule;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRuleManager;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import javax.annotation.PostConstruct;
import javax.annotation.PreDestroy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Configuration
@ConfigurationProperties("ai-creation-credits.traffic")
@RequiredArgsConstructor
public class TrafficProtection implements WebMvcConfigurer {
    private final ObjectMapper json;
    @Getter private final TrafficGate claims = new TrafficGate("claims", 4000, 112);
    @Getter private final TrafficGate participation = new TrafficGate("participation", 2000, 64);
    @Getter private final TrafficGate estimates = new TrafficGate("estimates", 3500, 24);
    @Getter private final TrafficGate images = new TrafficGate("images", 1000, 24);
    @Getter private final TrafficGate broker = new TrafficGate("broker", 2400, 112);
    @Getter private final TrafficGate provider = new TrafficGate("provider", 1000, 2);
    @Getter private final TrafficGate queries = new TrafficGate("queries", 1000, 2);

    @Getter private final TrafficGate score = new TrafficGate("score", 100, 16);
    @Getter private final TrafficGate rewrite = new TrafficGate("rewrite", 100, 8);

    private final List<TrafficGate> gates = List.of(claims, participation, estimates, images,
            broker, provider, queries, score, rewrite);

    @PostConstruct
    public void initialize() {
        gates.forEach(TrafficGate::observe);
        apply(Map.of());
    }

    public void apply(Map<String, Integer> overrides) {
        List<FlowRule> flows = new ArrayList<>();
        List<DegradeRule> breakers = new ArrayList<>();
        gates.forEach(gate -> gate.rules(overrides, flows, breakers));
        FlowRuleManager.loadRules(flows);
        DegradeRuleManager.loadRules(breakers);
    }

    @PreDestroy
    void stop() {
        gates.forEach(gate -> EventObserverRegistry.getInstance().removeStateChangeObserver("zx." + gate.getName()));
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 先于会话查询。查询结果、余额和任务状态不占写入额度。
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
