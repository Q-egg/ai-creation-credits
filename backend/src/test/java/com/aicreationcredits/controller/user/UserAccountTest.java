package com.aicreationcredits.controller.user;

import com.aicreationcredits.client.SmsCodeClient;
import com.aicreationcredits.config.MvcConfig;
import com.aicreationcredits.infra.PasswordEncoder;
import com.aicreationcredits.mapper.UserMapper;
import com.aicreationcredits.service.ICreditsClaimService;
import com.aicreationcredits.service.impl.UserInfoServiceImpl;
import com.aicreationcredits.service.impl.UserServiceImpl;
import com.aicreationcredits.utils.RegexUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static com.aicreationcredits.constants.RedisConstants.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(classes = UserAccountTest.Config.class, properties = {
        "spring.config.name=user-account-test",
        "spring.datasource.url=jdbc:h2:mem:user_account_test;MODE=MySQL",
        "spring.data.redis.repositories.enabled=false", "spring.sql.init.mode=never"
})
@AutoConfigureMockMvc
@Transactional
class UserAccountTest {

    @TestComponent
    @Configuration
    @EnableAutoConfiguration
    @MapperScan(basePackageClasses = UserMapper.class)
    @Import({MvcConfig.class, UserController.class, UserServiceImpl.class, UserInfoServiceImpl.class})
    static class Config {}

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @MockBean StringRedisTemplate redis;
    @MockBean SmsCodeClient sms;
    @MockBean com.aicreationcredits.service.AdminLog adminLog;
    @MockBean ICreditsClaimService credits;
    @Mock HashOperations<String, Object, Object> sessions;
    @Mock ValueOperations<String, String> codes;

    private static final String PHONE = "13800000001";
    private static final String OLD = "old-device";
    private static final String LEGACY = "legacy-device";

    @BeforeEach
    void setup() {
        db.execute("CREATE TABLE IF NOT EXISTS tb_user (id BIGINT PRIMARY KEY, public_no INT UNIQUE, phone VARCHAR(11), "
                + "password VARCHAR(128), nick_name VARCHAR(32), icon VARCHAR(255), "
                + "create_time TIMESTAMP, update_time TIMESTAMP, session_version BIGINT DEFAULT 0, banned TINYINT DEFAULT 0)");
        db.execute("CREATE TABLE IF NOT EXISTS tb_post (author_id BIGINT, search_version BIGINT, deleted INT)");
        db.execute("CREATE TABLE IF NOT EXISTS tb_follow (user_id BIGINT, author_id BIGINT, PRIMARY KEY (user_id, author_id))");
        db.execute("CREATE TABLE IF NOT EXISTS tb_user_info (user_id BIGINT PRIMARY KEY, city VARCHAR(64), "
                + "introduce VARCHAR(128), cover VARCHAR(128), gender BOOLEAN DEFAULT FALSE, birthday DATE, fans INT, followee INT, "
                + "credits INT, level BOOLEAN, create_time TIMESTAMP, update_time TIMESTAMP)");
        db.update("INSERT INTO tb_user(id, phone, password, nick_name) VALUES (1, ?, ?, '匿名'), (2, '13800000002', '', '另一个账号')",
                PHONE, PasswordEncoder.encode("before1"));
        when(redis.opsForHash()).thenReturn(sessions);
        when(redis.opsForValue()).thenReturn(codes);
        when(sessions.entries(LOGIN_USER_KEY + LEGACY)).thenReturn(Map.of("id", "1", "nickName", "旧昵称"));
        when(sessions.entries(LOGIN_USER_KEY + OLD)).thenReturn(Map.of("id", "1", "version", "0"));
        when(sessions.entries(LOGIN_USER_KEY + "other")).thenReturn(Map.of("id", "2"));
    }

    @Test
    void bannedAccountCannotLoginOrReuseSessionsAfterBeingUnbanned() throws Exception {
        db.update("UPDATE tb_user SET banned=1,session_version=1 WHERE id=1");
        mvc.perform(post("/user/login").contentType(APPLICATION_JSON)
                .content("{\"phone\":\"" + PHONE + "\",\"password\":\"before1\"}"))
                .andExpect(jsonPath("$.success").value(false));
        mvc.perform(get("/user/me").header("authorization", OLD)).andExpect(status().isUnauthorized());
        db.update("UPDATE tb_user SET banned=0 WHERE id=1");
        mvc.perform(get("/user/me").header("authorization", OLD)).andExpect(status().isUnauthorized());
    }

