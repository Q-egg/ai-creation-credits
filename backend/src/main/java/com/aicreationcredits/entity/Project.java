package com.aicreationcredits.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("tb_project")
public class Project {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;
    private String name;
    private Boolean isDefault;
    private boolean starred;
    private String groupName;
    private LocalDateTime openedAt;
    private boolean trashed;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}