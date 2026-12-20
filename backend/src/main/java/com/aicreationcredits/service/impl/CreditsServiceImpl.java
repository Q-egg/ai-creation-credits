package com.aicreationcredits.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.util.StrUtil;
import com.aicreationcredits.common.Result;
import com.aicreationcredits.service.AdminLog;
import com.aicreationcredits.dto.ActivitySubmissionDTO;
import com.aicreationcredits.dto.CreditsDTO;
import com.aicreationcredits.entity.CreditActivity;
import com.aicreationcredits.entity.CreditClaim;
import com.aicreationcredits.entity.CreditSeckillActivity;
import com.aicreationcredits.exception.CreditActivityValidationException;
import com.aicreationcredits.infra.RedisIdWorker;
import com.aicreationcredits.mapper.CreditActivityMapper;
import com.aicreationcredits.mq.CreditClaimMessage;
import com.aicreationcredits.mq.CreditClaimTask;
import com.aicreationcredits.service.CreditActivityCache;
import com.aicreationcredits.service.ICreditTimedActivityService;
import com.aicreationcredits.service.ICreditsClaimService;
import com.aicreationcredits.service.ICreditsService;
import com.aicreationcredits.utils.UserHolder;
import com.aicreationcredits.utils.ImageFormat;
import com.aicreationcredits.vo.CreditActivityVO;
import com.aicreationcredits.vo.CreditBalanceVO;
import com.aicreationcredits.vo.CreditClaimVO;
import com.aicreationcredits.vo.CreditLedgerVO;
import com.aicreationcredits.dto.CreditLedgerQueryDTO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import javax.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import static com.aicreationcredits.constants.CreditConstants.*;
import static com.aicreationcredits.constants.SystemConstants.INVALID_PAGE;
import static com.aicreationcredits.constants.SystemConstants.PAGE_SIZE_LIMIT;
import static com.aicreationcredits.constants.RedisConstants.*;


@Slf4j
@Service
public class CreditsServiceImpl extends ServiceImpl<CreditActivityMapper, CreditActivity> implements ICreditsService {

    private final TransactionTemplate claimTransaction;

    public CreditsServiceImpl(PlatformTransactionManager transactions) {
        claimTransaction = new TransactionTemplate(transactions);
        claimTransaction.setIsolationLevel(Isolation.READ_COMMITTED.value());
    }

    private static final String ADMIN_REQUIRED = "仅活动管理员可操作";

    @Value("${ai-creation-credits.activity-admin-ids:}")
    private Set<Long> activityAdminIds = Collections.emptySet();

    @Resource
    private ICreditsClaimService creditsClaimService;

    @Resource
    private AdminLog adminLog;

    @Resource
    private ICreditTimedActivityService creditTimedActivityService;

    @Resource
    private RedisIdWorker redisIdWorker;

    @Resource
    private CreditClaimTask creditClaimTask;

    @Resource
    private CreditActivityCache creditActivityCache;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Override
    public boolean isActivityAdmin() {
        return UserHolder.isConsoleSession() || (UserHolder.getUser() != null
                && activityAdminIds.contains(UserHolder.getUser().getId()));
    }

    @Override
    public Result<List<CreditActivityVO>> publicActivities() {
        return withRemainingStocks(getBaseMapper().queryPublicActivities());
    }

    @Override
    public Result<List<CreditActivityVO>> queryManagedActivities() {
        if (!isActivityAdmin()) {
            return Result.fail(ADMIN_REQUIRED);
        }
        return withRemainingStocks(getBaseMapper().queryManagedActivities());
    }

    private Result<List<CreditActivityVO>> withRemainingStocks(List<CreditActivityVO> activities) {
        Map<String, Integer> stocks = loadRemainingStocks(activities);
        activities.forEach(activity -> activity.setRemainingStock(stocks.get(activity.getActivityId())));
        return Result.ok(activities);
    }

