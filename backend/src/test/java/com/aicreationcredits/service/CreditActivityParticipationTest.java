package com.aicreationcredits.service;

import com.aicreationcredits.dto.UserDTO;
import com.aicreationcredits.dto.ActivitySubmissionDTO;
import com.aicreationcredits.dto.CreditsDTO;
import com.aicreationcredits.entity.CreditActivity;
import com.aicreationcredits.entity.CreditSeckillActivity;
import com.aicreationcredits.mapper.CreditActivityMapper;
import com.aicreationcredits.infra.RedisIdWorker;
import org.springframework.transaction.PlatformTransactionManager;
import java.util.List;
import com.aicreationcredits.mq.CreditClaimMessage;
import com.aicreationcredits.mq.CreditClaimTask;
import com.aicreationcredits.service.impl.CreditsServiceImpl;
import com.aicreationcredits.utils.UserHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Set;

import static com.aicreationcredits.constants.CreditConstants.ACTIVITY_ENABLED;
import static com.aicreationcredits.constants.CreditConstants.NORMAL_ACTIVITY;
import static com.aicreationcredits.constants.CreditConstants.SECKILL_ACTIVITY;
import static com.aicreationcredits.constants.RedisConstants.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CreditActivityParticipationTest {

    private final CreditActivityMapper mapper = mock(CreditActivityMapper.class);
    private final CreditActivityCache cache = mock(CreditActivityCache.class);
    private final ICreditsClaimService claims = mock(ICreditsClaimService.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final CreditClaimTask claimTask = mock(CreditClaimTask.class);
    private final CreditActivity activity = new CreditActivity();
    private final CreditsServiceImpl service = new CreditsServiceImpl(mock(PlatformTransactionManager.class));

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "baseMapper", mapper);
        RedisIdWorker ids = mock(RedisIdWorker.class);
        ReflectionTestUtils.setField(service, "redisIdWorker", ids);
        when(ids.nextId(CREDIT_CLAIM_ID_PREFIX)).thenReturn(123L);
        doReturn(List.of(CREDIT_CLAIM_CACHE_MISS)).when(claimTask).reserveCached(10L, 7L, 123L);
        ReflectionTestUtils.setField(service, "adminLog", mock(AdminLog.class));
        ReflectionTestUtils.setField(service, "creditActivityCache", cache);
        ReflectionTestUtils.setField(service, "creditsClaimService", claims);
        ReflectionTestUtils.setField(service, "stringRedisTemplate", redis);
        ReflectionTestUtils.setField(service, "creditClaimTask", claimTask);
        UserDTO user = new UserDTO();
        user.setId(7L);
        UserHolder.saveUser(user);
        activity.setId(10L);
        activity.setStatus(ACTIVITY_ENABLED);
        activity.setType(NORMAL_ACTIVITY);
        when(mapper.lockActivity(10L, false)).thenReturn(activity);
    }

    @AfterEach
    void clearUser() {
        UserHolder.removeUser();
    }

    @Test
    void soldOutDoesNotAcquireAnActivityLockOrReadUserClaims() {
        doReturn(List.of(CREDIT_CLAIM_SOLD_OUT)).when(claimTask).reserveCached(10L, 7L, 123L);
        assertEquals("秒杀名额已领完", service.claimCredits("10").getErrorMsg());
        verifyNoInteractions(mapper, claims);
    }

    @Test
    void onlyFirstReservationIsPublishedAndLongIdsStayExact() {
        CreditClaimMessage message = new CreditClaimMessage(9007199254740993L, 7L, 10L, 8, SECKILL_ACTIVITY, 123456L);
        doReturn(List.of(CREDIT_CLAIM_ACCEPTED, message.pendingMember()),
                List.of(CREDIT_CLAIM_REPEATED, message.pendingMember()))
                .when(claimTask).reserveCached(10L, 7L, 123L);
        when(claims.acceptClaim(message)).thenReturn(message.toClaim());
        assertEquals("9007199254740993", service.claimCredits("10").getData().getClaimId());
        assertEquals("9007199254740993", service.claimCredits("10").getData().getClaimId());
        verify(claimTask).publishAfterCommit(message);
        verify(claimTask).recoverPending(message);
        verifyNoInteractions(mapper);
    }

    @Test
    void pendingReviewCannotReserveStock() {
        activity.setRequiresSubmission(true);
        activity.setRequiresReview(true);
        when(mapper.canClaimParticipationReward(10L, 7L, true)).thenReturn(false);
        assertEquals("作品审核通过后可领取奖励", service.claimCredits("10").getErrorMsg());
        verify(claimTask, never()).reserve(any(), any(), any(), any());
    }

    @Test
    void directClaimCannotBypassParticipation() {
        assertEquals("请先参加活动", service.claimCredits("10").getErrorMsg());
        verify(claimTask, never()).reserve(any(), any(), any(), any());
    }

    @Test
    void joiningDoesNotIssueARewardAndDuplicateJoinIsSafe() {
        when(mapper.canClaimParticipationReward(10L, 7L, false)).thenReturn(false, true);
        assertTrue(service.joinActivity("10").getSuccess());
        assertTrue(service.joinActivity("10").getSuccess());
        verify(mapper).joinActivity(10L, 7L);
        verify(claimTask, never()).reserve(any(), any(), any(), any());
    }

    @Test
    void aCreativeActivityRequiresSubmissionEvenAfterJoining() {
        activity.setRequiresSubmission(true);
        when(mapper.canClaimParticipationReward(10L, 7L, false)).thenReturn(true);
        when(mapper.findSubmittedAssetId(10L, 7L, true)).thenReturn(null);
        ActivitySubmissionDTO body = new ActivitySubmissionDTO();
        body.setTaskId("99");
        assertFalse(service.submitActivityWork("10", body).getSuccess());
        assertEquals("参加活动并提交作品后可领取奖励", service.claimCredits("10").getErrorMsg());
        verify(mapper).submitActivityWork(10L, 7L, 99L, true);
        verify(claimTask, never()).reserve(any(), any(), any(), any());
    }

    @Test
    void disabledActivityRejectsNewParticipationSubmissionsAndClaims() {
        activity.setStatus(0);
        activity.setRequiresSubmission(true);
        assertFalse(service.joinActivity("10").getSuccess());
        when(mapper.canClaimParticipationReward(10L, 7L, false)).thenReturn(true);
        ActivitySubmissionDTO body = new ActivitySubmissionDTO();
        body.setAssetId("99");
        assertFalse(service.submitActivityWork("10", body).getSuccess());
        assertEquals("活动未启用", service.claimCredits("10").getErrorMsg());
        verify(mapper, never()).submitActivityWork(10L, 7L, 99L, false);
        verify(claimTask, never()).reserve(any(), any(), any(), any());
    }

    @Test
    void disablingActivityDoesNotCancelPreviouslyAcceptedClaims() {
        activity.setStatus(0);
        CreditClaimMessage pending = new CreditClaimMessage(123L, 7L, 10L, 8, NORMAL_ACTIVITY, 12345L);
        when(claims.findActiveClaim(7L, 10L)).thenReturn(pending.toClaim());
        assertEquals("123", service.claimCredits("10").getData().getClaimId());
        verify(claimTask).recoverPending(pending);
    }

    @Test
    void guestActivitiesDoNotRequireAnIdentityOrLookUpPrivateState() {
        UserHolder.removeUser();
        assertFalse(service.isActivityAdmin());
        assertTrue(service.publicActivities().getData().isEmpty());
        verify(mapper).queryPublicActivities();
        verifyNoInteractions(claims, claimTask);
    }

    @Test
    void noAdministrationAccessByDefaultOrForUnlistedUsers() {
        assertFalse(service.isActivityAdmin());
        ReflectionTestUtils.setField(service, "activityAdminIds", Set.of(17L, 70L));
        CreditsDTO body = new CreditsDTO();
        assertFalse(service.queryManagedActivities().getSuccess());
        assertFalse(service.addNormalCredits(body).getSuccess());
        assertFalse(service.addTimedCredits(body).getSuccess());
        assertFalse(service.editActivity("10", body).getSuccess());
        assertFalse(service.setActivityEnabled("10", false).getSuccess());
        verifyNoInteractions(mapper, redis);
    }

    @Test
    void editingCopyAndTogglingStatusDoNotResetRulesOrStock() {
        authorizeAdmin();
        CreditsDTO body = new CreditsDTO();
        body.setTitle("  春日创作  ");
        body.setDescription("");
        assertTrue(service.editActivity("10", body).getSuccess());
        verify(mapper).updateById(argThat(row -> "春日创作".equals(row.getTitle())
                && "".equals(row.getDescription()) && row.getStatus() == null && row.getGrantPoints() == null));
        body.setGrantPoints(200);
        assertFalse(service.editActivity("10", body).getSuccess());
        assertTrue(service.setActivityEnabled("10", false).getSuccess());
        verify(mapper).updateById(argThat(row -> Integer.valueOf(0).equals(row.getStatus()) && row.getTitle() == null));
        verify(mapper, never()).editUpcomingActivity(any());
        verify(redis).delete(CREDIT_SECKILL_KEY_PREFIX + 10L);
    }

    @Test
    void upcomingTimedActivityCanChangeRulesWithoutRepublishingOrReusingOldStock() {
        authorizeAdmin();
        activity.setType(SECKILL_ACTIVITY);
        when(mapper.editUpcomingActivity(any())).thenReturn(1);
        assertTrue(service.editActivity("10", timedBody()).getSuccess());
        verify(mapper).editUpcomingActivity(argThat(row -> row.getActivityId() == 10L
                && row.getBeginTime().getHour() == 2 && row.getStock() == 12 && row.getTotalStock() == 12));
        verify(mapper).updateById(argThat(row -> row.getGrantPoints() == 9 && row.getFestival()
                && row.getRequiresSubmission() && row.getStatus() == null));
        verify(redis).delete(CREDIT_STOCK_KEY_PREFIX + 10L);
        verify(cache).refreshAfterChange(any());
    }

    @Test
    void timedActivityThatStartedDuringEditingCannotHaveItsRulesOverwritten() {
        authorizeAdmin();
        activity.setType(SECKILL_ACTIVITY);
        when(mapper.editUpcomingActivity(any())).thenReturn(0);
        assertFalse(service.editActivity("10", timedBody()).getSuccess());
        verify(mapper, never()).updateById(any());
        verifyNoInteractions(redis);
    }

    @Test
    void authorizedCreationPersistsBothPartsOfTimedActivityAndRefreshesListings() {
        authorizeAdmin();
        ICreditTimedActivityService timed = mock(ICreditTimedActivityService.class);
        ReflectionTestUtils.setField(service, "creditTimedActivityService", timed);
        when(mapper.insert(any())).thenAnswer(call -> {
            call.<CreditActivity>getArgument(0).setId(11L);
            return 1;
        });
        when(timed.save(any())).thenReturn(true);
        assertEquals("11", service.addTimedCredits(timedBody()).getData().get("activityId"));
        verify(timed).save(argThat((CreditSeckillActivity row) -> row.getActivityId() == 11L && row.getStock() == 12));
        verify(cache).refreshAfterChange(any());
    }

    private void authorizeAdmin() {
        ReflectionTestUtils.setField(service, "activityAdminIds", Set.of(7L));
        when(mapper.lockActivity(10L, true)).thenReturn(activity);
        when(mapper.updateById(any())).thenReturn(1);
    }

    private CreditsDTO timedBody() {
        CreditsDTO body = new CreditsDTO();
        body.setTitle("春节创作");
        body.setFestival(true);
        body.setRequiresSubmission(true);
        body.setGrantPoints(9);
        body.setTotalStock(12);
        body.setBeginTime("2028-01-25T10:00:00+08:00");
        body.setEndTime("2028-02-05T10:00:00+08:00");
        return body;
    }
}
