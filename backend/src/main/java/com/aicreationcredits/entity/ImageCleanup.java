package com.aicreationcredits.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class ImageCleanup {
    private long id;
    private String objectKey;
    private String source;
    private String contentHash;
    private String etag;
    private LocalDateTime createdAt;
    private int attempts;
}