    @Override
    public Result<List<CreditActivityVO>> queryCreditsActivities() {
        List<CreditActivityVO> activities = creditActivityCache.getActivities(getBaseMapper()::queryEnabledActivities);
        if (activities.isEmpty()) {
            return Result.ok(Collections.emptyList());
        }

        Long userId = UserHolder.getUser().getId();
        List<String> activityIds = activities.stream().map(CreditActivityVO::getActivityId)
                .collect(Collectors.toList());
        Map<String, CreditActivityVO> claims = getBaseMapper().queryLatestClaims(userId, activityIds).stream()
                .collect(Collectors.toMap(CreditActivityVO::getActivityId, Function.identity()));
        Map<String, CreditActivityVO> participation = getBaseMapper().queryParticipation(userId, activityIds).stream()
                .collect(Collectors.toMap(CreditActivityVO::getActivityId, Function.identity()));
        Map<String, Integer> stocks = loadRemainingStocks(activities);

        List<CreditActivityVO> result = new ArrayList<>(activities.size());
        for (CreditActivityVO activity : activities) {
            CreditActivityVO vo = new CreditActivityVO();
            BeanUtil.copyProperties(activity, vo, "remainingStock", "claimId", "claimStatus");
            vo.setRemainingStock(stocks.get(activity.getActivityId()));
            CreditActivityVO joined = participation.get(activity.getActivityId());
            long existing = activity.getParticipantCount() == null ? 0L : activity.getParticipantCount();
            vo.setParticipantCount(existing + (joined == null ? 0L : joined.getParticipantCount()));
            if (joined != null) {
                vo.setJoinedAt(joined.getJoinedAt());
                vo.setSubmittedTaskId(joined.getSubmittedTaskId());
                vo.setSubmittedAssetId(joined.getSubmittedAssetId());
                vo.setReviewStatus(joined.getReviewStatus());
                vo.setReviewNote(joined.getReviewNote());
            }

            CreditActivityVO claim = claims.get(activity.getActivityId());
            if (claim != null) {
                vo.setClaimId(claim.getClaimId());
                vo.setClaimStatus(claim.getClaimStatus());
            }
            result.add(vo);
        }
        return Result.ok(result);
    }

    private Map<String, Integer> loadRemainingStocks(List<CreditActivityVO> activities) {
        List<String> activityIds = activities.stream()
                .filter(activity -> Integer.valueOf(SECKILL_ACTIVITY).equals(activity.getType()))
                .map(CreditActivityVO::getActivityId).collect(Collectors.toList());
        Map<String, Integer> stocks = new HashMap<>();
        if (activityIds.isEmpty()) {
            return stocks;
        }

        List<String> keys = activityIds.stream().map(id -> CREDIT_STOCK_KEY_PREFIX + id)
                .collect(Collectors.toList());
        List<String> values = null;
        try {
            values = stringRedisTemplate.opsForValue().multiGet(keys);
        } catch (DataAccessException e) {
            log.warn("读取秒杀库存失败，查询数据库库存", e);
        }

        List<String> missingIds = new ArrayList<>();
        for (int i = 0; i < activityIds.size(); i++) {
            String id = activityIds.get(i);
            String value = values == null ? null : values.get(i);
            if (value == null) {
                missingIds.add(id);
            } else {
                stocks.put(id, Integer.valueOf(value));
            }
        }

        if (!missingIds.isEmpty()) {
            for (CreditActivityVO stock : getBaseMapper().querySeckillStocks(missingIds)) {
                stocks.put(stock.getActivityId(), stock.getRemainingStock());
            }
        }
        return stocks;
    }

