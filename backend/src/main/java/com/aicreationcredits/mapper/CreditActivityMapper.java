package com.aicreationcredits.mapper;

import com.aicreationcredits.entity.CreditActivity;
import com.aicreationcredits.entity.CreditSeckillActivity;
import com.aicreationcredits.vo.CreditActivityVO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface CreditActivityMapper extends BaseMapper<CreditActivity> {

    List<CreditActivityVO> queryEnabledActivities();

    List<CreditActivityVO> queryPublicActivities();

    List<CreditActivityVO> queryManagedActivities();

    CreditActivity lockActivity(@Param("id") long id, @Param("editing") boolean editing);

    int editUpcomingActivity(CreditSeckillActivity activity);

    List<CreditActivityVO> queryLatestClaims(@Param("userId") Long userId, @Param("ids") List<String> ids);

    List<CreditActivityVO> querySeckillStocks(@Param("ids") List<String> ids);

    List<CreditActivityVO> queryParticipation(@Param("userId") long userId, @Param("ids") List<String> ids);

    boolean canClaimParticipationReward(@Param("activityId") long activityId, @Param("userId") long userId,
                                        @Param("requiresSubmission") boolean requiresSubmission);

    int joinActivity(@Param("activityId") long activityId, @Param("userId") long userId);

    int submitActivityWork(@Param("activityId") long activityId, @Param("userId") long userId,
                           @Param("assetId") long assetId, @Param("legacy") boolean legacy);

    Long findSubmittedAssetId(@Param("activityId") long activityId, @Param("userId") long userId,
                              @Param("legacy") boolean legacy);

}
