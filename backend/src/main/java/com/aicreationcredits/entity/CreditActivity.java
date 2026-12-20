package com.aicreationcredits.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("tb_credit_activity")
public class CreditActivity {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String title;
    @TableField(select = false)
    private byte[] coverImage;
    private String coverFormat;
    private String description;
    private Boolean requiresSubmission;
    private Boolean requiresReview;
    private Boolean festival;
    private Integer grantPoints;
    private Integer type;     // 0 普通，1 秒杀
    private Integer status;   // 0 停用，1 启用
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
