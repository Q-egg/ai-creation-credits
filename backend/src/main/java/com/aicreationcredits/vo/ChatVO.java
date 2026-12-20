package com.aicreationcredits.vo;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;
import lombok.Value;

import java.time.LocalDateTime;
import java.util.List;

public final class ChatVO {
    private ChatVO() {}

    @Value
    public static class Inbox {
        List<Conversation> conversations;
        int reactions;
        int follows;
        int unread;
    }

    @Data
    public static class Conversation {
        private long peerId;
        private String nickName;
        private String icon;
        private String publicNo;
        private boolean pinned;
        private boolean muted;
        private int unread;
        private LocalDateTime sentAt;
        private String lastKind;
        private String lastText;
        private String lastPostTitle;
        private boolean recalled;
    }

    @Value
    public static class Thread {
        ProfileVO peer;
        boolean canSend;
        List<Message> messages;
    }

    @Data
    public static class Message {
        private String id;
        private long senderId;
        private long recipientId;
        private String kind;
        private String text;
        private String postId;
        private String postTitle;
        private String coverId;
        private String postAuthorName;
        private String postAuthorIcon;
        private Integer postImageCount;
        private LocalDateTime sentAt;
        private boolean recalled;
        @JsonIgnore private byte[] picture;
    }

    @Data
    public static class Notice {
        private long userId;
        private String nickName;
        private String icon;
        private boolean following;
        private String kind;
        private String postId;
        private String coverId;
        private String title;
        private LocalDateTime createdAt;
        private boolean notified;
    }
}
