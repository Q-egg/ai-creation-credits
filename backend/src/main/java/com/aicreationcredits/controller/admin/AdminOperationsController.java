package com.aicreationcredits.controller.admin;

import com.aicreationcredits.common.ImageResponse;
import com.aicreationcredits.common.Result;
import com.aicreationcredits.dto.AdminChange;
import com.aicreationcredits.dto.AdminQuery;
import com.aicreationcredits.dto.LoginFormDTO;
import com.aicreationcredits.service.IUserService;
import com.aicreationcredits.service.AdminOperationsService;
import com.aicreationcredits.service.MembershipsService;
import com.aicreationcredits.vo.MembershipPlanVO;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/admin")
@RequiredArgsConstructor
public class AdminOperationsController {
    private final AdminOperationsService operations;
    private final MembershipsService memberships;
    private final IUserService users;

    @GetMapping("/overview")
    public Result<Map<String,Object>> overview() {
        return operations.overview();
    }

    @GetMapping("/{section:users|members|orders|ledger|tasks|submissions|logs}")
    public Result<List<Map<String,Object>>> list(@PathVariable String section, AdminQuery query) {
        return operations.list(section, query);
    }

    @PostMapping("/users")
    public Result<String> createUser(@RequestBody LoginFormDTO body) {
        return users.createAccount(body);
    }

    @PatchMapping("/users/{userId}/status")
    public Result<Void> status(@PathVariable long userId, @RequestBody AdminChange body) {
        return operations.ban(userId, body);
    }

    @PostMapping("/users/{userId}/points")
    public Result<Void> points(@PathVariable long userId, @RequestBody AdminChange body) {
        return operations.adjust(userId, body);
    }

    @GetMapping("/plans")
    public Result<List<MembershipPlanVO>> plans() {
        return memberships.getPlans();
    }

    @PutMapping("/plans/{code}")
    public Result<Void> plan(@PathVariable String code, @RequestBody MembershipPlanVO plan) {
        return operations.editPlan(code, plan);
    }

    @PostMapping("/members/{orderId}/extend")
    public Result<Void> extend(@PathVariable long orderId, @RequestBody AdminChange body) {
        return operations.extend(orderId, body);
    }

    @PostMapping("/orders/{orderId}/{action:cancel|refund}")
    public Result<?> order(@PathVariable long orderId, @PathVariable String action, @RequestBody AdminChange body) {
        return operations.order(orderId, action, body);
    }

    @GetMapping("/submissions/{activityId}/{userId}/image")
    public ResponseEntity<Resource> image(@PathVariable long activityId, @PathVariable long userId, @RequestParam int version) {
        return ImageResponse.preview(operations.submission(activityId, userId, version));
    }

    @PutMapping("/submissions/{activityId}/{userId}/review")
    public Result<Void> review(@PathVariable long activityId, @PathVariable long userId, @RequestBody AdminChange body) {
        return operations.review(activityId, userId, body);
    }
}
