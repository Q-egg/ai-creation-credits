package com.aicreationcredits.vo;

import lombok.Data;

@Data
public class CreditLedgerVO {

    private String ledgerId;
    private String bizId;
    private String activityTitle;
    private Integer type;
    private Long availableDelta;
    private Long frozenDelta;
    private Long availableAfter;
    private Long frozenAfter;
    private String createTime;
}
