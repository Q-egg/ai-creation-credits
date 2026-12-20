package com.aicreationcredits.mapper;

import com.aicreationcredits.entity.MembershipPeriod;
import com.aicreationcredits.vo.MembershipPlanVO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface MembershipPeriodMapper
        extends BaseMapper<MembershipPeriod> {

    List<MembershipPlanVO> plans(@Param("lock") boolean lock);

    int updatePlan(MembershipPlanVO plan);

    List<MembershipPeriod> findDuePeriods(@Param("now") LocalDateTime now);

    List<MembershipPeriod> queryPaidPeriods(
            @Param("userId") Long userId,
            @Param("now") LocalDateTime now
    );
}