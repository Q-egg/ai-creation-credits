package com.aicreationcredits.service.impl;

import com.aicreationcredits.common.Result;
import com.aicreationcredits.dto.RechargeDTO;
import com.aicreationcredits.entity.MembershipPeriod;
import com.aicreationcredits.entity.RechargeOrder;
import com.aicreationcredits.enums.MembershipPlanEnum;
import com.aicreationcredits.infra.RedisIdWorker;
import com.aicreationcredits.mapper.CreditClaimMapper;
import com.aicreationcredits.mapper.MembershipPeriodMapper;
import com.aicreationcredits.mapper.RechargeOrderMapper;
import com.aicreationcredits.service.RechargeService;
import com.aicreationcredits.service.ICreditsClaimService;
import com.aicreationcredits.task.PaymentTimeoutService;
import com.aicreationcredits.utils.UserHolder;
import com.aicreationcredits.vo.RechargeOrderVO;
import com.aicreationcredits.vo.MembershipPlanVO;
import com.aicreationcredits.vo.RechargeOrderVO.*;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import static com.aicreationcredits.constants.CreditConstants.*;
import static com.aicreationcredits.constants.SystemConstants.*;
import static com.aicreationcredits.task.RechargeTimeoutHandler.BUSINESS;
import static com.aicreationcredits.utils.IdUtils.*;

@Service
@RequiredArgsConstructor
@Transactional(isolation = Isolation.READ_COMMITTED)
public class RechargeServiceImpl implements RechargeService {

    private static final ZoneId BEIJING = ZoneId.of("Asia/Shanghai");
    private static final String MEMBER = "MEMBERSHIP";
    private static final String POINTS = "POINTS";
    private static final Set<String> STATUSES = Set.of("PENDING", "PAID", "CANCELLED", "CLOSED", "REFUNDED");

    private final RechargeOrderMapper orders;
    private final MembershipPeriodMapper periods;
    private final CreditClaimMapper credits;
    private final ICreditsClaimService claimService;
    private final RedisIdWorker ids;
    private final PaymentTimeoutService timeouts;

    @Override
    public Result<Created> create(RechargeDTO dto) {
        if (!isValidRequestId(dto.getRequestId())) {
            return Result.fail("请求 ID 须为 1–64 个 ASCII 字符");
        }
        boolean member = MEMBER.equals(dto.getType());
        if (!member && !POINTS.equals(dto.getType())) {
            return Result.fail("充值类型无效");
        }
        MembershipPlanEnum plan = MembershipPlanEnum.fromCode(dto.getPlanCode());
        if (member && (plan == null || dto.getPoints() != null)) {
            return Result.fail("会员套餐参数无效");
        }
        if (!member && (dto.getPlanCode() != null || dto.getPoints() == null || dto.getPoints() <= 0)) {
            return Result.fail("充值点数须为正整数");
        }

        long userId = UserHolder.getUser().getId();
        credits.lockAccount(userId);
        RechargeOrder order = orders.selectOne(new QueryWrapper<RechargeOrder>()
                .eq("user_id", userId).eq("request_id", dto.getRequestId()));
        if (order != null) {
            if (!dto.getType().equals(order.getType()) || !Objects.equals(dto.getPlanCode(), order.getPlanCode())
                    || !member && !dto.getPoints().equals(order.getPoints())) {
                return Result.fail("请求 ID 已用于其他下单参数");
            }
            return Result.ok(new RechargeOrderVO(order).created());
        }

        LocalDateTime now = now();
        order = new RechargeOrder();
        order.setUserId(userId);
        order.setRequestId(dto.getRequestId());
        order.setType(dto.getType());
        if (member) {
            List<MembershipPlanVO> catalog = periods.plans(false);
            MembershipPlanVO offer = catalog.get(plan.ordinal());
            if (!offer.getEnabled()) return Result.fail("套餐已停售");
            order.setPlanCode(plan.getPlanCode());
            order.setTitle(offer.getName());
            order.setAmountFen(offer.getMonthlyFeeFen());
            order.setPoints(offer.getGiftPoints());
            MembershipPeriod current = currentPeriod(periods.queryPaidPeriods(userId, now), now);
            if (current != null) {
                MembershipPlanEnum previous = MembershipPlanEnum.fromCode(current.getPlanCode());
                if (previous == null) {
                    return Result.fail("会员套餐不存在");
                }
                if (plan.ordinal() > previous.ordinal()) {
                    MembershipPlanVO base = catalog.get(previous.ordinal());
                    order.setUpgradePeriodId(current.getOrderId());
                    order.setPreviousPlanCode(previous.getPlanCode());
                    order.setAmountFen(offer.getMonthlyFeeFen() - base.getMonthlyFeeFen());
                    order.setPoints(offer.getGiftPoints() - base.getGiftPoints());
                }
            }
        } else {
            order.setTitle("点数充值");
            order.setPoints(dto.getPoints());
            order.setAmountFen(dto.getPoints());
        }
        long acceptedAt = now.toInstant(ZoneOffset.UTC).toEpochMilli();
        long deadline = timeouts.deadline(BUSINESS, acceptedAt);
        order.setId(ids.nextId(BUSINESS));
        order.setStatus("PENDING");
        order.setCreateTime(now);
        order.setPayDeadline(LocalDateTime.ofInstant(Instant.ofEpochMilli(deadline), ZoneOffset.UTC));
        orders.insert(order);
        timeouts.register(BUSINESS, order.getId(), acceptedAt, deadline);
        return Result.ok(new RechargeOrderVO(order).created());
    }

