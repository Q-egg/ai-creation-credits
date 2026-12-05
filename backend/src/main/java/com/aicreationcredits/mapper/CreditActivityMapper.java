package com.aicreationcredits.mapper;

import com.aicreationcredits.entity.CreditActivity;
import com.aicreationcredits.vo.CreditActivityVO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface CreditActivityMapper extends BaseMapper<CreditActivity> {

    List<Long> queryActivityIds();

    List<CreditActivityVO> queryEnabledActivities();

    List<CreditActivityVO> queryLatestClaims(@Param("userId") Long userId, @Param("ids") List<String> ids);

    List<CreditActivityVO> querySeckillStocks(@Param("ids") List<String> ids);

}
