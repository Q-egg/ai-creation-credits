package com.aicreationcredits.dto;

import lombok.Data;

import java.util.List;

@Data
public class VisibilityDTO {
    private String visibility = "PUBLIC";
    private List<Long> excluded = List.of();
}
