package com.aicreationcredits.service;

import com.aicreationcredits.common.Result;
import com.aicreationcredits.utils.IdUtils;
import com.aicreationcredits.utils.UserHolder;
import com.aicreationcredits.vo.ImageTaskProgressVO;
import com.aicreationcredits.vo.ImageTaskVO;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import javax.annotation.PreDestroy;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import static com.aicreationcredits.constants.ImageTaskConstants.TASK_RUNNING;
import static org.springframework.http.HttpStatus.TOO_MANY_REQUESTS;

@Service
@RequiredArgsConstructor
public class ImageTaskStreams {
    private final IImageTaskService tasks;
    private final Map<String, Set<Stream>> listeners = new ConcurrentHashMap<>();
    private final ThreadPoolExecutor writers = new ThreadPoolExecutor(8, 8, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(512));
    @Value("${ai-creation-credits.image-generation.streams-per-user:6}")
    private int perUser = 6;
    @Value("${ai-creation-credits.image-generation.streams-per-instance:512}")
    private int perInstance = 512;
    private int connections;
    private final Map<Long, Integer> users = new HashMap<>();

    public SseEmitter subscribe(String taskId) {
        Long id = IdUtils.parsePositiveId(taskId);
        if (id == null) return null;
        long user = UserHolder.getUser().getId();
        Stream stream = new Stream(user, user + "/" + id);
        register(stream);
        try {
            // 先登记再查库，避免漏掉订阅期间提交的终态。
            Result<ImageTaskVO.Detail> result = tasks.detail(user, id);
            if (!result.getSuccess()) {
                remove(stream);
                return null;
            }
            stream.offer(ImageTaskProgressVO.snapshot(user, result.getData()));
            return stream.sink;
        } catch (RuntimeException e) {
            remove(stream);
            throw e;
        }
    }

    private synchronized void register(Stream stream) {
        if (connections >= perInstance || users.getOrDefault(stream.user, 0) >= perUser) {
            throw new ResponseStatusException(TOO_MANY_REQUESTS, "进度连接数已达上限");
        }
        listeners.computeIfAbsent(stream.key, ignored -> ConcurrentHashMap.newKeySet()).add(stream);
        users.merge(stream.user, 1, Integer::sum);
        connections++;
    }

    private synchronized void remove(Stream stream) {
        Set<Stream> group = listeners.get(stream.key);
        if (group == null || !group.remove(stream)) return;
        stream.closed = true;
        if (group.isEmpty()) listeners.remove(stream.key);
        users.compute(stream.user, (id, n) -> n == 1 ? null : n - 1);
        connections--;
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void changed(ImageTaskProgressVO update) {
        Set<Stream> group = listeners.get(update.getUserId() + "/" + update.getTaskId());
        if (group != null) group.forEach(stream -> stream.offer(update));
    }

    public void refresh(String key) {
        if (!listeners.containsKey(key)) return;
        String[] ids = key.split("/");
        long user = Long.parseLong(ids[0]);
        Result<ImageTaskVO.Detail> result = tasks.detail(user, Long.parseLong(ids[1]));
        if (result.getSuccess()) changed(ImageTaskProgressVO.snapshot(user, result.getData()));
    }

    @Scheduled(fixedDelay = 15000)
    public void heartbeat() {
        listeners.values().forEach(group -> group.forEach(stream -> stream.offer(null)));
    }

    @PreDestroy
    void stop() {
        writers.shutdownNow();
    }

    // 同一连接只允许一个写线程。排队上限按进度事件计算，每条最多携带四个成品地址。
    private final class Stream {
        final long user;
        final String key;
        final SseEmitter sink = new SseEmitter(360_000L);
        final ArrayDeque<ImageTaskProgressVO> pending = new ArrayDeque<>();
        volatile boolean closed;
        long last = -1;
        boolean writing;

        Stream(long user, String key) {
            this.user = user;
            this.key = key;
            sink.onCompletion(() -> remove(this));
            sink.onTimeout(() -> remove(this));
            sink.onError(error -> remove(this));
        }

        synchronized void offer(ImageTaskProgressVO update) {
            if (closed) return;
            if (update != null) {
                if (update.getVersion() <= last) return;
                last = update.getVersion();
                if (pending.size() >= 8) pending.clear();
                pending.add(update);
            }
            if (writing) return;
            writing = true;
            try {
                writers.execute(this::drain);
            } catch (RejectedExecutionException full) {
                remove(this);
                sink.complete();
            }
        }

        void drain() {
            try {
                while (!closed) {
                    ImageTaskProgressVO update;
                    synchronized (this) {
                        update = pending.poll();
                    }
                    if (update == null) {
                        sink.send(SseEmitter.event().comment("keep-alive"));
                    } else {
                        for (ImageTaskVO.Image image : update.getImages()) {
                            if (!image.isDeleted()) sink.send(SseEmitter.event().name("image").data(Result.ok(image)));
                        }
                        sink.send(SseEmitter.event().name(update.getStage()).data(Result.ok(update)));
                        if (update.getStatus() > TASK_RUNNING) {
                            remove(this);
                            sink.complete();
                            return;
                        }
                    }
                    synchronized (this) {
                        if (pending.isEmpty()) {
                            writing = false;
                            return;
                        }
                    }
                }
            } catch (IOException | IllegalStateException disconnected) {
                remove(this);
            }
        }
    }
}
