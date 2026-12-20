package com.aicreationcredits.service;

import com.aicreationcredits.common.Result;
import com.aicreationcredits.dto.ActivitySubmissionDTO;
import com.aicreationcredits.dto.CreditsDTO;
import com.aicreationcredits.entity.CreditActivity;
import com.aicreationcredits.vo.CreditActivityVO;
import com.aicreationcredits.vo.CreditBalanceVO;
import com.aicreationcredits.vo.CreditClaimVO;
import com.aicreationcredits.vo.CreditLedgerVO;
import com.aicreationcredits.dto.CreditLedgerQueryDTO;
import com.baomidou.mybatisplus.extension.service.IService;
import java.util.List;
import java.util.Map;

public interface ICreditsService extends IService<CreditActivity> {


    Result<List<CreditActivityVO>> publicActivities();

    Result<List<CreditActivityVO>> queryCreditsActivities();

    boolean isActivityAdmin();

    Result<List<CreditActivityVO>> queryManagedActivities();

    Result<Void> editActivity(String activityId, CreditsDTO body);

    Result<Void> setActivityEnabled(String activityId, boolean enabled);

    Result<Void> joinActivity(String activityId);

    Result<Void> submitActivityWork(String activityId, ActivitySubmissionDTO body);

    Result<CreditClaimVO> claimCredits(String activityId);

    Result<CreditClaimVO> queryClaimResult(String claimId);

    Result<CreditBalanceVO> queryCreditBalance();

    Result<List<CreditLedgerVO>> queryCreditLedger(CreditLedgerQueryDTO query);

    Result<Map<String, String>> addNormalCredits(CreditsDTO creditsDTO);

    Result<Map<String, String>> addTimedCredits(CreditsDTO creditsDTO);
}
