package com.aicreationcredits.task;

import com.aicreationcredits.entity.RechargeOrder;
import com.aicreationcredits.mapper.RechargeOrderMapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class RechargeTimeoutHandler implements PaymentTimeoutHandler {

    public static final String BUSINESS = "recharge";
    private final RechargeOrderMapper orders;

    @Override
    public boolean isAwaitingPayment(long orderId) {
        RechargeOrder order = orders.selectById(orderId);
        return order != null && "PENDING".equals(order.getStatus());
    }

    @Override
    public boolean cancelIfExpired(long orderId) {
        return orders.update(null, new UpdateWrapper<RechargeOrder>()
                .set("status", "CLOSED").eq("id", orderId).eq("status", "PENDING")
                .apply("pay_deadline <= UTC_TIMESTAMP(3)")) == 1;
    }

    @Override
    public boolean cancelAfterReplayFailure(long orderId) {
        return cancelIfExpired(orderId);
    }
}
