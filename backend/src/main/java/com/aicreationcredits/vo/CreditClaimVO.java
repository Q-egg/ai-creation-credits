package com.aicreationcredits.vo;

import lombok.Data;

@Data
public class CreditClaimVO {

    private String claimId;
    private String activityId;
    private Integer status;
    private Integer grantPoints;
    private String acceptTime;
    private String grantTime;
    private String failureReason;
}
