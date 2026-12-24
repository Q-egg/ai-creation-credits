package com.aicreationcredits.mq;

import com.aicreationcredits.config.ImageGenerationProperties;
import com.aicreationcredits.entity.ImageTask;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import javax.annotation.PreDestroy;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import static com.aicreationcredits.constants.ImageTaskConstants.TASK_SETTLING;

/** 队列饱和后由持久化的下次执行时间补投，禁止在 MQ 线程内执行慢请求。 */
@Slf4j
@Component
public class ImageTaskExecutors {
    private final ThreadPoolExecutor submits;
    private final ThreadPoolExecutor queries;
    private final ThreadPoolExecutor transfers;

    public ImageTaskExecutors(ImageGenerationProperties properties) {
        int capacity = properties.getStageQueueCapacity();
        submits = pool(properties.getSubmitConcurrency(), capacity);
        queries = pool(properties.getQueryConcurrency(), capacity);
        transfers = pool(properties.getTransferConcurrency(), capacity);
    }

    private ThreadPoolExecutor pool(int threads, int capacity) {
        return new ThreadPoolExecutor(threads, threads, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(capacity));
    }

    public boolean execute(ImageTask task, Runnable work) {
        ThreadPoolExecutor pool = task.getStatus() == TASK_SETTLING ? transfers
                : task.getProviderTaskId() == null ? submits : queries;
        try {
            pool.execute(() -> {
                try {
                    work.run();
                } catch (RuntimeException e) {
                    log.warn("生图阶段处理失败，等待接管，taskId={}", task.getId(), e);
                }
            });
            return true;
        } catch (RejectedExecutionException full) {
            return false;
        }
    }

    @PreDestroy
    void stop() {
        submits.shutdownNow();
        queries.shutdownNow();
        transfers.shutdownNow();
    }
}
