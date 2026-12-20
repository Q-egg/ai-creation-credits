package com.aicreationcredits.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("tb_recharge_order")
public class RechargeOrder {

    @TableId(type = IdType.INPUT)
    private Long id;

    private Long userId;

    private String requestId;

    // 充值类型：MEMBERSHIP、POINTS
    private String type;

    private String planCode;

    // 升档关联的原周期及升档前的套餐，用于支付校验和逆序退款
    private Long upgradePeriodId;
    private String previousPlanCode;

    @TableField(exist = false)
    private LocalDateTime activatedAt;

    @TableField(exist = false)
    private LocalDateTime scheduledAt;

    // 下单时的商品名称
    private String title;

    // 支付金额，单位分
    private Integer amountFen;

    // 订单对应点数
    private Integer points;

    // 订单状态，默认 PENDING
    private String status;

    private LocalDateTime payDeadline;

    private LocalDateTime paidAt;

    private LocalDateTime refundedAt;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    public LocalDateTime getRefundDeadline() {
        return activatedAt == null ? null : activatedAt.plusHours(168);
    }
}