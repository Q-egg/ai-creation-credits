package com.aicreationcredits.controller;


import com.aicreationcredits.dto.CreditsDTO;
import com.aicreationcredits.dto.Result;
import com.aicreationcredits.service.ICreditsService;
import org.springframework.web.bind.annotation.*;

import javax.annotation.Resource;

import static com.aicreationcredits.utils.CreditPageConstants.DEFAULT_CURRENT;
import static com.aicreationcredits.utils.CreditPageConstants.DEFAULT_SIZE;

@RestController
@RequestMapping("/credits")
public class CreditsController {

    @Resource
    private ICreditsService creditsService;


    @GetMapping("/activities")
    public Result queryCreditsActivities()
    {
        return creditsService.queryCreditsActivities();
    }

    @PostMapping("/activities/{activityId}/claims")
    public Result claimCredits(@PathVariable String activityId)
    {
        return creditsService.claimCredits(activityId);
    }

    @GetMapping("/claims/{claimId}")
    public Result queryClaimResult(@PathVariable String claimId)
    {
        return creditsService.queryClaimResult(claimId);
    }

    @GetMapping("/balance")
    public Result queryCreditBalance()
    {
        return creditsService.queryCreditBalance();
    }

    @GetMapping("/ledger")
    public Result queryCreditLedger(@RequestParam(defaultValue = DEFAULT_CURRENT) int current,
                                    @RequestParam(defaultValue = DEFAULT_SIZE) int size)
    {
        return creditsService.queryCreditLedger(current, size);
    }

    @PostMapping("/activities")
    public Result addNormalCredits(@RequestBody CreditsDTO creditsDTO){
        return creditsService.addNormalCredits(creditsDTO);
    }

    @PostMapping("/activities/timed")
    public Result addTimedCredits(@RequestBody CreditsDTO creditsDTO){
        return creditsService.addTimedCredits(creditsDTO);
    }
}
