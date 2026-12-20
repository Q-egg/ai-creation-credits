package com.aicreationcredits.mq;

import com.aicreationcredits.task.PaymentTimeoutService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

import static com.aicreationcredits.constants.MqConstants.PAYMENT_TIMEOUT_QUEUE;
import static com.aicreationcredits.task.RechargeTimeoutHandler.BUSINESS;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PaymentTimeoutReplayTest {
    private final PaymentTimeoutService timeouts = mock(PaymentTimeoutService.class);
    private final PaymentTimeoutMessage message = new PaymentTimeoutMessage(BUSINESS, 42, 1);
    private JdbcTemplate jdbc;
    private PaymentTimeoutListener listener;

    @BeforeEach
    void setUp() {
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        jdbc = new JdbcTemplate(source);
        jdbc.execute("CREATE TABLE tb_order_dead_letter (replay_id VARCHAR(200) PRIMARY KEY,"
                + " state VARCHAR(12), retry_at DATETIME(3))");
        DeadLetterReplayService replay = new DeadLetterReplayService(new ObjectMapper(), jdbc,
                mock(RabbitTemplate.class), new TransactionTemplate(new DataSourceTransactionManager(source)), timeouts);
        listener = new PaymentTimeoutListener(timeouts, replay);
    }

    @Test
    void legacyPaymentTimeoutIsCompletedOnlyOnceUnderItsOriginalKey() {
        String key = "ai-creation-credits.order.payment.timeout/recharge/42/1";
        jdbc.update("INSERT INTO tb_order_dead_letter (replay_id, state) VALUES (?, 'SENT')", key);
        listener.receive(message, key);
        listener.receive(message, key);
        verify(timeouts).onCheck(message);
        assertEquals("DONE", jdbc.queryForObject("SELECT state FROM tb_order_dead_letter", String.class));
    }

    @Test
    void failedRechargeReplaySchedulesCompensation() {
        String key = PAYMENT_TIMEOUT_QUEUE + "/recharge/42/1";
        jdbc.update("INSERT INTO tb_order_dead_letter (replay_id, state) VALUES (?, 'PUBLISH')", key);
        doThrow(new IllegalStateException("模拟超时处理失败")).when(timeouts).onCheck(message);
        listener.receive(message, key);
        assertEquals("CANCEL", jdbc.queryForObject(
                "SELECT state FROM tb_order_dead_letter WHERE retry_at IS NOT NULL", String.class));
    }

    @Test
    void unrelatedSourceOrDifferentRevisionCannotTriggerRecharge() {
        assertThrows(IllegalArgumentException.class, () -> listener.receive(message, "other/recharge/42/1"));
        assertThrows(IllegalArgumentException.class, () -> listener.receive(message, PAYMENT_TIMEOUT_QUEUE + "/recharge/42/2"));
        verifyNoInteractions(timeouts);
    }
}
