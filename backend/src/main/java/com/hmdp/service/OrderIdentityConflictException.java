package com.hmdp.service;

public class OrderIdentityConflictException extends IllegalStateException {
    public OrderIdentityConflictException(long orderId) {
        super("订单号对应的用户或券不匹配，orderId=" + orderId);
    }
}
