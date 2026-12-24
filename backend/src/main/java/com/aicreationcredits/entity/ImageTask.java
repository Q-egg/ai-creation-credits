package com.aicreationcredits.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
@TableName("tb_image_task")
public class ImageTask {

    @TableId(type = IdType.INPUT)
    private Long id;
    private Long userId;
    private Long projectId;
    private Long requestProjectId;
    private String requestId;
    private String estimateId;
    private Long rootTaskId;
    private Long retrySourceTaskId;
    private String modelCode;
    private String prompt;
    private String title;
    private String aspectRatio = "1:1";
    private String quality = "1K";
    private Integer imageCount = 1;
    private Integer referencePoints = 0;
    private Integer complexityLevel;
    private Integer costPoints;
    private Integer status;
    private String providerModelName;
    private String providerTaskId;
    private LocalDateTime nextDispatchTime;
    private LocalDateTime submittedAt;
    private LocalDateTime recoveryUntil;
    private long workVersion;
    private int pollFailures;
    private String resultRef;
    private String failureReason;
    private boolean deleted;
    private LocalDateTime createTime;
    private LocalDateTime finishTime;

    @TableField(exist = false)
    private int deductedPoints;

    @TableField(exist = false)
    private List<Long> referenceFileIds = List.of();

    @TableField(exist = false)
    private Long remixImageId;

    public Long messageId() {
        return rootTaskId == null ? id : rootTaskId;
    }
}
