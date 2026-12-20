package com.aicreationcredits.service;

import com.aicreationcredits.common.Result;
import com.aicreationcredits.vo.MembershipPlanVO;
import com.aicreationcredits.vo.MembershipVO;

import java.util.List;

public interface MembershipsService {
    Result<List<MembershipPlanVO>> getPlans();

    Result<MembershipVO> getMyMembership();
}
