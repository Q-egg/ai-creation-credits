package com.aicreationcredits.service;

import com.aicreationcredits.dto.AdminChange;
import com.aicreationcredits.entity.MembershipPeriod;
import com.aicreationcredits.mapper.*;
import com.aicreationcredits.vo.MembershipPlanVO;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AdminOperationsTest {
    private final AdminMapper mapper = mock(AdminMapper.class);
    private final AdminLogMapper logs = mock(AdminLogMapper.class);
    private final AdminLog log = mock(AdminLog.class);
    private final UserMapper users = mock(UserMapper.class);
    private final CreditClaimMapper credits = mock(CreditClaimMapper.class);
    private final MembershipPeriodMapper periods = mock(MembershipPeriodMapper.class);
    private final AdminOperationsService service = new AdminOperationsService(mapper, log, logs, users, credits,
            periods, mock(RechargeService.class), mock(ImageFileService.class), mock(CreditActivityCache.class));

    private AdminChange adjustment(int points) {
        AdminChange change = new AdminChange();
        change.setPoints(points);
        change.setReason("余额更正");
        change.setRequestId("request-1");
        when(users.lockById(7L)).thenReturn(7L);
        return change;
    }

    @Test
    void pointReplayReturnsSuccessOnlyForTheSameChange() {
        AdminChange change = adjustment(20);
        when(credits.addPoints(7L, 20)).thenReturn(1);
        when(logs.lastId()).thenReturn(72L);
        when(credits.insertAvailableLedger(7L, 72L, 20, 10)).thenReturn(1);
        when(logs.adjustment("request-1")).thenReturn(null, "7/+20 点，余额更正");
        assertTrue(service.adjust(7, change).getSuccess());
        assertTrue(service.adjust(7, change).getSuccess());
        change.setPoints(30);
        assertFalse(service.adjust(7, change).getSuccess());
        verify(credits).addPoints(7L, 20);
        verify(credits).insertAvailableLedger(7L, 72L, 20, 10);
        verify(logs).insert("admin", "调整点数", "7", "+20 点，余额更正", "request-1");
    }

    @Test
    void insufficientFundsNeverWriteLedgerOrSuccessLog() {
        assertFalse(service.adjust(7, adjustment(-100)).getSuccess());
        verify(credits).deductAvailable(7, 100);
        verify(credits, never()).insertAvailableLedger(anyLong(), anyLong(), anyInt(), anyInt());
        verify(logs, never()).insert(any(), any(), any(), any(), any());
    }

    @Test
    void ledgerWriteFailureAbortsTheTransaction() {
        when(credits.addPoints(7, 1)).thenReturn(1);
        assertThrows(IllegalStateException.class, () -> service.adjust(7, adjustment(1)));
    }

    @Test
    void rejectionRequiresReasonAndOnlyTheDisplayedVersionMayBeReviewed() {
        AdminChange c = new AdminChange();
        c.setApproved(false);
        c.setVersion(3);
        assertFalse(service.review(8, 7, c).getSuccess());
        verifyNoInteractions(mapper);
        c.setReason("不符合活动主题");
        when(mapper.review(8, 7, 3, "REJECTED", c.getReason())).thenReturn(1,0);
        assertTrue(service.review(8, 7, c).getSuccess());
        assertFalse(service.review(8, 7, c).getSuccess());
        verify(log).record(eq("驳回投稿"), eq("8/7"), contains("不符合活动主题"));
    }

    @Test
    void extensionCannotOverlapANewerPaidPeriod() {
        MembershipPeriod first = new MembershipPeriod();
        first.setUserId(7L);
        first.setOrderId(1L);
        first.setEndTime(LocalDateTime.of(2030, 1, 1, 0, 0));
        MembershipPeriod next = new MembershipPeriod();
        next.setOrderId(2L);
        when(periods.selectById(1L)).thenReturn(first);
        when(periods.queryPaidPeriods(eq(7L), any())).thenReturn(List.of(first, next));
        AdminChange change = new AdminChange();
        change.setReason("补偿");
        change.setDays(1);
        change.setExpiresAt("2030-01-01T00:00:00.000000Z");
        assertFalse(service.extend(1, change).getSuccess());
        verify(periods, never()).updateById(any());
    }

    private MembershipPlanVO plan(int fee, int gift) {
        MembershipPlanVO p = new MembershipPlanVO();
        p.setMonthlyFeeFen(fee);
        p.setGiftPoints(gift);
        p.setName("测试套餐");
        p.setEnabled(true);
        return p;
    }

    @Test
    void noZeroOrNegativeUpgradeDifferences() {
        when(periods.plans(true)).thenAnswer(i -> new java.util.ArrayList<>(
                List.of(plan(10, 20),plan(20, 40),plan(30, 60))));
        assertFalse(service.editPlan("creator",plan(30,50)).getSuccess());
        assertFalse(service.editPlan("creator",plan(21,20)).getSuccess());
        assertTrue(service.editPlan("creator",plan(22,50)).getSuccess());
        verify(periods).updatePlan(argThat(p -> "creator".equals(p.getPlanCode()) && p.getMonthlyFeeFen()==22));
    }
}
