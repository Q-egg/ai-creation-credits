package com.aicreationcredits.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.Data;

import java.util.List;

@Data
public class ImageTaskDTO {

    private String action;
    private String sourceTaskId;
    private String remixImageId;
    private String aspectRatio;
    private String quality;
    private Integer imageCount;
    private List<String> referenceFileIds;
    private String prompt;
    private String modelCode;
    private String requestId;
    private String estimateId;
    private String projectId;

    @JsonSetter("imageCount")
    public void readCount(JsonNode count) {
        imageCount = count != null && count.isIntegralNumber() && count.canConvertToInt() ? count.intValue() : 0;
    }

    @JsonAnySetter
    public void rejectUnknown(String field, Object value) {
        throw new IllegalArgumentException("未知生图参数");
    }

    public boolean hasGenerationOptions() {
        return remixImageId != null || prompt != null || modelCode != null || projectId != null || quality != null
                || imageCount != null || aspectRatio != null || referenceFileIds != null;
    }
}