    @Test
    void phoneMatchingUsesMainlandMobileBoundaries() {
        for (String phone : List.of("13000000000", "19100000000", "19999999999")) {
            assertFalse(RegexUtils.isPhoneInvalid(phone), phone);
        }
        for (String phone : List.of("10000000000", "11000000000", "12000000000", "23800000000",
                "1380000000", "138000000000", "1380000000a", "13800000000\n", "\n13800000000",
                "13800000000\r", "13800000000\r\n")) {
            assertTrue(RegexUtils.isPhoneInvalid(phone), phone);
        }
    }

    private ResultActions reset() throws Exception {
        return mvc.perform(post("/user/password/reset").contentType(APPLICATION_JSON)
                .content("{\"phone\":\"" + PHONE + "\",\"code\":\"123456\",\"password\":\"after22\"}"));
    }

    @Test
    void resetRevokesBothDevicesBeforeRenewalAndPreservesOtherAccounts() throws Exception {
        when(redis.execute(any(RedisScript.class), eq(List.of(LOGIN_CODE_KEY + PHONE)), eq("123456")))
                .thenReturn(1L, 0L);
        reset().andExpect(jsonPath("$.success").value(true));
        reset().andExpect(jsonPath("$.success").value(false));
        assertEquals(1L, db.queryForObject("SELECT session_version FROM tb_user WHERE id=1", Long.class));
        for (String token : List.of(OLD, LEGACY)) {
            mvc.perform(get("/user/me").header("authorization", token)).andExpect(status().isUnauthorized());
            verify(redis).delete(LOGIN_USER_KEY + token);
            verify(redis, never()).expire(eq(LOGIN_USER_KEY + token), anyLong(), any());
        }
        mvc.perform(get("/user/me").header("authorization", "other")).andExpect(jsonPath("$.data.id").value(2));
        mvc.perform(post("/user/login").contentType(APPLICATION_JSON)
                .content("{\"phone\":\"" + PHONE + "\",\"password\":\"before1\"}")).andExpect(jsonPath("$.success").value(false));
        mvc.perform(post("/user/login").contentType(APPLICATION_JSON)
                .content("{\"phone\":\"" + PHONE + "\",\"password\":\"after22\"}")).andExpect(jsonPath("$.success").value(true));
        verify(redis).execute(any(RedisScript.class), anyList(), eq("1"), eq("1"), anyString());
        when(sessions.entries(LOGIN_USER_KEY + "new")).thenReturn(Map.of("id", "1", "version", "1"));
        mvc.perform(get("/user/me").header("authorization", "new")).andExpect(jsonPath("$.data.id").value(1));
    }

    @Test
    void expiredCodeAndMissingInitialPasswordDoNotChangeSessions() throws Exception {
        when(redis.execute(any(RedisScript.class), eq(List.of(LOGIN_CODE_KEY + PHONE)), eq("123456")))
                .thenReturn(0L, 1L);
        reset().andExpect(jsonPath("$.success").value(false));
        db.update("UPDATE tb_user SET password='' WHERE id=1");
        reset().andExpect(jsonPath("$.success").value(false));
        mvc.perform(get("/user/me").header("authorization", LEGACY)).andExpect(status().isOk());
        mvc.perform(post("/user/password").header("authorization", OLD).contentType(APPLICATION_JSON)
                .content("{\"password\":\"before1\"}")).andExpect(jsonPath("$.success").value(true));
        mvc.perform(get("/user/me").header("authorization", OLD)).andExpect(status().isOk());
    }

    @Test
    void onlySuccessfulSmsWritesAValidCodeAndConcurrentSendsAreLimited() throws Exception {
        when(sms.isConfigured()).thenReturn(false, true);
        when(codes.setIfAbsent(LOGIN_CODE_LIMIT_KEY + PHONE, "1", 60, TimeUnit.SECONDS)).thenReturn(true, false, true);
        when(sms.send(eq(PHONE), matches("[0-9]{6}"))).thenReturn(false, true);
        for (int i = 0; i < 3; i++) {
            mvc.perform(post("/user/code").param("phone", PHONE)).andExpect(jsonPath("$.success").value(false));
        }
        verify(codes, never()).set(anyString(), anyString(), anyLong(), any());
        mvc.perform(post("/user/code").param("phone", PHONE)).andExpect(jsonPath("$.success").value(true));
        verify(codes).set(eq(LOGIN_CODE_KEY + PHONE), matches("[0-9]{6}"), eq(2L), eq(TimeUnit.MINUTES));
        verify(sms, times(2)).send(eq(PHONE), anyString());
    }

