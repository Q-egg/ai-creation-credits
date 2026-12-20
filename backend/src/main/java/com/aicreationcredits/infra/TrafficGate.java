package com.aicreationcredits.infra;

import lombok.Getter;
import lombok.Setter;

import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/** 单实例令牌桶，最多积累一秒额度。仅在进出时更新状态，业务调用期间不持锁。 */
public class TrafficGate {
    private final LongSupplier clock;
    @Getter @Setter private int qps;
    @Getter @Setter private int concurrency;
    @Getter @Setter private int failuresToOpen = 5;
    @Getter @Setter private int cooldownSeconds = 10;

    private double tokens;
    private long lastRefill;
    private int running;
    private int failures;
    private long retryAt;
    private boolean probing;
    private long generation;

    public TrafficGate(int qps, int concurrency) {
        this(qps, concurrency, System::nanoTime);
    }

    TrafficGate(int qps, int concurrency, LongSupplier clock) {
        this.qps = qps;
        this.concurrency = concurrency;
        this.clock = clock;
        tokens = Double.POSITIVE_INFINITY; // 第一次进入时按绑定后的 QPS 装满桶。
        lastRefill = clock.getAsLong();
    }

    public synchronized boolean isOpen() {
        return probing || (failures >= failuresToOpen && clock.getAsLong() - retryAt < 0);
    }

    public synchronized Permit tryEnter() {
        if (running >= concurrency || isOpen()) {
            return null;
        }
        long now = clock.getAsLong();
        tokens = Math.min(qps, tokens + (now - lastRefill) * (double) qps / 1_000_000_000);
        lastRefill = now;
        if (tokens < 1) {
            return null;
        }
        tokens--;
        running++;
        probing = failures >= failuresToOpen;
        return new Permit(generation);
    }

    public final class Permit {
        private final long entered;

        private Permit(long entered) {
            this.entered = entered;
        }

        public void finish(boolean dependencyFailed) {
            synchronized (TrafficGate.this) {
                running--;
                // 熔断前已在执行的请求不能改变探测结果。
                if (entered != generation) {
                    return;
                }
                probing = false;
                if (!dependencyFailed) {
                    failures = 0;
                } else if (++failures >= failuresToOpen) {
                    retryAt = clock.getAsLong() + TimeUnit.SECONDS.toNanos(cooldownSeconds);
                    generation++;
                }
            }
        }
    }
}
