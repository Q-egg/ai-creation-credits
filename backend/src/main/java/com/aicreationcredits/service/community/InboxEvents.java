package com.aicreationcredits.service.community;

import com.aicreationcredits.infra.Transactions;
import com.aicreationcredits.mapper.ChatMapper;
import com.aicreationcredits.utils.UserHolder;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

// 仅推送失效信号，聊天内容和未读数每次按当前登录账号重新鉴权查询。
@Service
@RequiredArgsConstructor
public class InboxEvents {
    private final ChatMapper chat;
    private final ConcurrentHashMap<Long, Set<SseEmitter>> listeners = new ConcurrentHashMap<>();

    public SseEmitter subscribe() {
        long user = UserHolder.viewerId();
        SseEmitter emitter = new SseEmitter(300_000L);
        listeners.compute(user, (id, channels) -> {
            if (channels == null) channels = ConcurrentHashMap.newKeySet();
            channels.add(emitter);
            return channels;
        });
        Runnable remove = () -> listeners.computeIfPresent(user, (id, channels) -> {
            channels.remove(emitter);
            return channels.isEmpty() ? null : channels;
        });
        emitter.onCompletion(remove);
        emitter.onTimeout(remove);
        emitter.onError(error -> remove.run());
        send(emitter, "ready");
        return emitter;
    }

    // 已经发到私信中的作品也可能被隐藏、修改或删除。
    public void postChanged(long postId) {
        changed(chat.sharedWith(postId).stream().mapToLong(Long::longValue).toArray());
    }

    public void changed(long... users) {
        Transactions.afterCommit(() -> {
            for (long user : users) {
                Set<SseEmitter> channels = listeners.get(user);
                if (channels != null) channels.forEach(channel -> send(channel, "refresh"));
            }
        });
    }

    @Scheduled(fixedDelay = 20000)
    public void heartbeat() {
        listeners.values().forEach(channels -> channels.forEach(channel -> send(channel, "ping")));
    }

    private void send(SseEmitter emitter, String signal) {
        try {
            emitter.send(SseEmitter.event().data(signal));
        } catch (IOException | IllegalStateException disconnected) {
            emitter.complete();
        }
    }
}
