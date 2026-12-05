package com.aicreationcredits.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("tb_credit_claim")
public class CreditClaim {

    @TableId(type = IdType.INPUT)
    private Long id;          // 受理时由业务生成
    private Long activityId;
    private Long userId;
    private Integer grantPoints;
    private Integer status;   // 0 发放中，1 已到账，2 发放失败
    private LocalDateTime acceptTime;
    private LocalDateTime grantTime;
    private String failureReason;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}