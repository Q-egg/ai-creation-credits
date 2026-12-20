package com.aicreationcredits.dto;

import lombok.Data;

@Data
public class FeedQuery {
    private String tab = "DISCOVER";
    private String category;
    private String keyword;
    private Long authorId;
    private int current = 1;
    private int size = 20;
}