    private ResultActions edit(String body) throws Exception {
        return mvc.perform(patch("/user/me").header("authorization", OLD).contentType(APPLICATION_JSON).content(body));
    }

    @Test
    void localExperienceAccessIsOptInAndProfileCoversAreAllowlisted() throws Exception {
        mvc.perform(post("/user/experience")).andExpect(jsonPath("$.success").value(false));
        edit("{\"cover\":\"https://example.org/tracker.png\"}").andExpect(jsonPath("$.success").value(false));
        edit("{\"cover\":\"/imgs/v2/alpine-lake.png\"}").andExpect(jsonPath("$.success").value(true));
        db.update("INSERT INTO tb_follow(user_id,author_id) VALUES(2,1)");
        mvc.perform(get("/user/info/1").header("authorization", OLD))
                .andExpect(jsonPath("$.data.fans").value(1))
                .andExpect(jsonPath("$.data.followee").value(0))
                .andExpect(jsonPath("$.data.cover").value("/imgs/v2/alpine-lake.png"));
    }

    @Test
    void profileUpdatesArePrivatePartialAndClearable() throws Exception {
        edit("{\"introduce\":\"测试\"}").andExpect(jsonPath("$.success").value(true));
        assertNull(db.queryForObject("SELECT gender FROM tb_user_info WHERE user_id=1", Boolean.class));
        edit("{\"city\":\"金陵\",\"gender\":false,\"birthday\":\"2000-02-29\",\"icon\":\"/imgs/spring/alpine-dawn.webp\"}")
                .andExpect(jsonPath("$.success").value(true));
        db.update("INSERT INTO tb_post VALUES (1, 1, 0), (2, 1, 0)");
        edit("{\"nickName\":\"新昵称\"}").andExpect(jsonPath("$.success").value(true));
        assertEquals(2L, db.queryForObject("SELECT search_version FROM tb_post WHERE author_id=1", Long.class));
        assertEquals(1L, db.queryForObject("SELECT search_version FROM tb_post WHERE author_id=2", Long.class));
        mvc.perform(get("/user/me").header("authorization", LEGACY))
                .andExpect(jsonPath("$.data.nickName").value("新昵称"))
                .andExpect(jsonPath("$.data.icon").value("/imgs/spring/alpine-dawn.webp"));
        mvc.perform(get("/user/info/1").header("authorization", "other"))
                .andExpect(jsonPath("$.success").value(false)).andExpect(jsonPath("$.data").doesNotExist());
        mvc.perform(get("/user/info/1").header("authorization", OLD))
                .andExpect(jsonPath("$.data.gender").value(false)).andExpect(jsonPath("$.data.city").value("金陵"))
                .andExpect(jsonPath("$.data.birthday").value("2000-02-29")).andExpect(jsonPath("$.data.introduce").value("测试"));
        edit("{\"gender\":null,\"birthday\":null,\"city\":\"\",\"icon\":\"\"}").andExpect(jsonPath("$.success").value(true));
        mvc.perform(get("/user/info/1").header("authorization", OLD))
                .andExpect(jsonPath("$.data.gender").doesNotExist()).andExpect(jsonPath("$.data.birthday").doesNotExist())
                .andExpect(jsonPath("$.data.city").value("")).andExpect(jsonPath("$.data.introduce").value("测试"));
    }

    @Test
    void rejectsExternalAvatarAndMalformedDateBeforeWriting() throws Exception {
        edit("{\"icon\":\"https://example.org/remote.png\",\"nickName\":\"越界\"}").andExpect(jsonPath("$.success").value(false));
        edit("{\"birthday\":\"2001-02-29\",\"nickName\":\"越界\"}").andExpect(jsonPath("$.success").value(false));
        assertEquals("匿名", db.queryForObject("SELECT nick_name FROM tb_user WHERE id=1", String.class));
    }
}
