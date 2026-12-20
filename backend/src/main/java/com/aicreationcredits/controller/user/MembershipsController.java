package com.aicreationcredits.controller.user;


import com.aicreationcredits.common.Result;
import com.aicreationcredits.service.MembershipsService;
import com.aicreationcredits.vo.MembershipPlanVO;
import com.aicreationcredits.vo.MembershipVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;
import java.util.List;

@RestController
@RequestMapping("/memberships")
public class MembershipsController {

    @Resource
    private MembershipsService membershipsService;

    @GetMapping("/plans")
    public Result<List<MembershipPlanVO>> getPlans()
    {
        return membershipsService.getPlans();
    }

    @GetMapping("/me")
    public Result<MembershipVO> getMyMembership()
    {
        return membershipsService.getMyMembership();
    }
}
