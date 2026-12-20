package com.aicreationcredits.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.List;

@Getter
@RequiredArgsConstructor
public enum MembershipPlanEnum {

    LIGHT("light", 10, List.of("mini", "normal", "high")),
    CREATOR("creator", 50, List.of("mini", "normal", "high")),
    PRO("pro", 100, List.of("mini", "normal", "high", "max"));

    public static final int FREE_PIN_LIMIT = 3;

    private final String planCode;
    private final int pinLimit;

    private final List<String> allowedModels;

    // 非会员允许使用的模型
    public static final List<String> FREE_MODELS =
            List.of("mini", "normal");

    // 根据套餐编码查询枚举
    public static MembershipPlanEnum fromCode(String planCode) {
        for (MembershipPlanEnum plan : values()) {
            if (plan.getPlanCode().equals(planCode)) {
                return plan;
            }
        }
        return null;
    }
}