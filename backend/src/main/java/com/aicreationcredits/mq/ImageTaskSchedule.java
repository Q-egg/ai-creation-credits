package com.aicreationcredits.mq;

import com.aicreationcredits.config.ImageGenerationProperties;
import com.aicreationcredits.config.TrafficProtection;
import com.aicreationcredits.entity.ImageTask;
import com.aicreationcredits.mapper.ImageTaskMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static com.aicreationcredits.constants.MqConstants.IMAGE_TASK_QUEUE;

@Slf4j
@Component
@RequiredArgsConstructor
public class ImageTaskSchedule {
    private static final String DUE = "image:dispatch";
    private static final String RECEIPT = "image:receipt:";
    private static final DefaultRedisScript<List> POP = new DefaultRedisScript<>();
    static {
        POP.setLocation(new ClassPathResource("pop_due_images.lua"));
        POP.setResultType(List.class);
    }

    private final ImageTaskMapper mapper;
    private final ImageGenerationProperties properties;
    private final StringRedisTemplate redis;
    private final TaskPublisher publisher;
    private final TrafficProtection traffic;

    public void index(long id, int seconds) {
        try {
            redis.opsForZSet().add(DUE, Long.toString(id), System.currentTimeMillis() + seconds * 1000L);
        } catch (DataAccessException e) {
            log.warn("生图到期索引写入失败，等待数据库补投，taskId={}", id);
        }
    }

    public void later(ImageTask task, int delay, int failures) {
        if (mapper.reschedule(task, delay, failures) == 1) index(task.getId(), delay);
    }

    public int backoff(int failures) {
        int base = Math.max(1, properties.getPollIntervalSeconds());
        int limit = (int) Math.min(60, (long) base << Math.min(failures, 6));
        return ThreadLocalRandom.current().nextInt(Math.max(1, limit / 2), limit + 1);
    }

    // 收到任务号后先留一份短期回执。写库失败时只能补存任务号，不能重复提交。
    public void remember(long id, String providerId) {
        try {
            redis.opsForValue().set(RECEIPT + id, providerId, properties.getTimeoutSeconds() + 60L, TimeUnit.SECONDS);
        } catch (DataAccessException e) {
            log.warn("生图回执备份不可用，继续写库，taskId={}", id);
        }
    }

    public String receipt(long id) {
        try {
            return redis.opsForValue().get(RECEIPT + id);
        } catch (DataAccessException unavailable) {
            // 无法读取回执等同于结果待核对，只允许稍后重查。
            return null;
        }
    }

    @Scheduled(fixedDelayString = "${ai-creation-credits.image-generation.dispatch-scan-interval-ms:500}")
    public void dispatch() {
        if (traffic.getBroker().isOpen()) return;
        List<?> due;
        try {
            due = redis.execute(POP, List.of(DUE), Long.toString(System.currentTimeMillis()));
        } catch (DataAccessException e) {
            log.warn("生图到期索引不可用，等待数据库补投");
            return;
        }
        if (due != null && !due.isEmpty()) {
            publish(due.stream().map(id -> Long.parseLong(id.toString())).collect(Collectors.toList()));
        }
    }

    @Scheduled(fixedDelayString = "${ai-creation-credits.image-generation.repair-interval-ms:5000}")
    public void repair() {
        if (!traffic.getBroker().isOpen()) publish(null);
        try {
            if (Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(DUE + ":rebuilt", "1", 60, TimeUnit.SECONDS))) {
                for (ImageTask task : mapper.scheduledTasks()) {
                    long at = task.getNextDispatchTime().toInstant(ZoneOffset.UTC).toEpochMilli();
                    redis.opsForZSet().addIfAbsent(DUE, task.getId().toString(), at);
                }
            }
        } catch (DataAccessException unavailable) {
            log.warn("暂时无法重建生图索引，保留数据库补投");
        }
    }

    private void publish(List<Long> ids) {
        int timeout = properties.getTimeoutSeconds();
        for (ImageTask task : mapper.findDispatchableTasks(timeout, ids)) {
            if (mapper.reserveDispatch(task.getId(), properties.getPollIntervalSeconds(), timeout, task.getWorkVersion()) == 1) {
                publisher.send("", IMAGE_TASK_QUEUE, task.getId() + ":" + task.getWorkVersion());
            }
        }
    }
}
