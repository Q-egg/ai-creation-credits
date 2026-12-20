package com.aicreationcredits.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

@Data
public class StudioContentDTO {
    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    private String id;
    private String kind;
    private String title;
    private String body;
    private String category;
    private String activityId;
    private Integer sortOrder;
    private Boolean enabled;

    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    private String imageUrl;
    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    private String presentation;
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private byte[] coverImage;
}
