package com.aicreationcredits.service;

import com.aicreationcredits.common.Result;
import com.aicreationcredits.dto.AdminChange;
import com.aicreationcredits.dto.AdminQuery;
import com.aicreationcredits.entity.ImageFile;
import com.aicreationcredits.entity.MembershipPeriod;
import com.aicreationcredits.enums.MembershipPlanEnum;
import com.aicreationcredits.mapper.AdminLogMapper;
import com.aicreationcredits.mapper.AdminMapper;
import com.aicreationcredits.mapper.CreditClaimMapper;
import com.aicreationcredits.mapper.MembershipPeriodMapper;
import com.aicreationcredits.mapper.UserMapper;
import com.aicreationcredits.vo.ImageDownloadVO;
import com.aicreationcredits.vo.MembershipPlanVO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

import static com.aicreationcredits.constants.CreditConstants.LEDGER_ADMIN;
import static com.aicreationcredits.constants.SystemConstants.*;

@Service
@RequiredArgsConstructor
public class AdminOperationsService {
    private final AdminMapper mapper;
    private final AdminLog log;
    private final AdminLogMapper logs;
    private final UserMapper users;
    private final CreditClaimMapper credits;
    private final MembershipPeriodMapper periods;
    private final RechargeService recharge;
    private final ImageFileService files;
    private final CreditActivityCache activityCache;

    @Transactional(readOnly = true)
    public Result<Map<String,Object>> overview() {
        return Result.ok(Map.of("totals", mapper.overview(), "trend", mapper.trend()));
    }

    public Result<List<Map<String,Object>>> list(String section, AdminQuery q) {
        if (q.getCurrent() < 1 || q.getSize() < 1 || q.getSize() > PAGE_SIZE_LIMIT) return Result.fail(INVALID_PAGE);
        Page<Map<String,Object>> page = new Page<>(q.getCurrent(), q.getSize());
        page.setOptimizeCountSql(false);
        List<Map<String,Object>> rows;
        switch (section) {
            case "users": rows = mapper.users(page, q); break;
            case "members": rows = mapper.members(page, q); break;
            case "orders": rows = mapper.orders(page, q); break;
            case "ledger": rows = mapper.ledger(page, q); break;
            case "tasks": rows = mapper.tasks(page, q); break;
            case "submissions": rows = mapper.submissions(page, q); break;
            case "logs": rows = mapper.logs(page, q); break;
            default: return Result.fail("未知管理列表");
        }
        return Result.ok(rows, page.getTotal());
    }

    private boolean invalidReason(AdminChange body) {
        return body.getReason() == null || body.getReason().isBlank() || body.getReason().length() > 200;
    }

