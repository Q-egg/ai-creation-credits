package com.aicreationcredits.controller.user;

import com.aicreationcredits.common.Result;
import com.aicreationcredits.dto.ActivitySubmissionDTO;
import com.aicreationcredits.service.ICreditsService;
import com.aicreationcredits.vo.CreditActivityVO;
import com.aicreationcredits.vo.CreditBalanceVO;
import com.aicreationcredits.vo.CreditClaimVO;
import com.aicreationcredits.vo.CreditLedgerVO;
import com.aicreationcredits.dto.CreditLedgerQueryDTO;
import java.util.List;
import javax.annotation.Resource;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/credits")
public class CreditsController {

    @Resource
    private ICreditsService creditsService;

    @GetMapping("/public/activities")
    public Result<List<CreditActivityVO>> publicActivities() {
        return creditsService.publicActivities();
    }

    @GetMapping("/activities")
    public Result<List<CreditActivityVO>> queryCreditsActivities() {
        return creditsService.queryCreditsActivities();
    }

    @PostMapping("/activities/{activityId}/participation")
    public Result<Void> joinActivity(@PathVariable String activityId) {
        return creditsService.joinActivity(activityId);
    }

    @PutMapping("/activities/{activityId}/participation/submission")
    public Result<Void> submitActivityWork(@PathVariable String activityId, @RequestBody ActivitySubmissionDTO body) {
        return creditsService.submitActivityWork(activityId, body);
    }

    @PostMapping("/activities/{activityId}/claims")
    public Result<CreditClaimVO> claimCredits(@PathVariable String activityId)
    {
        return creditsService.claimCredits(activityId);
    }

    @GetMapping("/claims/{claimId}")
    public Result<CreditClaimVO> queryClaimResult(@PathVariable String claimId)
    {
        return creditsService.queryClaimResult(claimId);
    }

    @GetMapping("/balance")
    public Result<CreditBalanceVO> queryCreditBalance()
    {
        return creditsService.queryCreditBalance();
    }

    @GetMapping("/ledger")
    public Result<List<CreditLedgerVO>> queryCreditLedger(CreditLedgerQueryDTO query) {
        return creditsService.queryCreditLedger(query);
    }
}
