package com.hmdp.mq;

import com.hmdp.dto.Result;
import com.hmdp.dto.UserDTO;
import com.hmdp.service.IVoucherOrderService;
import com.hmdp.task.PaymentTimeoutService;
import com.hmdp.utils.UserHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.AopTestUtils;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import static com.hmdp.utils.MqConstants.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

// 仅在专用测试库、Redis 和 RabbitMQ 上运行。使用一次性空库，路由测试会临时解绑队列。
@SpringBootTest(properties = {
        "spring.sql.init.schema-locations=classpath:seckill-it-schema.sql,classpath:schema.sql",
        "spring.datasource.url=${SECKILL_IT_MYSQL_URL}", "spring.datasource.username=${SECKILL_IT_MYSQL_USER}",
        "spring.datasource.password=${SECKILL_IT_MYSQL_PASSWORD}",
        "spring.redis.host=127.0.0.1", "spring.redis.port=${SECKILL_IT_REDIS_PORT}", "spring.redis.password=",
        "spring.rabbitmq.host=127.0.0.1", "spring.rabbitmq.port=${SECKILL_IT_AMQP_PORT}",
        "spring.rabbitmq.username=guest", "spring.rabbitmq.password=guest", "spring.rabbitmq.virtual-host=/",
        "spring.rabbitmq.publisher-confirm-type=correlated", "spring.rabbitmq.publisher-returns=true",
        "spring.rabbitmq.template.mandatory=true", "hmdp.payment-timeout.policies.voucher-order.wait-time=15s"
})
@EnabledIfEnvironmentVariable(named = "SECKILL_IT_MYSQL_URL", matches = ".+")
class SeckillOrderIT {
    @Autowired IVoucherOrderService orders;
    @Autowired JdbcTemplate jdbc;
    @Autowired StringRedisTemplate redis;
    @SpyBean RabbitTemplate rabbit;
    @Autowired AmqpAdmin admin;
    @Autowired Binding seckillOrderBinding;
    @Autowired SeckillOrderRetryTask retries;
    @SpyBean PaymentTimeoutService timeouts;
    @SpyBean DeadLetterReplayService failures;

    private final long voucher = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
    private final long user = 21;
    private final String stockKey = "seckill:stock:" + voucher;

    @BeforeEach
    void offer() {
        UserDTO account = new UserDTO();
        account.setId(user);
        UserHolder.saveUser(account);
        jdbc.update("INSERT INTO tb_voucher(id,type,status) VALUES (?,1,1)", voucher);
        jdbc.update("INSERT INTO tb_seckill_voucher(voucher_id,stock,begin_time,end_time)"
                + " VALUES (?,2,NOW()-INTERVAL 1 DAY,NOW()+INTERVAL 1 DAY)", voucher);
        redis.opsForValue().set(stockKey, "2");
    }

    @AfterEach
    void clearUser() {
        UserHolder.removeUser();
    }

    private long reserve() throws InterruptedException {
        Result result = orders.seckillVoucher(voucher);
        assertTrue(result.getSuccess(), result.getErrorMsg());
        return Long.parseLong((String) result.getData());
    }

