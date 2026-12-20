package com.aicreationcredits.controller.user;

import com.aicreationcredits.config.MvcConfig;
import com.aicreationcredits.mapper.MembershipPeriodMapper;
import com.aicreationcredits.service.impl.MembershipsServiceImpl;
import com.aicreationcredits.utils.UserHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.transaction.AfterTransaction;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;

import static com.aicreationcredits.constants.RedisConstants.LOGIN_USER_KEY;
import static org.hamcrest.Matchers.contains;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(classes = MembershipsControllerTest.Config.class, properties = {
        "spring.datasource.url=jdbc:h2:mem:membership_test;MODE=MySQL",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.sql.init.mode=never"
})
@AutoConfigureMockMvc
@Transactional
class MembershipsControllerTest {

    @TestComponent
    @Configuration
    @EnableAutoConfiguration
    @MapperScan(basePackageClasses = MembershipPeriodMapper.class)
    @Import({MvcConfig.class, MembershipsController.class, MembershipsServiceImpl.class})
    static class Config {}

    private final LocalDateTime today = LocalDateTime.now(ZoneOffset.UTC).toLocalDate().atStartOfDay();

    @Autowired
    private JdbcTemplate db;

    @Autowired
    private MockMvc mvc;

    @MockBean
    private StringRedisTemplate redis;

    @Mock
    private HashOperations<String, Object, Object> sessions;

    @BeforeEach
    void setUpSessions() {
        when(redis.opsForHash()).thenReturn(sessions);
        when(sessions.entries(LOGIN_USER_KEY + "member-test")).thenReturn(Map.of("id", "101"));
        db.execute("CREATE TABLE IF NOT EXISTS tb_user (id BIGINT PRIMARY KEY, "
                + "public_no INT, phone VARCHAR(11), password VARCHAR(128), nick_name VARCHAR(32), icon VARCHAR(255), session_version BIGINT DEFAULT 0, banned TINYINT DEFAULT 0)");
        db.execute("MERGE INTO tb_user (id) KEY(id) VALUES (101)");
        db.execute("CREATE TABLE IF NOT EXISTS tb_membership_plan (plan_code VARCHAR PRIMARY KEY, name VARCHAR, "
                + "monthly_fee_fen INT, gift_points INT, enabled BOOLEAN)");
        db.update("MERGE INTO tb_membership_plan KEY(plan_code) VALUES ('light','轻享会员',2900,4000,true),"
                + "('creator','创作会员',5900,10000,true),('pro','专业会员',12900,23000,true)");
        db.execute("CREATE TABLE IF NOT EXISTS tb_recharge_order (id BIGINT PRIMARY KEY, "
                + "user_id BIGINT, type VARCHAR(20), status VARCHAR(20))");
        db.execute("CREATE TABLE IF NOT EXISTS tb_membership_period (order_id BIGINT PRIMARY KEY, "
                + "user_id BIGINT, plan_code VARCHAR(20), start_time DATETIME(3), "
                + "end_time DATETIME(3), activated_at DATETIME(3))");
    }

