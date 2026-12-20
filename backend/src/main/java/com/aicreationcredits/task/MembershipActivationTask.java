package com.aicreationcredits.task;

import com.aicreationcredits.entity.MembershipPeriod;
import com.aicreationcredits.mapper.MembershipPeriodMapper;
import com.aicreationcredits.service.RechargeService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

@Slf4j
@Component
@RequiredArgsConstructor
public class MembershipActivationTask {

    private final MembershipPeriodMapper periods;
    private final RechargeService rechargeService;

    @Scheduled(fixedDelay = 5000)
    public void activateDuePeriods() {
        for (MembershipPeriod period : periods.findDuePeriods(LocalDateTime.now(ZoneOffset.UTC))) {
            try {
                rechargeService.activate(period);
            } catch (RuntimeException e) {
                log.warn("会员周期生效失败，等待重试，orderId={}", period.getOrderId(), e);
            }
        }
    }
}