    private long parsePositiveId(String value) {
        try {
            return Math.max(0, Long.parseLong(value));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private String participationError(CreditActivity activity) {
        if (activity.getStatus() != ACTIVITY_ENABLED) {
            return "活动未启用";
        }
        if (activity.getType() == SECKILL_ACTIVITY) {
            CreditSeckillActivity timed = creditsClaimService.findSeckillActivity(activity.getId());
            if (timed == null) {
                return "限时活动配置缺失";
            }
            LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
            if (now.isBefore(timed.getBeginTime())) {
                return "活动尚未开始";
            }
            if (!now.isBefore(timed.getEndTime())) {
                return "活动已结束";
            }
            creditClaimTask.warm(activity, timed);
        }
        return null;
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result<Void> joinActivity(String activityId) {
        long id = parsePositiveId(activityId);
        if (id == 0) {
            return Result.fail("活动 ID 无效");
        }
        CreditActivity activity = getBaseMapper().lockActivity(id, false);
        if (activity == null) {
            return Result.fail("活动不存在");
        }
        long userId = UserHolder.getUser().getId();
        if (getBaseMapper().canClaimParticipationReward(id, userId, false)) {
            return Result.ok();
        }
        String error = participationError(activity);
        if (error != null) {
            return Result.fail(error);
        }
        getBaseMapper().joinActivity(id, userId);
        if (activity.getType() == SECKILL_ACTIVITY && !Boolean.TRUE.equals(activity.getRequiresSubmission())) {
            creditActivityCache.eligibleAfterCommit(id, userId);
        }
        return Result.ok();
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result<Void> submitActivityWork(String activityId, ActivitySubmissionDTO body) {
        long id = parsePositiveId(activityId);
        boolean legacy = body.getTaskId() != null;
        if (legacy == (body.getAssetId() != null)) {
            return Result.fail("请选择一张作品");
        }
        long workId = parsePositiveId(legacy ? body.getTaskId() : body.getAssetId());
        if (id == 0 || workId == 0) {
            return Result.fail("活动或作品 ID 无效");
        }
        CreditActivity activity = getBaseMapper().lockActivity(id, false);
        if (activity == null || !Boolean.TRUE.equals(activity.getRequiresSubmission())) {
            return Result.fail("该活动没有作品提交环节");
        }
        long userId = UserHolder.getUser().getId();
        if (!getBaseMapper().canClaimParticipationReward(id, userId, false)) {
            return Result.fail("请先参加活动");
        }
        Long submitted = getBaseMapper().findSubmittedAssetId(id, userId, legacy);
        if (submitted != null) {
            return submitted == workId ? Result.ok() : Result.fail("该活动已提交作品");
        }
        String error = participationError(activity);
        if (error != null) {
            return Result.fail(error);
        }
        if (getBaseMapper().submitActivityWork(id, userId, workId, legacy) > 0) {
            if (activity.getType() == SECKILL_ACTIVITY && !Boolean.TRUE.equals(activity.getRequiresReview())) {
                creditActivityCache.eligibleAfterCommit(id, userId);
            }
            return Result.ok();
        }
        submitted = getBaseMapper().findSubmittedAssetId(id, userId, legacy);
        if (submitted != null) {
            return submitted == workId ? Result.ok() : Result.fail("该活动已提交作品");
        }
        return Result.fail("请选择本人已生成且仍可用的图像作品");
    }

    @Override
    public Result<CreditClaimVO> claimCredits(String activityId) {
        long id = parsePositiveId(activityId);
        if (id == 0) {
            return Result.fail("活动 ID 无效");
        }
        long userId = UserHolder.getUser().getId();
        long claimId = redisIdWorker.nextId(CREDIT_CLAIM_ID_PREFIX);
        List<?> cached = creditClaimTask.reserveCached(id, userId, claimId);
        if (cached != null && !cached.isEmpty() && CREDIT_CLAIM_CACHE_MISS.equals(cached.get(0))) {
            // 仅未预热、资格未知或缓存不完整的请求需要查库。售罄请求不占用事务连接。
            return claimTransaction.execute(tx -> claimWithDatabase(id, userId, claimId));
        }
        return reservationResult(cached);
    }

    private Result<CreditClaimVO> claimWithDatabase(long id, long userId, long claimId) {
        CreditActivity creditActivity = getBaseMapper().lockActivity(id, false);
        if (creditActivity == null) {
            return Result.fail("活动不存在");
        }
        CreditClaim existingClaim = creditsClaimService.findActiveClaim(userId, id);
        if (existingClaim != null) {
            if (existingClaim.getStatus() == CLAIM_PENDING) {
                creditClaimTask.recoverPending(CreditClaimMessage.fromClaim(existingClaim, creditActivity.getType()));
            }
            return Result.ok(toClaimVO(existingClaim));
        }

        if (creditActivity.getStatus() != ACTIVITY_ENABLED) {
            return Result.fail("活动未启用");
        }
        boolean requiresSubmission = Boolean.TRUE.equals(creditActivity.getRequiresSubmission());
        if (!getBaseMapper().canClaimParticipationReward(id, userId, requiresSubmission)) {
            if (Boolean.TRUE.equals(creditActivity.getRequiresReview())) return Result.fail("作品审核通过后可领取奖励");
            return Result.fail(requiresSubmission ? "参加活动并提交作品后可领取奖励" : "请先参加活动");
        }

        CreditSeckillActivity seckill = creditActivity.getType() == SECKILL_ACTIVITY
                ? creditsClaimService.findSeckillActivity(id) : null;
        List<?> reservation = creditClaimTask.reserve(creditActivity, seckill, Long.toString(userId), Long.toString(claimId));
        if (seckill != null) {
            creditActivityCache.eligibleAfterCommit(id, userId);
        }
        return reservationResult(reservation);
    }

    private Result<CreditClaimVO> reservationResult(List<?> reservation) {
        if (reservation == null || reservation.isEmpty()) {
            return Result.fail("暂时无法领取，请稍后重试");
        }

        String result = reservation.get(0).toString();
        switch (result) {
            case CREDIT_CLAIM_DISABLED:
                return Result.fail("活动未启用");
            case CREDIT_CLAIM_NO_CONFIG:
                return Result.fail("秒杀活动配置缺失");
            case CREDIT_CLAIM_NOT_STARTED:
                return Result.fail("秒杀活动尚未开始");
            case CREDIT_CLAIM_ENDED:
                return Result.fail("秒杀活动已结束");
            case CREDIT_CLAIM_SOLD_OUT:
                return Result.fail("秒杀名额已领完");
            case CREDIT_CLAIM_ACCEPTED:
            case CREDIT_CLAIM_REPEATED:
                CreditClaimMessage message = CreditClaimMessage.fromPendingMember(reservation.get(1).toString());
                CreditClaim claim = creditsClaimService.acceptClaim(message);
                if (CREDIT_CLAIM_ACCEPTED.equals(result)) {
                    creditClaimTask.publishAfterCommit(message);
                } else if (claim.getStatus() == CLAIM_PENDING) {
                    creditClaimTask.recoverPending(CreditClaimMessage.fromClaim(claim, message.getActivityType()));
                }
                if (claim.getStatus() == CLAIM_FAILED) {
                    return Result.fail("上一笔领取发放失败，请重试");
                }
                return Result.ok(toClaimVO(claim));
            default:
                return Result.fail("暂时无法领取，请稍后重试");
        }
    }

    @Override
    public Result<CreditClaimVO> queryClaimResult(String claimId) {
        long id;
        try {
            id = Long.parseLong(claimId);
        } catch (NumberFormatException e) {
            return Result.fail("领取 ID 无效");
        }
        if (id <= 0) {
            return Result.fail("领取 ID 无效");
        }

        Long userId = UserHolder.getUser().getId();
        CreditClaim claim = creditsClaimService.query().eq("id", id).eq("user_id", userId).one();
        if (claim == null) {
            return Result.fail("领取记录不存在");
        }

        CreditClaimVO vo = toClaimVO(claim);
        if (claim.getStatus() == CLAIM_GRANTED && claim.getGrantTime() != null) {
            vo.setGrantTime(claim.getGrantTime().toInstant(ZoneOffset.UTC).toString());
        }
        if (claim.getStatus() == CLAIM_FAILED) {
            vo.setFailureReason(claim.getFailureReason());
        }
        return Result.ok(vo);
    }

    @Override
    public Result<CreditBalanceVO> queryCreditBalance() {
        return Result.ok(creditsClaimService.queryBalance(UserHolder.getUser().getId()));
    }

    @Override
    public Result<List<CreditLedgerVO>> queryCreditLedger(CreditLedgerQueryDTO query) {
        if (query.getCurrent() < 1 || query.getSize() < 1 || query.getSize() > PAGE_SIZE_LIMIT) {
            return Result.fail(INVALID_PAGE);
        }
        if (query.getFrom() != null && query.getTo() != null && query.getFrom().isAfter(query.getTo())) {
            return Result.fail("开始日期不能晚于结束日期");
        }
        Page<CreditLedgerVO> page = creditsClaimService.queryLedger(UserHolder.getUser().getId(), query);
        return Result.ok(page.getRecords(), page.getTotal());
    }

    @Override
    @Transactional
    public Result<Map<String, String>> addNormalCredits(CreditsDTO creditsDTO) {
        if (!isActivityAdmin()) {
            return Result.fail(ADMIN_REQUIRED);
        }
        CreditActivity creditActivity = buildActivity(creditsDTO, NORMAL_ACTIVITY);
        if (!save(creditActivity)) {
            return Result.fail("创建普通领点活动失败");
        }

        Long activityId = creditActivity.getId();
        creditActivityCache.refreshAfterChange(getBaseMapper()::queryEnabledActivities);
        adminLog.record("创建活动", activityId, creditActivity.getTitle());
        return Result.ok(Collections.singletonMap("activityId", activityId.toString()));
    }

    @Override
    @Transactional
    public Result<Map<String, String>> addTimedCredits(CreditsDTO creditsDTO) {
        if (!isActivityAdmin()) {
            return Result.fail(ADMIN_REQUIRED);
        }
        CreditActivity creditActivity = buildActivity(creditsDTO, SECKILL_ACTIVITY);
        CreditSeckillActivity timedActivity = buildTimedActivity(creditsDTO);
        if (!save(creditActivity)) {
            return Result.fail("创建限时领点活动失败");
        }

        Long activityId = creditActivity.getId();
        timedActivity.setActivityId(activityId);
        if (!creditTimedActivityService.save(timedActivity)) {
            throw new IllegalStateException("限时领点配置保存失败，activityId=" + activityId);
        }

        creditActivityCache.refreshAfterChange(getBaseMapper()::queryEnabledActivities);
        adminLog.record("创建活动", activityId, creditActivity.getTitle());
        return Result.ok(Collections.singletonMap("activityId", activityId.toString()));
    }

    @Override
    @Transactional
    public Result<Void> editActivity(String activityId, CreditsDTO body) {
        if (!isActivityAdmin()) {
            return Result.fail(ADMIN_REQUIRED);
        }
        long id = parsePositiveId(activityId);
        CreditActivity activity = getBaseMapper().lockActivity(id, true);
        if (activity == null) {
            return Result.fail("活动不存在");
        }
        boolean editRules = body.getRequiresReview() != null || body.getGrantPoints() != null || body.getRequiresSubmission() != null
                || body.getFestival() != null || body.getTotalStock() != null
                || body.getBeginTime() != null || body.getEndTime() != null;
        CreditActivity changes = new CreditActivity();
        changes.setId(id);
        setActivityText(changes, body);
        if (editRules) {
            if (activity.getType() != SECKILL_ACTIVITY) {
                return Result.fail("常规活动仅可修改名称、说明和封面");
            }
            setActivityRules(changes, body, SECKILL_ACTIVITY);
            CreditSeckillActivity timed = buildTimedActivity(body);
            timed.setActivityId(id);
            if (getBaseMapper().editUpcomingActivity(timed) != 1) {
                return Result.fail("活动已开始，仅可修改名称、说明和封面");
            }
            // 持有活动独占锁期间清掉旧库存。首次领取由 Lua 按已提交的名额初始化。
            stringRedisTemplate.delete(CREDIT_STOCK_KEY_PREFIX + id);
        }
        adminLog.record("编辑活动", id, changes.getTitle());
        return updateActivity(changes);
    }

    @Override
    @Transactional
    public Result<Void> setActivityEnabled(String activityId, boolean enabled) {
        if (!isActivityAdmin()) {
            return Result.fail(ADMIN_REQUIRED);
        }
        CreditActivity changes = new CreditActivity();
        changes.setId(parsePositiveId(activityId));
        adminLog.record(enabled ? "上架活动" : "下架活动", activityId, "");
        changes.setStatus(enabled ? ACTIVITY_ENABLED : 0);
        return updateActivity(changes);
    }

    private Result<Void> updateActivity(CreditActivity changes) {
        if (!updateById(changes)) {
            throw new CreditActivityValidationException("活动不存在");
        }
        // 更新已取得活动行独占锁。清除许可后，新请求回源等事务提交，已预扣记录继续结算。
        if (Integer.valueOf(0).equals(changes.getStatus()) || changes.getGrantPoints() != null) {
            stringRedisTemplate.delete(CREDIT_SECKILL_KEY_PREFIX + changes.getId());
        }
        creditActivityCache.refreshAfterChange(getBaseMapper()::queryEnabledActivities);
        return Result.ok();
    }

    private CreditSeckillActivity buildTimedActivity(CreditsDTO creditsDTO) {
        Integer totalStock = creditsDTO.getTotalStock();
        if (totalStock == null || totalStock <= 0) {
            throw new CreditActivityValidationException("总名额必须大于 0");
        }

        LocalDateTime beginTime = parseActivityTime(creditsDTO.getBeginTime(), "开始时间");
        LocalDateTime endTime = parseActivityTime(creditsDTO.getEndTime(), "结束时间");
        if (!beginTime.isBefore(endTime)) {
            throw new CreditActivityValidationException("开始时间须早于结束时间");
        }

        CreditSeckillActivity timedActivity = new CreditSeckillActivity();
        timedActivity.setTotalStock(totalStock);
        timedActivity.setStock(totalStock);
        timedActivity.setBeginTime(beginTime);
        timedActivity.setEndTime(endTime);
        return timedActivity;
    }

    private CreditActivity buildActivity(CreditsDTO creditsDTO, int activityType) {
        CreditActivity creditActivity = new CreditActivity();
        setActivityText(creditActivity, creditsDTO);
        setActivityRules(creditActivity, creditsDTO, activityType);
        creditActivity.setType(activityType);
        creditActivity.setStatus(ACTIVITY_ENABLED);
        return creditActivity;
    }

    private void setActivityText(CreditActivity creditActivity, CreditsDTO creditsDTO) {
        String title = StrUtil.trim(creditsDTO.getTitle());
        if (StrUtil.isBlank(title) || title.codePointCount(0, title.length()) > ACTIVITY_TITLE_MAX_LENGTH) {
            throw new CreditActivityValidationException("活动名称须为 1–80 字");
        }

        creditActivity.setTitle(title);
        String description = StrUtil.trim(creditsDTO.getDescription());
        if (description != null && description.codePointCount(0, description.length()) > 240) {
            throw new CreditActivityValidationException("活动说明最多 240 字");
        }
        creditActivity.setDescription(description);
        byte[] cover = creditsDTO.getCoverImage();
        if (cover != null) {
            String format = ImageFormat.coverFormat(cover);
            if (format == null) throw new CreditActivityValidationException(ImageFormat.COVER_ERROR);
            creditActivity.setCoverFormat(format);
            creditActivity.setCoverImage(cover);
        }
    }

    private void setActivityRules(CreditActivity creditActivity, CreditsDTO creditsDTO, int activityType) {
        Integer grantPoints = creditsDTO.getGrantPoints();
        if (grantPoints == null || grantPoints <= 0) {
            throw new CreditActivityValidationException("发放点数必须大于 0");
        }
        if (Boolean.TRUE.equals(creditsDTO.getFestival()) && activityType != SECKILL_ACTIVITY) {
            throw new CreditActivityValidationException("节日活动需要设置活动时间");
        }
        if (Boolean.TRUE.equals(creditsDTO.getRequiresReview()) && !Boolean.TRUE.equals(creditsDTO.getRequiresSubmission())) {
            throw new CreditActivityValidationException("仅投稿活动可启用人工审核");
        }
        creditActivity.setRequiresReview(creditsDTO.getRequiresReview());
        creditActivity.setRequiresSubmission(creditsDTO.getRequiresSubmission());
        creditActivity.setFestival(creditsDTO.getFestival());
        creditActivity.setGrantPoints(grantPoints);
    }

    private LocalDateTime parseActivityTime(String value, String field) {
        if (StrUtil.isBlank(value)) {
            throw new CreditActivityValidationException(field + "不能为空");
        }
        LocalDateTime time;
        try {
            time = OffsetDateTime.parse(value).withOffsetSameInstant(ZoneOffset.UTC)
                    .toLocalDateTime().truncatedTo(ChronoUnit.MILLIS);
        } catch (DateTimeException e) {
            throw new CreditActivityValidationException(field + "须为带时区的 ISO 8601 时间");
        }
        if (time.getYear() < MYSQL_DATETIME_MIN_YEAR || time.getYear() > MYSQL_DATETIME_MAX_YEAR) {
            throw new CreditActivityValidationException(field + "超出支持的时间范围");
        }
        return time;
    }

    private CreditClaimVO toClaimVO(CreditClaim claim) {
        CreditClaimVO creditClaimVO = new CreditClaimVO();
        creditClaimVO.setClaimId(claim.getId().toString());
        creditClaimVO.setActivityId(claim.getActivityId().toString());
        creditClaimVO.setStatus(claim.getStatus());
        creditClaimVO.setGrantPoints(claim.getGrantPoints());
        creditClaimVO.setAcceptTime(
                claim.getAcceptTime().toInstant(ZoneOffset.UTC).toString()
        );
        return creditClaimVO;
    }
}
