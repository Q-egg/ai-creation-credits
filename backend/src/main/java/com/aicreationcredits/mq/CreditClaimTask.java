package com.aicreationcredits.mq;

import com.aicreationcredits.entity.CreditActivity;
import com.aicreationcredits.entity.CreditSeckillActivity;
import com.aicreationcredits.infra.Transactions;
import com.aicreationcredits.mapper.CreditClaimMapper;
import com.aicreationcredits.service.ICreditsClaimService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static com.aicreationcredits.constants.CreditConstants.SECKILL_ACTIVITY;
import static com.aicreationcredits.constants.MqConstants.CREDIT_CLAIM_KEY;
import static com.aicreationcredits.constants.MqConstants.CREDIT_CLAIM_QUEUE;
import static com.aicreationcredits.constants.MqConstants.ORDER_EXCHANGE;
import static com.aicreationcredits.constants.RedisConstants.*;

@Slf4j
@Component
@RequiredArgsConstructor
public class CreditClaimTask {

    private static final DefaultRedisScript<List> RESERVE = new DefaultRedisScript<>();
    private static final DefaultRedisScript<Long> FINISH = new DefaultRedisScript<>();
    private static final DefaultRedisScript<List> RETRY = new DefaultRedisScript<>();

    static {
        RESERVE.setLocation(new ClassPathResource(CREDIT_CLAIM_RESERVE_SCRIPT));
        RESERVE.setResultType(List.class);
        FINISH.setLocation(new ClassPathResource(CREDIT_CLAIM_FINISH_SCRIPT));
        FINISH.setResultType(Long.class);
        RETRY.setLocation(new ClassPathResource(CLAIM_PENDING_ORDERS_SCRIPT));
        RETRY.setResultType(List.class);
    }

    private final StringRedisTemplate stringRedisTemplate;
    private final TaskPublisher publisher;
    private final ICreditsClaimService creditsClaimService;
    private final CreditClaimMapper claims;
    private long recoveryCursor;

    public List<?> reserveCached(long activityId, long userId, long claimId) {
        return stringRedisTemplate.execute(RESERVE, keys(activityId), Long.toString(userId),
                Long.toString(claimId), Long.toString(activityId));
    }

    // 报名、投稿已在共享锁中读到规则，顺便预热。空用户只初始化，不占名额。
    public void warm(CreditActivity activity, CreditSeckillActivity seckill) {
        try {
            reserve(activity, seckill, "", "");
        } catch (DataAccessException e) {
            log.warn("秒杀预热失败，领取时重新加载，activityId={}", activity.getId(), e);
        }
    }

    public List<?> reserve(CreditActivity activity, CreditSeckillActivity seckill, String userId, String claimId) {
        return stringRedisTemplate.execute(RESERVE, keys(activity.getId()), userId, claimId,
                activity.getId().toString(), activity.getGrantPoints().toString(), activity.getType().toString(),
                activity.getStatus().toString(), seckill == null ? "" : seckill.getStock().toString(),
                seckill == null ? "" : Long.toString(seckill.getBeginTime().toInstant(ZoneOffset.UTC).toEpochMilli()),
                seckill == null ? "" : Long.toString(seckill.getEndTime().toInstant(ZoneOffset.UTC).toEpochMilli()),
                seckill == null || seckill.getTotalStock() == null ? "" : seckill.getTotalStock().toString());
    }

    public void publishAfterCommit(CreditClaimMessage message) {
        Transactions.afterCommit(() -> publish(message));
    }

    private void publish(CreditClaimMessage message) {
        publisher.send(ORDER_EXCHANGE, CREDIT_CLAIM_KEY, message);
    }

    public void recoverPending(CreditClaimMessage message) {
        try {
            if (Boolean.TRUE.equals(stringRedisTemplate.opsForZSet().addIfAbsent(CREDIT_CLAIM_PENDING_KEY, message.pendingMember(),
                    System.currentTimeMillis()))) {
                publish(message);
            }
        } catch (DataAccessException e) {
            log.warn("恢复待投递记录失败，claimId={}", message.getClaimId(), e);
        }
    }

    @Scheduled(fixedDelay = CREDIT_CLAIM_RETRY_INTERVAL_MILLIS)
    public void retryPendingClaims() {
        long now = System.currentTimeMillis();
        List<?> members;
        try {
            members = stringRedisTemplate.execute(RETRY, Collections.singletonList(CREDIT_CLAIM_PENDING_KEY),
                    Long.toString(now - CREDIT_CLAIM_RETRY_AFTER_MILLIS), Long.toString(now),
                    Integer.toString(CREDIT_CLAIM_RETRY_BATCH_SIZE));
        } catch (DataAccessException unavailable) {
            log.warn("领取待投递集合暂不可用，等待下轮补投");
            return;
        }
        if (members == null) return;
        for (Object member : members) {
            try {
                publish(CreditClaimMessage.fromPendingMember(member.toString()));
            } catch (IllegalArgumentException e) {
                log.error("领取待投递记录格式错误，member={}", member, e);
            }
        }
    }

    // Redis 待投递集合丢失时，从已提交的领取单恢复，翻页避免坏消息挡住后续记录。
    @Scheduled(fixedDelay = CREDIT_CLAIM_RETRY_AFTER_MILLIS)
    public void recoverMissingClaims() {
        LocalDateTime before = LocalDateTime.now(ZoneOffset.UTC).minus(CREDIT_CLAIM_RETRY_AFTER_MILLIS, ChronoUnit.MILLIS);
        List<CreditClaimMessage> batch = claims.staleClaims(recoveryCursor, before, CREDIT_CLAIM_RETRY_BATCH_SIZE);
        for (CreditClaimMessage message : batch) {
            recoverPending(message);
        }
        recoveryCursor = batch.size() < CREDIT_CLAIM_RETRY_BATCH_SIZE ? 0 : batch.get(batch.size() - 1).getClaimId();
    }

    @RabbitListener(queues = CREDIT_CLAIM_QUEUE)
    public void receive(CreditClaimMessage message) {
        boolean granted = creditsClaimService.grantClaim(message);
        // MySQL 已提交后才清理待投递记录，消费异常时由定时任务继续补投。
        stringRedisTemplate.execute(FINISH, keys(message.getActivityId()), Long.toString(message.getUserId()),
                message.pendingMember(), granted ? "1" : "0", message.getActivityType() == SECKILL_ACTIVITY ? "1" : "0");
    }

    private List<String> keys(long activityId) {
        return Arrays.asList(CREDIT_CLAIM_KEY_PREFIX + activityId, CREDIT_STOCK_KEY_PREFIX + activityId,
                CREDIT_CLAIM_PENDING_KEY, CREDIT_SECKILL_KEY_PREFIX + activityId);
    }
}
