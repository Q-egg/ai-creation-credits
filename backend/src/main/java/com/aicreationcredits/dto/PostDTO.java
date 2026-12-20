package com.aicreationcredits.dto;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

@Data
@EqualsAndHashCode(callSuper = true)
public class PostDTO extends VisibilityDTO {
    private String title = "";
    private String body = "";
    private String category;
    private String topics = "";
    private boolean showPrompt = true;
    private boolean allowRemix = true;
    private boolean allowDownload;
    private List<Picture> images = List.of();
    private String draftId;
    private Integer revision;

    @Data
    public static class Picture {
        private String assetId;
        private String prompt;
    }
}
