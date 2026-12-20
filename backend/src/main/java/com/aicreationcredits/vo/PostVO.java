package com.aicreationcredits.vo;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
public class PostVO {
    private String id;
    private long authorId;
    private String nickName;
    private String icon;
    private String publicNo;
    private boolean following;
    private boolean followsMe;
    private String title;
    private String category;
    private String body;
    private String topics;
    private String visibility;
    private boolean showPrompt;
    private boolean allowRemix;
    private boolean allowDownload;
    private LocalDateTime publishedAt;
    private LocalDateTime editedAt;
    private LocalDateTime reactedAt;
    private String coverId;
    private String ratio;
    private int imageCount;
    private boolean liked;
    private boolean saved;
    private long likeCount;
    private long saveCount;
    private long remixCount;
    private boolean pinned;
    private Integer pinOrder;
    private List<Picture> images;
    private List<Long> excluded;

    @Data
    public static class Picture {
        private String id;
        private String assetId;
        private String prompt;
        private String modelCode;
        private String aspectRatio;
        private String quality;
        private long remixCount;
    }

    @Data
    public static class Stats {
        private long views;
        private long likeCount;
        private long saveCount;
        private long remixCount;
        private long remixUsers;
        private List<Picture> images;
    }
}
