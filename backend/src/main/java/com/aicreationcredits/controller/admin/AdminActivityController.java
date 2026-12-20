package com.aicreationcredits.controller.admin;

import com.aicreationcredits.common.Result;
import com.aicreationcredits.dto.CreditsDTO;
import com.aicreationcredits.service.ICreditsService;
import com.aicreationcredits.vo.CreditActivityVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/credits/activities")
@RequiredArgsConstructor
public class AdminActivityController {
    private final ICreditsService creditsService;

    @GetMapping("/admin")
    public Result<Boolean> isActivityAdmin() {
        return Result.ok(creditsService.isActivityAdmin());
    }

    @GetMapping("/manage")
    public Result<List<CreditActivityVO>> queryManagedActivities() {
        return creditsService.queryManagedActivities();
    }

    @PatchMapping("/{activityId}")
    public Result<Void> editActivity(@PathVariable String activityId, @RequestBody CreditsDTO body) {
        return creditsService.editActivity(activityId, body);
    }

    @PatchMapping("/{activityId}/status")
    public Result<Void> setActivityEnabled(@PathVariable String activityId, @RequestParam boolean enabled) {
        return creditsService.setActivityEnabled(activityId, enabled);
    }

    @PostMapping
    public Result<Map<String, String>> addNormalCredits(@RequestBody CreditsDTO creditsDTO) {
        return creditsService.addNormalCredits(creditsDTO);
    }

    @PostMapping("/timed")
    public Result<Map<String, String>> addTimedCredits(@RequestBody CreditsDTO creditsDTO) {
        return creditsService.addTimedCredits(creditsDTO);
    }
}
