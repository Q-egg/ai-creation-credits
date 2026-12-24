package com.aicreationcredits.mq;

import com.aicreationcredits.config.TrafficProtection;
import com.aicreationcredits.mapper.CreditClaimMapper;
import com.aicreationcredits.service.ICreditsClaimService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;

import static com.aicreationcredits.constants.MqConstants.*;
import static com.aicreationcredits.constants.RedisConstants.*;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

class CreditClaimTaskTest {
    private final TrafficProtection traffic = new TrafficProtection(new ObjectMapper());
    private final RabbitTemplate rabbit = mock(RabbitTemplate.class);
    private final CreditClaimMapper claims = mock(CreditClaimMapper.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final CreditClaimTask task = new CreditClaimTask(redis, new TaskPublisher(rabbit, traffic),
            mock(ICreditsClaimService.class), claims);
    private final CreditClaimMessage message = new CreditClaimMessage(42, 3, 1, 20, 1, 999);

    @Test
    void unavailablePendingSetDoesNotPublishOrReleaseStock() {
        when(redis.execute(any(org.springframework.data.redis.core.script.RedisScript.class),
                anyList(), anyString(), anyString(), anyString()))
                .thenThrow(new org.springframework.dao.QueryTimeoutException("Redis unavailable"));
        task.retryPendingClaims();
        verifyNoInteractions(rabbit, claims);
    }

    @Test
    void publishesOnlyAfterTheSqlCommit() {
        traffic.initialize();
        TransactionSynchronizationManager.initSynchronization();
        try {
            task.publishAfterCommit(message);
            verifyNoInteractions(rabbit);
            TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
            verify(rabbit).convertAndSend(ORDER_EXCHANGE, CREDIT_CLAIM_KEY, message);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void brokerFaultOpensTheCircuitWithoutDeletingPendingClaims() {
        traffic.getBroker().setFailuresToOpen(1);
        traffic.initialize();
        doThrow(new AmqpException("offline")).when(rabbit).convertAndSend(ORDER_EXCHANGE, CREDIT_CLAIM_KEY, message);
        task.publishAfterCommit(message);
        task.publishAfterCommit(message);
        assertTrue(traffic.getBroker().isOpen());
        verify(rabbit).convertAndSend(ORDER_EXCHANGE, CREDIT_CLAIM_KEY, message);
        verifyNoInteractions(redis);
    }

    @Test
    @SuppressWarnings("unchecked")
    void missingRedisPendingEntryIsRestoredOnlyOnce() {
        ZSetOperations<String,String> queue = mock(ZSetOperations.class);
        traffic.initialize();
        when(redis.opsForZSet()).thenReturn(queue);
        when(claims.staleClaims(eq(0L), any(), eq(CREDIT_CLAIM_RETRY_BATCH_SIZE))).thenReturn(List.of(message));
        when(queue.addIfAbsent(eq(CREDIT_CLAIM_PENDING_KEY), eq(message.pendingMember()), anyDouble()))
                .thenReturn(true, false);
        task.recoverMissingClaims();
        task.recoverMissingClaims();
        verify(rabbit).convertAndSend(ORDER_EXCHANGE, CREDIT_CLAIM_KEY, message);
    }
}
