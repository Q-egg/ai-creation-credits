package com.aicreationcredits.mapper;

import com.aicreationcredits.entity.ImageTaskReference;
import com.aicreationcredits.entity.ImageTask;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface ImageTaskMapper extends BaseMapper<ImageTask> {

    Long lockAvailablePoints(@Param("userId") long userId);

    Long lockActiveProject(@Param("userId") long userId, @Param("projectId") long projectId);

    boolean hasOtherSuccess(@Param("userId") long userId, @Param("taskId") long taskId);

    boolean hasPendingTask(@Param("userId") long userId);

    int freezePoints(@Param("userId") long userId, @Param("points") int points);

    int insertFreezeLedger(@Param("userId") long userId, @Param("taskId") long taskId,
                           @Param("points") int points, @Param("type") int type);

    List<Long> findDispatchableTasks(@Param("timeout") int timeout);

    int reserveDispatch(@Param("id") long id, @Param("interval") int interval, @Param("timeout") int timeout);

    List<ImageTask> findExpiredTasks(@Param("timeout") int timeout);

    int startTask(@Param("id") long id, @Param("timeout") int timeout);

    int claimSettlement(@Param("id") long id, @Param("timeout") int timeout, @Param("lease") int lease);

    int releaseSettlementClaim(@Param("id") long id);

    int saveProviderTask(@Param("id") long id, @Param("providerTaskId") String providerTaskId,
                         @Param("interval") int interval);

    int finishTask(@Param("id") long id, @Param("status") int status, @Param("timeout") int timeout,
                   @Param("resultRef") String resultRef, @Param("failureReason") String failureReason);

    int settlePoints(@Param("userId") long userId, @Param("points") int points,
                     @Param("availableDelta") int availableDelta);

    int insertSettlementLedger(@Param("userId") long userId, @Param("taskId") long taskId,
                               @Param("type") int type, @Param("points") int points,
                               @Param("availableDelta") int availableDelta);

    List<Long> queryMessages(Page<Long> page, @Param("userId") long userId, @Param("projectId") Long projectId,
                             @Param("sort") String sort);

    long countHistoryImages(@Param("userId") long userId, @Param("projectId") Long projectId);

    List<ImageTask> queryAttempts(@Param("userId") long userId, @Param("taskId") Long taskId,
                                  @Param("ids") List<Long> ids);

    List<ImageTaskReference> queryReferences(@Param("ids") List<Long> ids);
}
