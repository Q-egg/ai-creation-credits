package com.aicreationcredits.vo;

import lombok.Data;

import java.time.Instant;

@Data
public class CreditActivityVO {

    private String activityId;
    private String title;
    private Integer type;
    private Integer grantPoints;

    private String beginTime;
    private String endTime;

    private Integer remainingStock;

    private String claimId;
    private Integer claimStatus;
}