    @AfterTransaction
    void checkRollback() {
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM tb_membership_period", Integer.class));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM tb_recharge_order", Integer.class));
    }

    @AfterEach
    void checkSessionCleared() {
        try {
            assertNull(UserHolder.getUser());
        } finally {
            UserHolder.removeUser();
        }
    }

    @Test
    void returnsPlansInDisplayOrderForLoggedInUser() throws Exception {
        when(sessions.entries(LOGIN_USER_KEY + "plans-test")).thenReturn(Map.of("id", "101"));

        mvc.perform(get("/memberships/plans").header("Authorization", "plans-test"))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"success\":true,\"data\":["
                        + "{\"planCode\":\"light\",\"name\":\"轻享会员\",\"monthlyFeeFen\":2900,\"enabled\":true,\"giftPoints\":4000,\"pinLimit\":10},"
                        + "{\"planCode\":\"creator\",\"name\":\"创作会员\",\"monthlyFeeFen\":5900,\"enabled\":true,\"giftPoints\":10000,\"pinLimit\":50},"
                        + "{\"planCode\":\"pro\",\"name\":\"专业会员\",\"monthlyFeeFen\":12900,\"enabled\":true,\"giftPoints\":23000,\"pinLimit\":100}"
                        + "]}", true));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/memberships/plans", "/memberships/me"})
    void rejectsMissingToken(String path) throws Exception {
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/memberships/plans", "/memberships/me"})
    void rejectsExpiredToken(String path) throws Exception {
        when(sessions.entries(LOGIN_USER_KEY + "expired")).thenReturn(Map.of());

        mvc.perform(get(path).header("Authorization", "expired"))
                .andExpect(status().isUnauthorized());
    }

    private void period(long id, String plan, int start, int end, LocalDateTime activated) {
        db.update("INSERT INTO tb_recharge_order VALUES (?,101,'MEMBERSHIP','PAID')", id);
        db.update("INSERT INTO tb_membership_period VALUES (?,101,?,?,?,?)",
                id, plan, today.plusDays(start), today.plusDays(end), activated);
    }

    private ResultActions me() throws Exception {
        return mvc.perform(get("/memberships/me").header("Authorization", "member-test"))
                .andExpect(status().isOk());
    }

    private void expectFree() throws Exception {
        me().andExpect(content().json("{\"success\":true,\"data\":{\"active\":false,"
                + "\"planCode\":null,\"name\":null,\"orderId\":null,\"activatedAt\":null,"
                + "\"expiresAt\":null,\"refundDeadline\":null,\"allowedModels\":[\"mini\",\"normal\"],\"allowedQualities\":[\"1K\"]}}", true));
    }

    @Test
    void noOrders() throws Exception {
        expectFree();
    }

    @ParameterizedTest
    @CsvSource({"light,轻享会员", "creator,创作会员", "pro,专业会员"})
    void returnsCurrentPlanAndActualActivation(String code, String name) throws Exception {
        LocalDateTime activation = today.minusDays(2).plusMinutes(5);
        period(81001, code, -2, 28, activation);
        String[] models = "pro".equals(code) ? new String[]{"mini", "normal", "high", "max"}
                : new String[]{"mini", "normal", "high"};
        me().andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.errorMsg").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.data.active").value(true))
                .andExpect(jsonPath("$.data.planCode").value(code))
                .andExpect(jsonPath("$.data.name").value(name))
                .andExpect(jsonPath("$.data.orderId").isString())
                .andExpect(jsonPath("$.data.orderId").value("81001"))
                .andExpect(jsonPath("$.data.activatedAt").value(activation.toInstant(ZoneOffset.UTC).toString()))
                .andExpect(jsonPath("$.data.expiresAt").value(today.plusDays(28).toInstant(ZoneOffset.UTC).toString()))
                .andExpect(jsonPath("$.data.refundDeadline").value(activation.plusHours(168).toInstant(ZoneOffset.UTC).toString()))
                .andExpect(jsonPath("$.data.allowedModels", contains(models)))
                .andExpect(jsonPath("$.data.allowedQualities", contains("light".equals(code)
                        ? new String[]{"1K"} : new String[]{"1K", "2K"})));
    }

    @ParameterizedTest
    @ValueSource(strings = {"REFUNDED", "PENDING", "CANCELLED", "CLOSED"})
    void requiresPaidOrder(String status) throws Exception {
        period(1, "pro", -1, 29, today.minusDays(1));
        db.update("UPDATE tb_recharge_order SET status=? WHERE id=1", status);
        expectFree();
    }

    @Test
    void excludesOtherAccountsAndPointsOrders() throws Exception {
        for (int id = 1; id <= 3; id++) {
            period(id, "pro", -1, 29, today.minusDays(1));
        }
        db.update("UPDATE tb_recharge_order SET user_id=102 WHERE id IN (1,2)");
        db.update("UPDATE tb_membership_period SET user_id=102 WHERE order_id=1");
        db.update("UPDATE tb_recharge_order SET type='POINTS' WHERE id=3");
        expectFree();
    }

    @Test
    void expiredPeriodGivesNoBenefits() throws Exception {
        period(1, "pro", -30, 0, today.minusDays(30));
        expectFree();
    }

    @Test
    void doesNotGrantBenefitsBeforeActivation() throws Exception {
        period(1, "creator", 1, 31, null);
        expectFree();
        period(2, "pro", -1, 1, null);
        expectFree();
    }

    @Test
    void renewalExtendsExpiryUntilFirstGapWithoutChangingCurrentOrder() throws Exception {
        period(1, "creator", 20, 50, null);
        period(2, "creator", -10, 20, today.minusDays(10));
        period(3, "creator", 80, 110, null);
        period(4, "creator", 50, 80, null);
        db.update("UPDATE tb_recharge_order SET status='REFUNDED' WHERE id=4");
        me().andExpect(jsonPath("$.data.orderId").value("2"))
                .andExpect(jsonPath("$.data.expiresAt").value(today.plusDays(50).toInstant(ZoneOffset.UTC).toString()))
                .andExpect(jsonPath("$.data.refundDeadline").value(today.minusDays(3).toInstant(ZoneOffset.UTC).toString()));
    }

    @Test
    void scheduledDowngradeKeepsCurrentPermissions() throws Exception {
        period(1, "pro", -10, 20, today.minusDays(10));
        period(2, "light", 20, 50, null);
        me().andExpect(jsonPath("$.data.planCode").value("pro"))
                .andExpect(jsonPath("$.data.allowedModels[3]").value("max"))
                .andExpect(jsonPath("$.data.expiresAt").value(today.plusDays(50).toInstant(ZoneOffset.UTC).toString()));
    }

    @Test
    void switchesToLowerTierWhenNewPeriodHasActivated() throws Exception {
        period(1, "pro", -30, 0, today.minusDays(30));
        period(2, "light", 0, 30, today);
        me().andExpect(jsonPath("$.data.orderId").value("2"))
                .andExpect(jsonPath("$.data.allowedModels", contains("mini", "normal", "high")));
    }

    @Test
    void reflectsUpgradedCurrentPlanWithoutExtendingPeriod() throws Exception {
        period(1, "creator", -10, 20, today.minusDays(10));
        db.update("UPDATE tb_membership_period SET plan_code='pro' WHERE order_id=1");
        me().andExpect(jsonPath("$.data.planCode").value("pro"))
                .andExpect(jsonPath("$.data.allowedModels[3]").value("max"))
                .andExpect(jsonPath("$.data.expiresAt").value(today.plusDays(20).toInstant(ZoneOffset.UTC).toString()));
    }

    @Test
    void rejectsUnknownPlan() throws Exception {
        period(1, "unknown", -1, 29, today.minusDays(1));
        me().andExpect(content().json("{\"success\":false,\"errorMsg\":\"会员套餐不存在\"}", true));
    }
}
