package com.aicreationcredits.dto;

import lombok.Data;

@Data
public class AdminQuery {
    private int current = 1;
    private int size = 12;
    private String keyword;
    private String status;
    private Long userId;
    private Long activityId;
}
