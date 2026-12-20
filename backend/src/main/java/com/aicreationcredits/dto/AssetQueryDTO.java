package com.aicreationcredits.dto;

import lombok.Data;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;

import static com.aicreationcredits.constants.SystemConstants.DEFAULT_PAGE_NUM;
import static com.aicreationcredits.constants.SystemConstants.DEFAULT_PAGE_SIZE;
import static com.aicreationcredits.constants.SystemConstants.DEFAULT_SORT;

@Data
public class AssetQueryDTO {

    private String projectId;

    private String keyword;
    private boolean favorite;
    private boolean trashed;
    private String category;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate from;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate to;

    private String sort = DEFAULT_SORT;

    private Integer current = DEFAULT_PAGE_NUM;

    private Integer size = DEFAULT_PAGE_SIZE;

    // 首页按多个关键词匹配，资产库按完整短语搜索。
    public String[] searchTerms() {
        if (keyword == null || keyword.isBlank()) return new String[0];
        return "recommended".equals(sort) ? keyword.strip().split("\\s+") : new String[]{keyword.strip()};
    }
}