    @Transactional
    public Result<Void> ban(long userId, AdminChange body) {
        if (body.getBanned() == null || invalidReason(body)) return Result.fail("请选择账号状态并填写原因（1–200 字）");
        if (mapper.ban(userId, body.getBanned()) != 1) return Result.fail("账号不存在或状态已变化");
        log.record(body.getBanned() ? "封禁账号" : "解封账号", userId, body.getReason());
        return Result.ok();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result<Void> adjust(long userId, AdminChange body) {
        Integer points = body.getPoints();
        String key = body.getRequestId();
        if (points == null || points == 0 || points == Integer.MIN_VALUE || invalidReason(body)
                || key == null || !key.matches("[a-zA-Z0-9_-]{1,64}")) return Result.fail("请提供非零整数点数、调整原因及请求编号");
        if (users.lockById(userId) == null) return Result.fail("用户不存在");
        credits.lockAccount(userId);
        String detail = (points > 0 ? "+" : "") + points + " 点，" + body.getReason();
        String previous = logs.adjustment(key);
        if (previous != null) return previous.equals(userId + "/" + detail) ? Result.ok() : Result.fail("请求编号已使用");
        if (points < 0 && credits.deductAvailable(userId, -points) != 1) return Result.fail("可用点数不足，不能扣减冻结点数");
        if (points > 0 && credits.addPoints(userId, points) != 1) throw new IllegalStateException("调整点数失败");
        logs.insert("admin", "调整点数", String.valueOf(userId), detail, key);
        if (credits.insertAvailableLedger(userId, logs.lastId(), points, LEDGER_ADMIN) != 1) {
            throw new IllegalStateException("调整流水写入失败");
        }
        return Result.ok();
    }

    @Transactional
    public Result<Void> editPlan(String code, MembershipPlanVO plan) {
        MembershipPlanEnum tier = MembershipPlanEnum.fromCode(code);
        if (tier == null || plan.getName() == null || plan.getName().isBlank() || plan.getName().length() > 24
                || plan.getEnabled() == null || plan.getGiftPoints() == null || plan.getGiftPoints() <= 0
                || plan.getMonthlyFeeFen() == null || plan.getMonthlyFeeFen() <= 0) return Result.fail("请完整填写套餐、正整数月费（分）和赠点");
        plan.setPlanCode(code);
        plan.setName(plan.getName().strip());
        List<MembershipPlanVO> catalog = periods.plans(true);
        catalog.set(tier.ordinal(), plan);
        for (int i = 1; i < catalog.size(); i++) {
            MembershipPlanVO prev = catalog.get(i - 1), next = catalog.get(i);
            if (prev.getGiftPoints() >= next.getGiftPoints() || prev.getMonthlyFeeFen() >= next.getMonthlyFeeFen()) {
                return Result.fail("月费和赠点须随会员档位递增，确保升档差价有效");
            }
        }
        periods.updatePlan(plan);
        log.record("编辑套餐", code, plan.getName() + "，月费 " + plan.getMonthlyFeeFen() + " 分，赠 "
                + plan.getGiftPoints() + " 点，" + (plan.getEnabled() ? "在售" : "停售"));
        return Result.ok();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result<Void> extend(long orderId, AdminChange change) {
        if (change.getDays() == null || change.getDays() < 1 || invalidReason(change)) return Result.fail("请填写延长天数与原因");
        MembershipPeriod found = periods.selectById(orderId);
        if (found == null) return Result.fail("会员周期不存在");
        credits.lockAccount(found.getUserId());
        List<MembershipPeriod> paid = periods.queryPaidPeriods(found.getUserId(), LocalDateTime.now(ZoneOffset.UTC));
        if (paid.isEmpty() || paid.get(paid.size()-1).getOrderId() != orderId) {
            return Result.fail("只能延长最后一个未结束的已付周期，请检查预约记录");
        }
        MembershipPeriod last = paid.get(paid.size()-1);
        String expires = last.getEndTime().format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSSSS'Z'"));
        if (!expires.equals(change.getExpiresAt())) return Result.fail("会员期限已变化，请刷新后重试");
        LocalDateTime end = last.getEndTime().plusDays(change.getDays());
        if (end.getYear() > 9999) return Result.fail("超出日期范围");
        last.setEndTime(end);
        periods.updateById(last);
        log.record("延长会员", orderId, "延长 " + change.getDays() + " 天，" + change.getReason());
        return Result.ok();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result<?> order(long orderId, String action, AdminChange body) {
        if (invalidReason(body)) return Result.fail("请填写操作原因（1–200 字）");
        boolean refund = "refund".equals(action);
        if (!refund && !"cancel".equals(action)) return Result.fail("订单操作无效");
        Result<?> result = recharge.manageOrder(String.valueOf(orderId), refund);
        if (result.getSuccess()) log.record(refund ? "订单退款" : "取消订单", orderId, body.getReason());
        return result;
    }

    public ImageDownloadVO submission(long activityId, long userId, int version) {
        ImageFile file = mapper.submittedImage(activityId, userId, version);
        return file == null ? null : files.readStoredImage(file);
    }

    @Transactional
    public Result<Void> review(long activityId, long userId, AdminChange body) {
        if (body.getVersion() == null || body.getApproved() == null) return Result.fail("请指定稿件版本和审核结果");
        if (!body.getApproved() && invalidReason(body)) return Result.fail("请填写驳回原因（1–200 字）");
        String note = body.getApproved() ? null : body.getReason();
        if (mapper.review(activityId, userId, body.getVersion(), body.getApproved() ? "APPROVED" : "REJECTED", note) != 1) {
            return Result.fail("稿件已变更或已审核，请刷新列表");
        }
        if (body.getApproved()) {
            activityCache.eligibleAfterCommit(activityId, userId);
        }
        log.record(body.getApproved() ? "通过投稿" : "驳回投稿", activityId + "/" + userId,
                "第 " + body.getVersion() + " 次投稿" + (note == null ? "" : "，" + note));
        return Result.ok();
    }
}
