package com.aicreationcredits.dto;

import lombok.Data;
import java.util.List;

@Data
public class AssetBatchDTO {
    private List<String> assetIds;
    private String action;
    private String projectId;
    private String category;
}
