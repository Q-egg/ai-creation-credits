package com.aicreationcredits.service;

import com.aicreationcredits.entity.CreditClaim;
import com.aicreationcredits.entity.CreditSeckillActivity;
import com.aicreationcredits.mq.CreditClaimMessage;
import com.aicreationcredits.vo.CreditBalanceVO;
import com.aicreationcredits.vo.CreditLedgerVO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.IService;

public interface ICreditsClaimService extends IService<CreditClaim> {

    CreditClaim findActiveClaim(long userId, long activityId);

    CreditSeckillActivity findSeckillActivity(long activityId);

    CreditClaim acceptClaim(CreditClaimMessage message);

    boolean grantClaim(CreditClaimMessage message);

    CreditBalanceVO queryBalance(long userId);

    Page<CreditLedgerVO> queryLedger(long userId, int current, int size);
}
