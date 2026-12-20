package com.aicreationcredits.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("tb_membership_period")
public class MembershipPeriod {

    @TableId(value = "order_id", type = IdType.INPUT)
    private Long orderId;

    private Long userId;

    private String planCode;

    private LocalDateTime startTime;

    private LocalDateTime endTime;

    private LocalDateTime activatedAt;

    private LocalDateTime createTime;

    public boolean isActive(LocalDateTime now) {
        return !startTime.isAfter(now) && endTime.isAfter(now)
                && activatedAt != null && !activatedAt.isAfter(now);
    }
}