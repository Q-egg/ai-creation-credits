package com.aicreationcredits.controller.user;

import com.aicreationcredits.common.ImageResponse;
import com.aicreationcredits.common.Result;
import com.aicreationcredits.dto.ChatDTO;
import com.aicreationcredits.service.community.ChatService;
import com.aicreationcredits.service.community.InboxEvents;
import com.aicreationcredits.vo.ChatVO;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

@RestController
@RequestMapping("/community")
@RequiredArgsConstructor
public class ChatController {
    private final ChatService chat;
    private final InboxEvents events;

    @GetMapping("/inbox")
    public Result<ChatVO.Inbox> inbox() {
        return Result.ok(chat.inbox());
    }

    @GetMapping(value = "/inbox/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> events() {
        return ResponseEntity.ok().header("Cache-Control", "no-store").header("X-Accel-Buffering", "no")
                .contentType(MediaType.TEXT_EVENT_STREAM).body(events.subscribe());
    }

    @GetMapping("/notices/{kind}")
    public Result<List<ChatVO.Notice>> notices(@PathVariable String kind, @RequestParam(defaultValue = "1") int current) {
        return Result.ok(chat.notices(kind, current));
    }

    @PutMapping("/notices/{kind}/read")
    public Result<Void> readNotices(@PathVariable String kind) {
        chat.readNotices(kind);
        return Result.ok();
    }

    @GetMapping("/chats/{peer}")
    public Result<ChatVO.Thread> thread(@PathVariable long peer, @RequestParam(required = false) Long before,
                                        @RequestParam(defaultValue = "30") int size) {
        return Result.ok(chat.thread(peer, before, size));
    }

    @PostMapping("/chats/{peer}")
    public Result<ChatVO.Message> send(@PathVariable long peer, @RequestBody ChatDTO message) {
        return Result.ok(chat.send(peer, message, null));
    }

    @PostMapping("/chats/{peer}/photos")
    public Result<ChatVO.Message> photo(@PathVariable long peer, @RequestParam MultipartFile file) {
        return Result.ok(chat.send(peer, new ChatDTO(), file));
    }

    @PutMapping("/chats/{peer}")
    public Result<Void> settings(@PathVariable long peer, @RequestParam String action,
                                 @RequestParam(defaultValue = "true") boolean active) {
        chat.settings(peer, action, active);
        return Result.ok();
    }

    @PutMapping("/chats/{peer}/read")
    public Result<Void> read(@PathVariable long peer, @RequestParam long through) {
        chat.read(peer, through);
        return Result.ok();
    }

    @GetMapping("/messages/{id}/image")
    public ResponseEntity<Resource> image(@PathVariable long id) {
        return ImageResponse.preview(chat.picture(id));
    }

    @PutMapping("/messages/{id}/recall")
    public Result<Void> recall(@PathVariable long id) {
        chat.recall(id);
        return Result.ok();
    }

    @DeleteMapping("/messages/{id}")
    public Result<Void> remove(@PathVariable long id) {
        chat.remove(id);
        return Result.ok();
    }
}
