package com.aicreationcredits.service.impl;


import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.util.StrUtil;
import com.aicreationcredits.dto.CreditsDTO;
import com.aicreationcredits.dto.Result;
import com.aicreationcredits.entity.CreditActivity;
import com.aicreationcredits.entity.CreditClaim;
import com.aicreationcredits.entity.CreditSeckillActivity;
import com.aicreationcredits.mapper.CreditActivityMapper;
import com.aicreationcredits.mq.CreditClaimMessage;
import com.aicreationcredits.mq.CreditClaimTask;
import com.aicreationcredits.service.CreditActivityValidationException;
import com.aicreationcredits.service.ICreditTimedActivityService;
import com.aicreationcredits.service.ICreditsClaimService;
import com.aicreationcredits.service.ICreditsService;
import com.aicreationcredits.utils.CreditActivityCache;
import com.aicreationcredits.utils.RedisIdWorker;
import com.aicreationcredits.utils.UserHolder;
import com.aicreationcredits.vo.CreditActivityVO;
import com.aicreationcredits.vo.CreditClaimVO;
import com.aicreationcredits.vo.CreditLedgerVO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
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
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.aicreationcredits.utils.CreditConstants.*;
import static com.aicreationcredits.utils.CreditPageConstants.INVALID_PAGE;
import static com.aicreationcredits.utils.CreditPageConstants.MAX_SIZE;
import static com.aicreationcredits.utils.RedisConstants.*;


@Slf4j
@Service
public class CreditsServiceImpl extends ServiceImpl<CreditActivityMapper, CreditActivity> implements ICreditsService {

    @Resource
    private ICreditsClaimService creditsClaimService;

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
    public Result queryCreditsActivities() {
        List<CreditActivityVO> activities = creditActivityCache.getActivities(getBaseMapper()::queryEnabledActivities);
        if (activities.isEmpty()) {
            return Result.ok(Collections.emptyList());
        }

        Long userId = UserHolder.getUser().getId();
        List<String> activityIds = activities.stream().map(CreditActivityVO::getActivityId)
                .collect(Collectors.toList());
        Map<String, CreditActivityVO> claims = getBaseMapper().queryLatestClaims(userId, activityIds).stream()
                .collect(Collectors.toMap(CreditActivityVO::getActivityId, Function.identity()));
        Map<String, Integer> stocks = loadRemainingStocks(activities);

        List<CreditActivityVO> result = new ArrayList<>(activities.size());
        for (CreditActivityVO activity : activities) {
            CreditActivityVO vo = new CreditActivityVO();
            BeanUtil.copyProperties(activity, vo, "remainingStock", "claimId", "claimStatus");
            vo.setRemainingStock(stocks.get(activity.getActivityId()));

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

    @Override
    public Result claimCredits(String activityId) {
        long id;
        try {
            id = Long.parseLong(activityId);
        } catch (NumberFormatException e) {
            return Result.fail("活动 ID 无效");
        }
        if (id <= 0) {
            return Result.fail("活动 ID 无效");
        }
        CreditActivity creditActivity = creditActivityCache.findActivity(id, getBaseMapper()::queryActivityIds, this::getById);
        if(creditActivity == null){
            return Result.fail("活动不存在");
        }

        long userId = UserHolder.getUser().getId();
        CreditClaim existingClaim = creditsClaimService.findActiveClaim(userId, id);
        if (existingClaim != null) {
            if (existingClaim.getStatus() == CLAIM_PENDING) {
                creditClaimTask.recoverPending(CreditClaimMessage.fromClaim(existingClaim, creditActivity.getType()));
            }
            return Result.ok(toClaimVO(existingClaim));
        }

        CreditSeckillActivity seckill = creditActivity.getType() == SECKILL_ACTIVITY
                ? creditsClaimService.findSeckillActivity(id) : null;
        long claimId = redisIdWorker.nextId(CREDIT_CLAIM_ID_PREFIX);
        List<?> reservation = creditClaimTask.reserve(creditActivity, seckill, userId, claimId);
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
                    creditClaimTask.publish(message);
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
    public Result queryClaimResult(String claimId) {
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
    public Result queryCreditBalance() {
        return Result.ok(creditsClaimService.queryBalance(UserHolder.getUser().getId()));
    }

    @Override
    public Result queryCreditLedger(int current, int size) {
        if (current < 1 || size < 1 || size > MAX_SIZE) {
            return Result.fail(INVALID_PAGE);
        }
        Page<CreditLedgerVO> page = creditsClaimService.queryLedger(UserHolder.getUser().getId(), current, size);
        return Result.ok(page.getRecords(), page.getTotal());
    }

    @Override
    public Result addNormalCredits(CreditsDTO creditsDTO) {
        CreditActivity creditActivity = buildActivity(creditsDTO, NORMAL_ACTIVITY);
        if (!save(creditActivity)) {
            return Result.fail("创建普通领点活动失败");
        }

        Long activityId = creditActivity.getId();
        creditActivityCache.refreshAfterCreate(activityId, null, getBaseMapper()::queryEnabledActivities);
        return Result.ok(Collections.singletonMap("activityId", activityId.toString()));
    }

    @Override
    @Transactional
    public Result addTimedCredits(CreditsDTO creditsDTO) {
        CreditActivity creditActivity = buildActivity(creditsDTO, SECKILL_ACTIVITY);
        Integer totalStock = creditsDTO.getTotalStock();
        if (totalStock == null || totalStock <= 0) {
            throw new CreditActivityValidationException("总名额必须大于 0");
        }

        LocalDateTime beginTime = parseActivityTime(creditsDTO.getBeginTime(), "开始时间");
        LocalDateTime endTime = parseActivityTime(creditsDTO.getEndTime(), "结束时间");
        if (!beginTime.isBefore(endTime)) {
            throw new CreditActivityValidationException("开始时间须早于结束时间");
        }

        if (!save(creditActivity)) {
            return Result.fail("创建限时领点活动失败");
        }

        Long activityId = creditActivity.getId();
        CreditSeckillActivity timedActivity = new CreditSeckillActivity();
        timedActivity.setActivityId(activityId);
        timedActivity.setTotalStock(totalStock);
        timedActivity.setStock(totalStock);
        timedActivity.setBeginTime(beginTime);
        timedActivity.setEndTime(endTime);
        if (!creditTimedActivityService.save(timedActivity)) {
            throw new IllegalStateException("限时领点配置保存失败，activityId=" + activityId);
        }

        creditActivityCache.refreshAfterCreate(activityId, totalStock, getBaseMapper()::queryEnabledActivities);
        return Result.ok(Collections.singletonMap("activityId", activityId.toString()));
    }

    private CreditActivity buildActivity(CreditsDTO creditsDTO, int activityType) {
        String title = StrUtil.trim(creditsDTO.getTitle());
        if (StrUtil.isBlank(title) || title.codePointCount(0, title.length()) > ACTIVITY_TITLE_MAX_LENGTH) {
            throw new CreditActivityValidationException("活动名称须为 1–80 字");
        }

        Integer grantPoints = creditsDTO.getGrantPoints();
        if (grantPoints == null || grantPoints <= 0) {
            throw new CreditActivityValidationException("发放点数必须大于 0");
        }

        CreditActivity creditActivity = new CreditActivity();
        creditActivity.setTitle(title);
        creditActivity.setGrantPoints(grantPoints);
        creditActivity.setType(activityType);
        creditActivity.setStatus(ACTIVITY_ENABLED);
        return creditActivity;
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
