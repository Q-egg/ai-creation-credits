package com.aicreationcredits.dto;

import lombok.Data;

@Data
public class AdminChange {
    private String reason;
    private Boolean banned;
    private Integer points;
    private String requestId;
    private Integer days;
    private String expiresAt;
    private Boolean approved;
    private Integer version;
}
