package com.aicreationcredits.vo;

import com.aicreationcredits.enums.MembershipPlanEnum;
import lombok.NoArgsConstructor;
import lombok.Data;

@Data
@NoArgsConstructor
public class MembershipPlanVO {

    private String planCode;

    private String name;

    private Integer monthlyFeeFen;

    private Integer giftPoints;

    private Boolean enabled;

    public int getPinLimit() {
        MembershipPlanEnum plan = MembershipPlanEnum.fromCode(planCode);
        return plan == null ? MembershipPlanEnum.FREE_PIN_LIMIT : plan.getPinLimit();
    }
}