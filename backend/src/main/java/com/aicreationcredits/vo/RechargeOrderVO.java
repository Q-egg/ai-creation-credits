package com.aicreationcredits.vo;

import com.aicreationcredits.entity.RechargeOrder;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Value;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

@Value
@JsonInclude(JsonInclude.Include.ALWAYS)
public class RechargeOrderVO {
    String orderId;
    String type;
    String planCode;
    String title;
    int amountFen;
    int points;
    String status;
    String createTime;
    String payDeadline;
    String paidAt;
    String activatedAt;
    String scheduledAt;
    boolean upgrade;
    String refundDeadline;
    String refundedAt;

    public RechargeOrderVO(RechargeOrder order) {
        orderId = order.getId().toString();
        type = order.getType();
        planCode = order.getPlanCode();
        title = order.getTitle();
        amountFen = order.getAmountFen();
        points = order.getPoints();
        status = order.getStatus();
        createTime = utc(order.getCreateTime());
        payDeadline = utc(order.getPayDeadline());
        paidAt = utc(order.getPaidAt());
        activatedAt = utc(order.getActivatedAt());
        scheduledAt = utc(order.getScheduledAt());
        upgrade = order.getUpgradePeriodId() != null;
        refundDeadline = utc(order.getRefundDeadline());
        refundedAt = utc(order.getRefundedAt());
    }

    private static String utc(LocalDateTime time) {
        return time == null ? null : time.toInstant(ZoneOffset.UTC).toString();
    }

    @Value
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public static class Created {
        String orderId;
        String type;
        String planCode;
        int amountFen;
        int points;
        String status;
        String payDeadline;
    }

    @Value
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public static class Payment {
        String orderId;
        String status;
        int amountFen;
        int points;
        String paidAt;
        String activatedAt;
        String refundDeadline;
    }

    @Value
    public static class Cancellation {
        String orderId;
        String status;
    }

    @Value
    public static class Refund {
        String orderId;
        String status;
        int refundFen;
        int deductedPoints;
        String refundedAt;
    }

    public Created created() {
        return new Created(orderId, type, planCode, amountFen, points, status, payDeadline);
    }

    public Payment payment() {
        return new Payment(orderId, status, amountFen, points, paidAt, activatedAt, refundDeadline);
    }
}
