package com.aicreationcredits.dto;

import lombok.Data;

@Data
public class ProjectSettingsDTO {
    private Boolean starred;
    private String groupName;
    private Boolean trashed;
    private Boolean opened;
}