    @Override
    public Result<Payment> pay(String orderId) {
        RechargeOrder order = lockOrder(orderId);
        if (order == null) {
            return Result.fail("订单不存在");
        }
        if ("PAID".equals(order.getStatus())) {
            // 预约支付时尚未生效，之后重发支付仍返回首次支付结果。
            if (MEMBER.equals(order.getType()) && (order.getUpgradePeriodId() != null
                    || order.getPaidAt().equals(periods.selectById(order.getId()).getActivatedAt()))) {
                order.setActivatedAt(order.getPaidAt());
            }
            return Result.ok(new RechargeOrderVO(order).payment());
        }
        LocalDateTime now = now();
        if (!pending(order, now)) {
            return Result.fail("订单已超时或当前状态不能支付");
        }

        if (MEMBER.equals(order.getType())) {
            String error = applyMembership(order, now);
            if (error != null) {
                return Result.fail(error);
            }
        }
        order.setStatus("PAID");
        order.setPaidAt(now);
        orders.updateById(order);
        if (POINTS.equals(order.getType()) || order.getActivatedAt() != null) {
            claimService.grantPoints(order.getUserId(), order.getId(), order.getPoints(), LEDGER_RECHARGE);
        }
        return Result.ok(new RechargeOrderVO(order).payment());
    }

    private String applyMembership(RechargeOrder order, LocalDateTime now) {
        List<MembershipPeriod> paid = periods.queryPaidPeriods(order.getUserId(), now);
        MembershipPeriod current = currentPeriod(paid, now);
        MembershipPlanEnum target = MembershipPlanEnum.fromCode(order.getPlanCode());
        MembershipPlanEnum previous = current == null ? null : MembershipPlanEnum.fromCode(current.getPlanCode());
        if (target == null || current != null && previous == null) {
            return "会员套餐不存在";
        }
        // 下单后原周期到期或档位变化，不能把差价订单当作整月订单支付。
        boolean upgrade = previous != null && target.ordinal() > previous.ordinal();
        if (order.getUpgradePeriodId() != null) {
            if (!upgrade || !current.getOrderId().equals(order.getUpgradePeriodId())
                    || !current.getPlanCode().equals(order.getPreviousPlanCode())) {
                return "会员状态已变化，请重新下单";
            }
            current.setPlanCode(order.getPlanCode());
            periods.updateById(current);
            order.setActivatedAt(now);
            return null;
        }

        if (upgrade) {
            return "会员状态已变化，请重新下单";
        }
        LocalDateTime start = now;
        for (MembershipPeriod existing : paid) {
            if (!nextMonth(start).isAfter(existing.getStartTime())) {
                break;
            }
            start = existing.getEndTime();
        }
        MembershipPeriod period = new MembershipPeriod();
        period.setOrderId(order.getId());
        period.setUserId(order.getUserId());
        period.setPlanCode(order.getPlanCode());
        period.setStartTime(start);
        period.setEndTime(nextMonth(start));
        if (start.equals(now)) {
            period.setActivatedAt(now);
            order.setActivatedAt(now);
        }
        periods.insert(period);
        return null;
    }

    @Override
    public void activate(MembershipPeriod due) {
        credits.lockAccount(due.getUserId());
        RechargeOrder order = orders.selectById(due.getOrderId());
        MembershipPeriod period = periods.selectById(due.getOrderId());
        LocalDateTime now = now();
        if (!"PAID".equals(order.getStatus()) || period.getActivatedAt() != null || period.getStartTime().isAfter(now)) {
            return;
        }
        period.setActivatedAt(now);
        periods.updateById(period);
        claimService.grantPoints(order.getUserId(), order.getId(), order.getPoints(), LEDGER_RECHARGE);
    }

    @Override
    @Transactional(readOnly = true)
    public Result<RechargeOrderVO> detail(String orderId) {
        Long id = parsePositiveId(orderId);
        if (id == null) {
            return Result.fail("订单不存在");
        }
        List<RechargeOrder> rows = orders.queryOrders(null, UserHolder.getUser().getId(), id, null, null);
        return rows.isEmpty() ? Result.fail("订单不存在") : Result.ok(new RechargeOrderVO(rows.get(0)));
    }

