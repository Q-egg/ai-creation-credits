package com.aicreationcredits.mapper;

import com.aicreationcredits.entity.CreditClaim;
import com.aicreationcredits.mq.CreditClaimMessage;
import com.aicreationcredits.entity.CreditSeckillActivity;
import com.aicreationcredits.vo.CreditBalanceVO;
import com.aicreationcredits.vo.CreditLedgerVO;
import com.aicreationcredits.dto.CreditLedgerQueryDTO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface CreditClaimMapper extends BaseMapper<CreditClaim> {

    CreditSeckillActivity findSeckillActivity(@Param("activityId") long activityId);

    List<CreditClaimMessage> staleClaims(@Param("afterId") long afterId, @Param("before") LocalDateTime before,
                                         @Param("limit") int limit);

    int lockAccount(@Param("userId") long userId);

    int deductStock(@Param("activityId") long activityId, @Param("acceptTime") LocalDateTime acceptTime);

    int deductAvailable(@Param("userId") long userId, @Param("points") int points);

    int addPoints(@Param("userId") long userId, @Param("points") int points);

    int insertAvailableLedger(@Param("userId") long userId, @Param("bizId") long bizId,
                              @Param("points") int points, @Param("type") int type);

    List<Long> signDates(@Param("userId") long userId, @Param("first") long first, @Param("today") long today);

    List<Integer> rewardTypes(@Param("userId") long userId);

    CreditBalanceVO queryBalance(@Param("userId") long userId);

    List<CreditLedgerVO> queryLedger(Page<CreditLedgerVO> page, @Param("userId") long userId,
                                    @Param("query") CreditLedgerQueryDTO query);
}
