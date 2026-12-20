package com.aicreationcredits.dto;


import lombok.Data;

@Data
public class CreditsDTO {

    private String title;
    private byte[] coverImage;
    private Integer grantPoints;
    private String beginTime;
    private String endTime;
    private Integer totalStock;
    private String description;
    private Boolean requiresSubmission;
    private Boolean requiresReview;
    private Boolean festival;

}
