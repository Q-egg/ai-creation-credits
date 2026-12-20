package com.aicreationcredits.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;

import java.util.List;

@Data
@JsonInclude(JsonInclude.Include.ALWAYS)
public class MembershipVO {

    // 当前会员是否有效
    private boolean active;

    // 套餐编码
    private String planCode;

    // 套餐名称
    private String name;

    // 当前会员订单ID
    private String orderId;

    // 实际开通时间
    private String activatedAt;

    // 会员到期时间
    private String expiresAt;

    // 退款截止时间
    private String refundDeadline;

    // 允许使用的模型
    private List<String> allowedModels;
    private List<String> allowedQualities = List.of("1K");
}