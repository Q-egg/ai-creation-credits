package com.aicreationcredits.service.impl;


import com.aicreationcredits.entity.CreditClaim;
import com.aicreationcredits.entity.CreditSeckillActivity;
import com.aicreationcredits.mapper.CreditClaimMapper;
import com.aicreationcredits.mq.CreditClaimMessage;
import com.aicreationcredits.service.ICreditsClaimService;
import com.aicreationcredits.vo.CreditBalanceVO;
import com.aicreationcredits.vo.CreditLedgerVO;
import com.aicreationcredits.dto.CreditLedgerQueryDTO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static com.aicreationcredits.constants.CreditConstants.*;

@Service
public class CreditsClaimServiceImpl extends ServiceImpl<CreditClaimMapper, CreditClaim> implements ICreditsClaimService {

    @Override
    public CreditClaim findActiveClaim(long userId, long activityId) {
        return query().eq("user_id", userId).eq("activity_id", activityId)
                .in("status", CLAIM_PENDING, CLAIM_GRANTED)
                .orderByDesc("status", "accept_time", "id").last("LIMIT 1").one();
    }

    @Override
    public CreditSeckillActivity findSeckillActivity(long activityId) {
        return getBaseMapper().findSeckillActivity(activityId);
    }

    @Override
    public CreditBalanceVO queryBalance(long userId) {
        CreditBalanceVO balance = getBaseMapper().queryBalance(userId);
        return balance == null ? new CreditBalanceVO(0L, 0L) : balance;
    }

    @Override
    @Transactional(readOnly = true)
    public Page<CreditLedgerVO> queryLedger(long userId, CreditLedgerQueryDTO query) {
        Page<CreditLedgerVO> page = new Page<>(query.getCurrent(), query.getSize());
        page.setRecords(getBaseMapper().queryLedger(page, userId, query));
        return page;
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CreditClaim acceptClaim(CreditClaimMessage message) {
        getBaseMapper().lockAccount(message.getUserId());
        return findOrCreateClaim(message);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean grantClaim(CreditClaimMessage message) {
        getBaseMapper().lockAccount(message.getUserId());
        CreditClaim claim = findOrCreateClaim(message);
        if (claim.getId() != message.getClaimId()) {
            return false;
        }
        if (claim.getStatus() != CLAIM_PENDING) {
            return claim.getStatus() == CLAIM_GRANTED;
        }
        CreditClaim activeClaim = findActiveClaim(message.getUserId(), message.getActivityId());
        if (activeClaim != null && !activeClaim.getId().equals(claim.getId())) {
            finishClaim(claim.getId(), CLAIM_FAILED, null, "同一活动已受理其他领取记录");
            return false;
        }

        if (message.getActivityType() == SECKILL_ACTIVITY
                && getBaseMapper().deductStock(claim.getActivityId(), claim.getAcceptTime()) == 0) {
            finishClaim(claim.getId(), CLAIM_FAILED, null, "秒杀库存不足或受理时间无效");
            return false;
        }

        grantPoints(claim.getUserId(), claim.getId(), claim.getGrantPoints(), LEDGER_GRANT);
        finishClaim(claim.getId(), CLAIM_GRANTED, LocalDateTime.now(ZoneOffset.UTC), null);
        return true;
    }

    // 活动、充值和会员赠点均在调用方的账户事务中入账。
    @Override
    @Transactional
    public void grantPoints(long userId, long bizId, int points, int type) {
        if (getBaseMapper().addPoints(userId, points) != 1
                || getBaseMapper().insertAvailableLedger(userId, bizId, points, type) != 1) {
            throw new IllegalStateException("点数发放写入失败，bizId=" + bizId);
        }
    }

    private CreditClaim findOrCreateClaim(CreditClaimMessage message) {
        CreditClaim claim = getById(message.getClaimId());
        if (claim != null) {
            if (claim.getUserId() != message.getUserId() || claim.getActivityId() != message.getActivityId()) {
                throw new IllegalStateException("领取记录归属不一致，claimId=" + message.getClaimId());
            }
            return claim;
        }

        claim = findActiveClaim(message.getUserId(), message.getActivityId());
        if (claim != null) {
            return claim;
        }

        claim = message.toClaim();
        if (!save(claim)) {
            throw new IllegalStateException("领取记录保存失败，claimId=" + message.getClaimId());
        }
        return claim;
    }

    private void finishClaim(long claimId, int status, LocalDateTime grantTime, String failureReason) {
        boolean updated = update().set("status", status)
                .set("grant_time", grantTime).set("failure_reason", failureReason)
                .eq("id", claimId).eq("status", CLAIM_PENDING).update();
        if (!updated) {
            throw new IllegalStateException("领取状态更新失败，claimId=" + claimId);
        }
    }
}
