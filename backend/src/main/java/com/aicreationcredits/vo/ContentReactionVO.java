package com.aicreationcredits.vo;

import lombok.Data;

@Data
public class ContentReactionVO {
    private String contentId;
    private boolean liked;
    private boolean saved;
    private String savedAt;
    private String likedAt;
    private long likeCount;
    private long saveCount;
}
