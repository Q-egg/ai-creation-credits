package com.aicreationcredits.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class ProjectVO {
    private String projectId;
    private String name;
    private Boolean isDefault;
    private String createTime;
    private boolean starred;
    private String groupName;
    private String openedAt;
    private boolean trashed;
}
