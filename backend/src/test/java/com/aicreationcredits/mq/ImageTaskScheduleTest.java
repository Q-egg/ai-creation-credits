package com.aicreationcredits.mq;

import com.aicreationcredits.config.ImageGenerationProperties;
import com.aicreationcredits.config.TrafficProtection;
import com.aicreationcredits.entity.ImageTask;
import com.aicreationcredits.mapper.ImageTaskMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static com.aicreationcredits.constants.ImageTaskConstants.TASK_RUNNING;
import static com.aicreationcredits.constants.ImageTaskConstants.TASK_SETTLING;
import static com.aicreationcredits.constants.MqConstants.IMAGE_TASK_QUEUE;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ImageTaskScheduleTest {
    private final ImageGenerationProperties properties = new ImageGenerationProperties();
    private final ImageTaskMapper mapper = mock(ImageTaskMapper.class);
    private final TaskPublisher publisher = mock(TaskPublisher.class);
    private final ImageTaskSchedule schedule = new ImageTaskSchedule(mapper, properties, mock(StringRedisTemplate.class, RETURNS_DEEP_STUBS),
            publisher, new TrafficProtection(new ObjectMapper()));

    @Test
    void databaseRepairOnlyPublishesReservedVersion() {
        ImageTask task = new ImageTask();
        task.setId(11L);
        task.setWorkVersion(4);
        when(mapper.findDispatchableTasks(300, null)).thenReturn(List.of(task));
        when(mapper.reserveDispatch(11L, 10, 300, 4)).thenReturn(1, 0);
        schedule.repair();
        schedule.repair();
        verify(publisher).send("", IMAGE_TASK_QUEUE, "11:4");
        verifyNoMoreInteractions(publisher);
    }

    @Test
    void retriesStayBounded() {
        for (int i = 1; i <= 20; i++) {
            int delay = schedule.backoff(i);
            int upper = Math.min(60, 10 << i);
            assertTrue(delay >= upper / 2 && delay <= upper);
        }
    }

    @Test
    void fullTransferPoolDoesNotBlockSubmitOrPoll() throws InterruptedException {
        properties.setTransferConcurrency(1);
        properties.setStageQueueCapacity(1);
        ImageTaskExecutors pools = new ImageTaskExecutors(properties);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch otherStages = new CountDownLatch(2);
        ImageTask task = new ImageTask();
        task.setStatus(TASK_SETTLING);
        try {
            assertTrue(pools.execute(task, () -> {
                try {
                    release.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
            assertTrue(pools.execute(task, () -> {}));
            assertFalse(pools.execute(task, () -> {}));
            task.setStatus(TASK_RUNNING);
            assertTrue(pools.execute(task, otherStages::countDown));
            task.setProviderTaskId("submitted");
            assertTrue(pools.execute(task, otherStages::countDown));
            assertTrue(otherStages.await(2, TimeUnit.SECONDS));
        } finally {
            release.countDown();
            pools.stop();
        }
    }
}
