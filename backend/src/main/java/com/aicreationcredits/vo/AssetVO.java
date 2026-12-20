package com.aicreationcredits.vo;

import lombok.Data;

@Data
public class AssetVO {

    private String assetId;
    private String title;
    private String contentId;
    private String extraProjectIds;
    private boolean favorite;
    private String favoriteAt;
    private String category;

    private String taskId;
    private Integer outputNo;
    private String quality;
    private String aspectRatio;

    private String projectId;

    private String prompt;

    private String modelCode;

    private String createTime;

    private String imageUrl;
}