    private void awaitState(long id, int status, int stock) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(35).toNanos();
        while (true) {
            try {
                assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM tb_voucher_order WHERE id=? AND status=?",
                        Integer.class, id, status));
                assertEquals(stock, jdbc.queryForObject("SELECT stock FROM tb_seckill_voucher WHERE voucher_id=?",
                        Integer.class, voucher));
                assertEquals(String.valueOf(stock), redis.opsForValue().get(stockKey));
                return;
            } catch (AssertionError e) {
                if (System.nanoTime() >= deadline) {
                    throw e;
                }
                Thread.sleep(100);
            }
        }
    }

    @Test
    void duplicateFailurePreservesOrderAndTimeoutRestoresStockOnce() throws Exception {
        long id = reserve();
        assertFalse(orders.seckillVoucher(voucher).getSuccess());
        awaitState(id, 1, 1);
        VoucherOrderMessage duplicate = new VoucherOrderMessage();
        duplicate.setOrderId(id);
        duplicate.setUserId(user);
        duplicate.setVoucherId(voucher);
        rabbit.convertAndSend(ORDER_EXCHANGE, SECKILL_ORDER_KEY, duplicate);
        orders.closeFailedCreation(duplicate.toOrder(), true);
        awaitState(id, 1, 1);
        awaitState(id, 4, 2);
        long replacement = reserve();
        orders.handlerSeckillVoucherOrder(duplicate.toOrder());
        awaitState(replacement, 1, 1);
        assertEquals(String.valueOf(replacement), redis.opsForHash().get("seckill:reservation:" + voucher, Long.toString(user)));
    }

    @Test
    void unroutableOrderRetriesAndMissingRedisStockDefersRelease() throws Exception {
        long id;
        String member;
        admin.removeBinding(seckillOrderBinding);
        try {
            id = reserve();
            ArgumentCaptor<CorrelationData> confirm = ArgumentCaptor.forClass(CorrelationData.class);
            ArgumentCaptor<VoucherOrderMessage> message = ArgumentCaptor.forClass(VoucherOrderMessage.class);
            verify(rabbit).convertAndSend(eq(ORDER_EXCHANGE), eq(SECKILL_ORDER_KEY), message.capture(), confirm.capture());
            assertTrue(confirm.getValue().getFuture().get(5, TimeUnit.SECONDS).isAck());
            assertNotNull(confirm.getValue().getReturned());
            member = message.getValue().pendingMember();
            assertNotNull(redis.opsForZSet().score(SeckillOrderPublisher.PENDING_KEY, member));
        } finally {
            admin.declareBinding(seckillOrderBinding);
        }
        redis.opsForZSet().add(SeckillOrderPublisher.PENDING_KEY, member, 0);
        retries.retryPendingOrders();
        awaitState(id, 1, 1);

        redis.delete(stockKey);
        assertTrue(orders.cancelOrder(id).getSuccess());
        assertNull(redis.opsForValue().get(stockKey));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM tb_seckill_stock_release WHERE order_id=?",
                Integer.class, id));
        redis.opsForValue().set(stockKey, "1");
        awaitState(id, 4, 2);
    }

    @Test
    void conflictingMessageIsRetainedForReview() throws Exception {
        long id = reserve();
        awaitState(id, 1, 1);
        VoucherOrderMessage conflicting = new VoucherOrderMessage();
        conflicting.setOrderId(id);
        conflicting.setUserId(user + 1);
        conflicting.setVoucherId(voucher);
        rabbit.convertAndSend(ORDER_EXCHANGE, SECKILL_ORDER_KEY, conflicting);
        String key = SECKILL_ORDER_QUEUE + "/" + id;
        long deadline = System.nanoTime() + Duration.ofSeconds(12).toNanos();
        while (jdbc.queryForObject("SELECT COUNT(*) FROM tb_order_dead_letter WHERE replay_id=? AND state='REVIEW'",
                Integer.class, key) == 0) {
            assertTrue(System.nanoTime() < deadline, "订单身份冲突应进入人工核查");
            Thread.sleep(100);
        }
        awaitState(id, 1, 1);
    }

    @Test
    void exhaustedCreationAndReplayReleaseOnlyReservedStock() throws Exception {
        doThrow(new IllegalStateException("injected recovery database outage")).doCallRealMethod()
                .when(failures).recordFailure(eq(SECKILL_ORDER_QUEUE), any());
        PaymentTimeoutService target = AopTestUtils.getUltimateTargetObject(timeouts);
        doThrow(new IllegalStateException("injected registration failure")).when(target)
                .register(eq("voucher-order"), anyLong(), anyLong(), anyLong());
        long id = reserve();
        awaitState(id, 4, 2);
        assertEquals("DONE", jdbc.queryForObject("SELECT state FROM tb_order_dead_letter WHERE replay_id=?",
                String.class, SECKILL_ORDER_QUEUE + "/" + id));
        assertFalse(redis.opsForSet().isMember("seckill:order:" + voucher, Long.toString(user)));
    }
}