    @Override
    @Transactional(readOnly = true)
    public Result<List<RechargeOrderVO>> list(String type, String status, int current, int size) {
        if (current < 1 || size < 1 || size > PAGE_SIZE_LIMIT) {
            return Result.fail(INVALID_PAGE);
        }
        if (type != null && !MEMBER.equals(type) && !POINTS.equals(type) || status != null && !STATUSES.contains(status)) {
            return Result.fail("订单类型或状态无效");
        }
        Page<RechargeOrder> page = new Page<>(current, size);
        List<RechargeOrderVO> rows = orders.queryOrders(page, UserHolder.getUser().getId(), null, type, status)
                .stream().map(RechargeOrderVO::new).collect(Collectors.toList());
        return Result.ok(rows, page.getTotal());
    }

    @Override
    public Result<Cancellation> cancel(String orderId) {
        return cancelLocked(lockOrder(orderId));
    }

    private Result<Cancellation> cancelLocked(RechargeOrder order) {
        if (order == null) {
            return Result.fail("订单不存在");
        }
        if (!"CANCELLED".equals(order.getStatus())) {
            if (!pending(order, now())) {
                return Result.fail("只能取消未超时的待支付订单");
            }
            order.setStatus("CANCELLED");
            orders.updateById(order);
        }
        return Result.ok(new Cancellation(order.getId().toString(), order.getStatus()));
    }

    @Override
    public Result<Refund> refund(String orderId) {
        LocalDateTime requestedAt = now();
        return refundLocked(lockOrder(orderId), requestedAt);
    }

    @Override
    public Result<?> manageOrder(String orderId, boolean refund) {
        if (!UserHolder.isConsoleSession()) return Result.fail("仅管理端可操作");
        RechargeOrder found = orders.selectById(orderId);
        if (found == null) return Result.fail("订单不存在");
        RechargeOrder locked = lockOrder(orderId, found.getUserId());
        return refund ? refundLocked(locked, now()) : cancelLocked(locked);
    }

    private Result<Refund> refundLocked(RechargeOrder order, LocalDateTime requestedAt) {
        if (order == null) {
            return Result.fail("订单不存在");
        }
        boolean refunded = "REFUNDED".equals(order.getStatus());
        if (!refunded && !"PAID".equals(order.getStatus())) {
            return Result.fail("只能退款已支付的订单");
        }

        int points = order.getPoints();
        boolean upgrade = order.getUpgradePeriodId() != null;
        MembershipPeriod period = null;
        if (MEMBER.equals(order.getType())) {
            period = periods.selectById(upgrade ? order.getUpgradePeriodId() : order.getId());
            order.setActivatedAt(upgrade ? order.getPaidAt() : period.getActivatedAt());
            if (order.getActivatedAt() == null) {
                points = 0;
            } else if (!refunded) {
                if (requestedAt.isAfter(order.getRefundDeadline())) {
                    return Result.fail("会员开通已超过7天，无法退款");
                }
                if (upgrade && !requestedAt.isBefore(period.getEndTime())) {
                    return Result.fail("原会员周期已结束，无法退款");
                }
                if (!period.getPlanCode().equals(order.getPlanCode())) {
                    return Result.fail("请先退回最近一笔升档订单");
                }
            }
        }
        if (!refunded) {
            if (points > 0) {
                if (credits.deductAvailable(order.getUserId(), points) != 1) {
                    return Result.fail("可用点数不足，无法退款");
                }
                if (credits.insertAvailableLedger(order.getUserId(), order.getId(), -points, LEDGER_REFUND) != 1) {
                    throw new IllegalStateException("退款流水写入失败，orderId=" + order.getId());
                }
            }
            if (upgrade) {
                period.setPlanCode(order.getPreviousPlanCode());
                periods.updateById(period);
            }
            // 已退款订单自动从已支付周期中排除，保留原生效时间供查询和重发。
            order.setStatus("REFUNDED");
            order.setRefundedAt(requestedAt);
            orders.updateById(order);
        }
        return Result.ok(new Refund(order.getId().toString(), order.getStatus(), order.getAmountFen(),
                points, order.getRefundedAt().toInstant(ZoneOffset.UTC).toString()));
    }

    private RechargeOrder lockOrder(String orderId) {
        return lockOrder(orderId, UserHolder.getUser().getId());
    }

    private RechargeOrder lockOrder(String orderId, long userId) {
        Long id = parsePositiveId(orderId);
        if (id == null) {
            return null;
        }
        credits.lockAccount(userId);
        return orders.selectOne(new QueryWrapper<RechargeOrder>()
                .eq("user_id", userId).eq("id", id).last("FOR UPDATE"));
    }

    private boolean pending(RechargeOrder order, LocalDateTime now) {
        if (!"PENDING".equals(order.getStatus())) {
            return false;
        }
        if (now.isBefore(order.getPayDeadline())) {
            return true;
        }
        order.setStatus("CLOSED");
        orders.updateById(order);
        return false;
    }

    private LocalDateTime nextMonth(LocalDateTime start) {
        return start.toInstant(ZoneOffset.UTC).atZone(BEIJING).plusMonths(1)
                .withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
    }

    private MembershipPeriod currentPeriod(List<MembershipPeriod> paid, LocalDateTime now) {
        return !paid.isEmpty() && paid.get(0).isActive(now) ? paid.get(0) : null;
    }

    LocalDateTime now() {
        return LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
    }
}
