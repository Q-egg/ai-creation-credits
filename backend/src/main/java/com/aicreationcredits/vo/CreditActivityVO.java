package com.aicreationcredits.vo;

import lombok.Data;

@Data
public class CreditActivityVO {

    private String activityId;
    private String title;
    private String coverUrl;
    private Boolean featured;
    private String description;
    private Boolean requiresSubmission;
    private Boolean requiresReview;
    private String reviewStatus;
    private String reviewNote;
    private Boolean festival;
    private Integer type;
    private Integer grantPoints;

    private String createTime;
    private String beginTime;
    private String endTime;

    private Boolean enabled;
    private Integer totalStock;
    private Integer remainingStock;

    private Long participantCount;
    private String joinedAt;
    private String submittedTaskId;
    private String submittedAssetId;

    private String claimId;
    private Integer claimStatus;
}
