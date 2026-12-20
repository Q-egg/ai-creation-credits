package com.aicreationcredits.service;

import com.aicreationcredits.common.Result;
import com.aicreationcredits.utils.IdUtils;
import com.aicreationcredits.utils.UserHolder;
import com.aicreationcredits.vo.ImageTaskProgressVO;
import com.aicreationcredits.vo.ImageTaskVO;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static com.aicreationcredits.constants.ImageTaskConstants.*;

@Service
@RequiredArgsConstructor
public class ImageTaskStreams {
    private final IImageTaskService tasks;
    private final ConcurrentHashMap<String, Set<SseEmitter>> listeners = new ConcurrentHashMap<>();

    public SseEmitter subscribe(String taskId) {
        Long id = IdUtils.parsePositiveId(taskId);
        if (id == null) return null;
        long userId = UserHolder.getUser().getId();
        String key = userId + "/" + id;
        SseEmitter sink = new SseEmitter(360_000L);
        Runnable cleanup = () -> remove(key, sink);
        sink.onCompletion(cleanup);
        sink.onTimeout(cleanup);
        sink.onError(error -> cleanup.run());

        // 先订阅本人频道再读快照，防止任务在订阅期间完成而漏掉最后一帧。
        synchronized (sink) {
            listeners.compute(key, (ignored, existing) -> {
                Set<SseEmitter> set = existing == null ? ConcurrentHashMap.newKeySet() : existing;
                set.add(sink);
                return set;
            });
            try {
                Result<ImageTaskVO.Detail> result = tasks.queryImageTask(taskId);
                if (!result.getSuccess()) {
                    cleanup.run();
                    return null;
                }
                ImageTaskVO.Detail task = result.getData();
                int status = task.getStatus();
                String stage = status == TASK_QUEUED ? "queued" : status == TASK_RUNNING ? "generating" : "settled";
                send(key, sink, new ImageTaskProgressVO(userId, task.getTaskId(), status, stage,
                        task.getImageCount(), task.getImages().size(), task.getImages()));
                return sink;
            } catch (RuntimeException e) {
                cleanup.run();
                throw e;
            }
        }
    }

    // 消费者的阶段事件立即通知。结算事件等图片和点数一并提交后才对外可见。
    @TransactionalEventListener(fallbackExecution = true)
    public void changed(ImageTaskProgressVO update) {
        String key = update.getUserId() + "/" + update.getTaskId();
        Set<SseEmitter> sinks = listeners.get(key);
        if (sinks != null) sinks.forEach(sink -> send(key, sink, update));
    }

    private void send(String key, SseEmitter sink, ImageTaskProgressVO update) {
        try {
            if (update == null) {
                sink.send(SseEmitter.event().comment("keep-alive"));
                return;
            }
            // 逐张发已提交作品的鉴权地址。浏览器按序加载，不把图片数据放进 SSE。
            for (ImageTaskVO.Image image : update.getImages()) {
                if (!image.isDeleted()) {
                    sink.send(SseEmitter.event().name("image").data(Result.ok(image)));
                }
            }
            sink.send(SseEmitter.event().name(update.getStage()).data(Result.ok(update)));
            if (update.getStatus() > TASK_RUNNING) {
                remove(key, sink);
                sink.complete();
            }
        } catch (IOException | IllegalStateException disconnected) {
            // 浏览器断开连接不能影响消费、存图或结算。
            remove(key, sink);
        }
    }

    @Scheduled(fixedDelay = 15000)
    public void heartbeat() {
        listeners.forEach((key, sinks) -> sinks.forEach(sink -> send(key, sink, null)));
    }

    private void remove(String key, SseEmitter sink) {
        listeners.computeIfPresent(key, (ignored, sinks) -> {
            sinks.remove(sink);
            return sinks.isEmpty() ? null : sinks;
        });
    }
}
