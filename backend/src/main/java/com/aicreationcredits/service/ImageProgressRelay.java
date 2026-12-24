package com.aicreationcredits.service;

import com.aicreationcredits.vo.ImageTaskProgressVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RTopic;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

@Slf4j
@Component
@RequiredArgsConstructor
public class ImageProgressRelay {
    private final RedissonClient redis;
    private final ImageTaskStreams streams;
    private final String origin = UUID.randomUUID() + ":";
    private volatile RTopic topic;
    private final AtomicBoolean subscribing = new AtomicBoolean();

    @Scheduled(fixedDelay = 5000)
    void subscribe() {
        if (!subscribing.compareAndSet(false, true)) return;
        try {
            topic = redis.getTopic("image:progress", StringCodec.INSTANCE);
            topic.addListenerAsync(String.class, (channel, signal) -> {
                int split = signal.indexOf(':');
                if (split > 0 && !signal.startsWith(origin)) streams.refresh(signal.substring(split + 1));
            }).whenComplete((id, failure) -> {
                if (failure != null) subscribing.set(false);
            });
        } catch (RuntimeException unavailable) {
            subscribing.set(false);
        }
    }

    // Pub/Sub 只唤醒持有该用户连接的实例，快照以已提交的数据库记录为准。
    @TransactionalEventListener(fallbackExecution = true)
    public void broadcast(ImageTaskProgressVO event) {
        if (topic == null) return;
        try {
            topic.publishAsync(origin + event.getUserId() + "/" + event.getTaskId());
        } catch (RuntimeException e) {
            log.warn("进度通知不可用，浏览器将查询任务，taskId={}", event.getTaskId());
        }
    }
}
