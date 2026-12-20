package com.aicreationcredits.service.impl;


import com.aicreationcredits.common.Result;
import com.aicreationcredits.entity.MembershipPeriod;
import com.aicreationcredits.enums.MembershipPlanEnum;
import com.aicreationcredits.mapper.MembershipPeriodMapper;
import com.aicreationcredits.service.MembershipsService;
import com.aicreationcredits.utils.UserHolder;
import com.aicreationcredits.vo.MembershipPlanVO;
import com.aicreationcredits.vo.MembershipVO;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Service
public class MembershipsServiceImpl implements MembershipsService {

    @Resource
    private MembershipPeriodMapper membershipPeriodMapper;

    @Override
    public Result<List<MembershipPlanVO>> getPlans() {

        return Result.ok(membershipPeriodMapper.plans(false));
    }

    @Override
    public Result<MembershipVO> getMyMembership() {

        // 1. 获取当前登录用户
        Long userId = UserHolder.getUser().getId();

        // 2. 获取当前UTC时间
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC)
                .truncatedTo(ChronoUnit.MILLIS);

        // 3. 查询已支付且尚未结束的会员周期
        List<MembershipPeriod> periods =
                membershipPeriodMapper.queryPaidPeriods(userId, now);

        // 4. 默认按照非会员处理
        MembershipVO vo = new MembershipVO();
        vo.setAllowedModels(MembershipPlanEnum.FREE_MODELS);

        // 5. 没有会员周期
        if (periods.isEmpty()) {
            return Result.ok(vo);
        }

        // 6. 获取最早的未结束周期
        MembershipPeriod current = periods.get(0);

        // 7. 判断当前周期是否已经实际生效
        if (!current.isActive(now)) {
            return Result.ok(vo);
        }

        // 8. 获取套餐信息
        MembershipPlanEnum plan =
                MembershipPlanEnum.fromCode(current.getPlanCode());

        if (plan == null) {
            return Result.fail("会员套餐不存在");
        }

        // 9. 计算包含连续续费周期的最终到期时间
        LocalDateTime expiresAt = current.getEndTime();

        for (int i = 1; i < periods.size(); i++) {

            MembershipPeriod next = periods.get(i);

            // 两个周期之间存在空档，不能连续计算
            if (next.getStartTime().isAfter(expiresAt)) {
                break;
            }

            if (next.getEndTime().isAfter(expiresAt)) {
                expiresAt = next.getEndTime();
            }
        }

        // 10. 获取实际开通时间
        LocalDateTime activatedAt = current.getActivatedAt();

        // 11. 封装会员信息
        vo.setActive(true);
        vo.setPlanCode(plan.getPlanCode());
        vo.setName(membershipPeriodMapper.plans(false).stream()
                .filter(item -> item.getPlanCode().equals(plan.getPlanCode()))
                .map(MembershipPlanVO::getName).findFirst().orElseThrow());
        vo.setOrderId(current.getOrderId().toString());

        vo.setActivatedAt(
                activatedAt.toInstant(ZoneOffset.UTC).toString()
        );

        vo.setExpiresAt(
                expiresAt.toInstant(ZoneOffset.UTC).toString()
        );

        vo.setRefundDeadline(
                activatedAt.plusHours(168)
                        .toInstant(ZoneOffset.UTC).toString()
        );

        vo.setAllowedModels(plan.getAllowedModels());
        if (plan == MembershipPlanEnum.CREATOR || plan == MembershipPlanEnum.PRO) {
            vo.setAllowedQualities(List.of("1K", "2K"));
        }

        // 12. 返回结果
        return Result.ok(vo);
    }
}
