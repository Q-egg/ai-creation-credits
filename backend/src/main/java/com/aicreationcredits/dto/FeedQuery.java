package com.aicreationcredits.dto;

import lombok.Data;

@Data
public class FeedQuery {
    private String tab = "DISCOVER";
    private String category;
    private String keyword;
    private Long authorId;
    private String snapshot;
    private Long after;
    private String viewerKey;
    private int current = 1;
    private int size = 20;

    public String[] getTerms() {
        return keyword == null ? new String[0] : keyword.split("\\s+");
    }
}
