package com.aicreationcredits.vo;

import lombok.Data;

@Data
public class ImageEstimateVO {
    private String estimateId;
    private String modelCode;
    private int basePoints;
    private int complexityLevel;
    private double complexityFactor;
    private String quality;
    private double qualityFactor;
    private int unitPoints;
    private int imageCount;
    private int referencePoints;
    private int costPoints;
    private long availablePoints;
    private long expiresIn;
    private boolean fallbackPricing;
}
