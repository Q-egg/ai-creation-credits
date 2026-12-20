package com.aicreationcredits.service.impl;

import com.aicreationcredits.dto.UserDTO;
import com.aicreationcredits.entity.MembershipPeriod;
import com.aicreationcredits.entity.RechargeOrder;
import com.aicreationcredits.infra.RedisIdWorker;
import com.aicreationcredits.mapper.CreditClaimMapper;
import com.aicreationcredits.mapper.MembershipPeriodMapper;
import com.aicreationcredits.mapper.RechargeOrderMapper;
import com.aicreationcredits.service.ICreditsClaimService;
import com.aicreationcredits.task.PaymentTimeoutService;
import com.aicreationcredits.utils.UserHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RechargeServiceTest {

    private final RechargeOrderMapper orders = mock(RechargeOrderMapper.class);
    private final MembershipPeriodMapper periods = mock(MembershipPeriodMapper.class);
    private final CreditClaimMapper credits = mock(CreditClaimMapper.class);
    private final ICreditsClaimService grants = mock(ICreditsClaimService.class);
    private final RechargeServiceImpl service = spy(new RechargeServiceImpl(orders, periods, credits,
            grants, mock(RedisIdWorker.class), mock(PaymentTimeoutService.class)));
    private final RechargeOrder order = new RechargeOrder();
    private final MembershipPeriod period = new MembershipPeriod();
    private final LocalDateTime now = LocalDateTime.of(2027, 1, 30, 18, 0);

    @BeforeEach
    void setUp() {
        UserDTO user = new UserDTO();
        user.setId(101L);
        UserHolder.saveUser(user);
        doReturn(now).when(service).now();
        order.setId(81001L);
        order.setUserId(user.getId());
        order.setPlanCode("creator");
        order.setType("MEMBERSHIP");
        order.setAmountFen(5900);
        order.setPoints(10000);
        order.setStatus("PAID");
        order.setPaidAt(now.minusHours(168));
        period.setPlanCode("creator");
        period.setOrderId(order.getId());
        period.setUserId(user.getId());
        period.setStartTime(order.getPaidAt());
        period.setActivatedAt(order.getPaidAt());
        when(orders.selectOne(any())).thenReturn(order);
        when(orders.selectById(order.getId())).thenReturn(order);
        when(periods.selectById(order.getId())).thenReturn(period);
    }

    @AfterEach
    void tearDown() {
        UserHolder.removeUser();
    }

    @Test
    void acceptsExactly168HoursAndDoesNotDeductTwice() {
        when(credits.deductAvailable(101L, 10000)).thenReturn(1);
        when(credits.insertAvailableLedger(101L, 81001L, -10000, 6)).thenReturn(1);
        assertEquals(10000, service.refund("81001").getData().getDeductedPoints());
        doReturn(now.plusDays(2)).when(service).now();
        assertEquals("REFUNDED", service.refund("81001").getData().getStatus());
        verify(credits).deductAvailable(101L, 10000);
        verify(credits).insertAvailableLedger(101L, 81001L, -10000, 6);
    }

    @Test
    void oneMillisecondLateKeepsOrderAndAccountIntact() {
        doReturn(now.plusNanos(1_000_000)).when(service).now();
        assertEquals("会员开通已超过7天，无法退款", service.refund("81001").getErrorMsg());
        assertEquals("PAID", order.getStatus());
        verify(credits, never()).deductAvailable(anyLong(), anyInt());
    }

    @Test
    void scheduledActivationGrantsOnceAndReplayedPaymentStaysUnactivated() {
        period.setActivatedAt(null);
        service.activate(period);
        service.activate(period);
        verify(grants).grantPoints(101L, 81001L, 10000, 5);
        assertNull(service.pay("81001").getData().getActivatedAt());
    }

    @Test
    void monthEndUsesBeijingCalendar() {
        order.setStatus("PENDING");
        order.setPayDeadline(now.plusMinutes(1));
        assertTrue(service.pay("81001").getSuccess());
        ArgumentCaptor<MembershipPeriod> created = ArgumentCaptor.forClass(MembershipPeriod.class);
        verify(periods).insert(created.capture());
        // 北京时间 1 月 31 日 02:00 到 2 月 28 日 02:00。
        assertEquals(LocalDateTime.of(2027, 2, 27, 18, 0), created.getValue().getEndTime());
    }
}
