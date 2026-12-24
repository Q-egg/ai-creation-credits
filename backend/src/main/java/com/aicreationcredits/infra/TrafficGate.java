package com.aicreationcredits.infra;

import com.alibaba.csp.sentinel.Entry;
import com.alibaba.csp.sentinel.SphU;
import com.alibaba.csp.sentinel.Tracer;
import com.alibaba.csp.sentinel.slots.block.BlockException;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeRule;
import com.alibaba.csp.sentinel.slots.block.degrade.circuitbreaker.CircuitBreaker;
import com.alibaba.csp.sentinel.slots.block.degrade.circuitbreaker.EventObserverRegistry;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRule;
import lombok.Getter;
import lombok.Setter;

import java.util.List;
import java.util.Map;

import static com.alibaba.csp.sentinel.slots.block.RuleConstant.*;

@Getter
public class TrafficGate {
    private final String name;
    @Setter private int qps;
    @Setter private int concurrency;
    @Setter private int failuresToOpen = 5;
    @Setter private int cooldownSeconds = 10;
    private volatile long retryAt;

    public TrafficGate(String name, int qps, int concurrency) {
        this.name = name;
        this.qps = qps;
        this.concurrency = concurrency;
    }

    public void rules(Map<String, Integer> overrides, List<FlowRule> flows, List<DegradeRule> breakers) {
        flows.add(new FlowRule(name).setGrade(FLOW_GRADE_QPS).setCount(overrides.getOrDefault(name + ".qps", qps)));
        flows.add(new FlowRule(name).setGrade(FLOW_GRADE_THREAD)
                .setCount(overrides.getOrDefault(name + ".concurrency", concurrency)));
        int failures = overrides.getOrDefault(name + ".failures", failuresToOpen);
        // Sentinel 异常计数超过阈值才打开。对外配置用触发熔断的第 N 次失败。
        breakers.add(new DegradeRule(name).setGrade(DEGRADE_GRADE_EXCEPTION_COUNT).setCount(failures - 0.5)
                .setMinRequestAmount(failures).setStatIntervalMs(10000)
                .setTimeWindow(overrides.getOrDefault(name + ".cooldown", cooldownSeconds)));
    }

    public void observe() {
        EventObserverRegistry.getInstance().addStateChangeObserver("zx." + name, (from, to, rule, value) -> {
            if (name.equals(rule.getResource())) {
                retryAt = to == CircuitBreaker.State.CLOSED ? 0 : System.currentTimeMillis() + rule.getTimeWindow() * 1000L;
            }
        });
    }

    public boolean isOpen() {
        return System.currentTimeMillis() < retryAt;
    }

    public Permit tryEnter() {
        try {
            return new Permit(SphU.entry(name));
        } catch (BlockException blocked) {
            return null;
        }
    }

    public static final class Permit {
        private final Entry entry;

        private Permit(Entry entry) {
            this.entry = entry;
        }

        public void finish(boolean dependencyFailed) {
            if (dependencyFailed) Tracer.traceEntry(new IllegalStateException(entry.getResourceWrapper().getName()), entry);
            entry.exit();
        }
    }
}
