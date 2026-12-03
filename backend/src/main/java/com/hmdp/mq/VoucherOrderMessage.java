package com.hmdp.mq;

import com.hmdp.entity.VoucherOrder;
import lombok.Data;

@Data
public class VoucherOrderMessage {

    private Long orderId;

    private Long userId;

    private Long voucherId;
    private Long acceptedAt;
    private Long payExpireAt;

    public void validate() {
        if (orderId == null || orderId <= 0 || userId == null || userId <= 0 || voucherId == null || voucherId <= 0) {
            throw new IllegalArgumentException("建单消息缺少有效的订单、用户或券 ID");
        }
        // 老消息没有支付窗口；新消息的两个时间戳必须成对出现。
        if ((acceptedAt == null) != (payExpireAt == null)
                || (acceptedAt != null && (acceptedAt < 0 || payExpireAt <= acceptedAt))) {
            throw new IllegalArgumentException("建单消息的支付窗口无效");
        }
    }

    public VoucherOrder toOrder() {
        validate();
        return new VoucherOrder().setId(orderId).setUserId(userId).setVoucherId(voucherId)
                .setAcceptedAt(acceptedAt).setPayExpireAt(payExpireAt);
    }

    public String pendingMember() {
        String ids = orderId + "|" + userId + "|" + voucherId;
        return acceptedAt == null ? ids : ids + "|" + acceptedAt + "|" + payExpireAt;
    }
}