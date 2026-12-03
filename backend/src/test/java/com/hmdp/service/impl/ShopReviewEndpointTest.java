package com.hmdp.service.impl;

import com.hmdp.config.MvcConfig;
import com.hmdp.config.MybatisConfig;
import com.hmdp.config.WebExceptionAdvice;
import com.hmdp.controller.ShopReviewController;
import com.hmdp.service.IUserInfoService;
import com.hmdp.utils.CacheClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.context.annotation.Configuration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.Collections;

import static com.hmdp.utils.RedisConstants.LOGIN_USER_KEY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(classes = ShopReviewEndpointTest.Config.class, properties = {
        "spring.config.name=shop-review-test",
        "spring.datasource.url=jdbc:h2:mem:reviews;MODE=MySQL",
        "spring.sql.init.mode=never"
})
@AutoConfigureMockMvc
@Sql("/shop-review-test.sql")
class ShopReviewEndpointTest {
    @TestComponent
    @Configuration
    @EnableAutoConfiguration
    @MapperScan("com.hmdp.mapper")
    @Import({MvcConfig.class, MybatisConfig.class, WebExceptionAdvice.class, ShopReviewController.class,
            ShopReviewServiceImpl.class, ShopServiceImpl.class, UserServiceImpl.class})
    static class Config {
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @MockBean StringRedisTemplate redis;
    @MockBean IUserInfoService userInfo;
    @MockBean CacheClient cache;

    @BeforeEach
    void loginToken() {
        HashOperations<String, Object, Object> sessions = mock(HashOperations.class);
        when(redis.opsForHash()).thenReturn(sessions);
        when(sessions.entries(LOGIN_USER_KEY + "test")).thenReturn(Collections.singletonMap("id", "17"));
    }

    private ResultActions publish(long shopId, String json) throws Exception {
        return mvc.perform(post("/shop/{id}/reviews", shopId).header("authorization", "test")
                .contentType(APPLICATION_JSON).content(json));
    }

    @Test
    void publishesAsCurrentUserAndReadsBackThroughPublicList() throws Exception {
        String content = String.join("", Collections.nCopies(255, "🍜"));
        publish(1, "{\"score\":3,\"userId\":999,\"content\":\"  " + content + "  \"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").value(1));
        assertEquals(38, db.queryForObject("SELECT score FROM tb_shop WHERE id=1", Integer.class));
        assertEquals(8, db.queryForObject("SELECT comments FROM tb_shop WHERE id=1", Integer.class));
        verify(cache).invalidateShop(1L);
        mvc.perform(get("/shop/1/reviews")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.data[0].userId").value(17))
                .andExpect(jsonPath("$.data[0].nickName").value("小林"))
                .andExpect(jsonPath("$.data[0].score").value(3))
                .andExpect(jsonPath("$.data[0].content").value(content));
    }

    @Test
    void paginatesOnlyThisShopAndBreaksTimestampTiesById() throws Exception {
        for (int i = 1; i <= 7; i++) {
            db.update("INSERT INTO tb_shop_review(shop_id,user_id,score,content,create_time) "
                    + "VALUES (?,99,4,'好','2020-01-01 00:00:00')", i == 7 ? 2 : 1);
        }
        mvc.perform(get("/shop/1/reviews")).andExpect(jsonPath("$.total").value(6))
                .andExpect(jsonPath("$.data.length()").value(5))
                .andExpect(jsonPath("$.data[0].id").value(6))
                .andExpect(jsonPath("$.data[0].nickName").value("已注销用户"));
        mvc.perform(get("/shop/1/reviews?current=2")).andExpect(jsonPath("$.total").value(6))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(1));
    }

    @Test
    void rejectsInvalidInputsBeforeWriting() throws Exception {
        for (String score : new String[]{"null", "0", "5.1", "3.5"}) {
            publish(1, "{\"score\":" + score + ",\"content\":\"好\"}").andExpect(jsonPath("$.success").value(false));
        }
        for (String body : new String[]{"", "null", "{", "{\"score\":5}", "{\"score\":1,\"content\":\"  \"}",
                "{\"score\":1,\"content\":\"" + String.join("", Collections.nCopies(256, "🍜")) + "\"}"}) {
            publish(1, body).andExpect(jsonPath("$.success").value(false));
        }
        for (long shopId : new long[]{0, 999}) {
            publish(shopId, "{\"score\":5,\"content\":\"好\"}").andExpect(jsonPath("$.success").value(false));
        }
        mvc.perform(get("/shop/1/reviews?current=0")).andExpect(jsonPath("$.success").value(false));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM tb_shop_review", Integer.class));
        verifyNoInteractions(cache);
    }

    @Test
    void rollsBackReviewWhenShopUpdateFails() throws Exception {
        db.execute("ALTER TABLE tb_shop ADD CHECK (comments <= 7)");
        publish(1, "{\"score\":4,\"content\":\"好\"}").andExpect(jsonPath("$.success").value(false));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM tb_shop_review", Integer.class));
        assertEquals(45, db.queryForObject("SELECT score FROM tb_shop WHERE id=1", Integer.class));
        verifyNoInteractions(cache);
    }
}
