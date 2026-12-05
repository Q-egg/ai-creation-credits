package com.aicreationcredits.service;

import com.aicreationcredits.dto.CreditsDTO;
import com.aicreationcredits.dto.Result;
import com.aicreationcredits.entity.CreditActivity;
import com.baomidou.mybatisplus.extension.service.IService;

public interface ICreditsService extends IService<CreditActivity> {


    Result queryCreditsActivities();

    Result claimCredits(String activityId);

    Result queryClaimResult(String claimId);

    Result queryCreditBalance();

    Result queryCreditLedger(int current, int size);

    Result addNormalCredits(CreditsDTO creditsDTO);

    Result addTimedCredits(CreditsDTO creditsDTO);
}
