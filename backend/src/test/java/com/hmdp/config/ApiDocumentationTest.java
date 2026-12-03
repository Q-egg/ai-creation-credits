package com.hmdp.config;

import com.hmdp.controller.ShopController;
import com.hmdp.controller.ShopReviewController;
import com.hmdp.controller.VoucherOrderController;
import com.hmdp.service.IVoucherOrderService;
import com.hmdp.service.IShopReviewService;
import com.hmdp.controller.UserController;
import com.hmdp.service.IShopService;
import com.hmdp.service.IUserInfoService;
import com.hmdp.service.IUserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(classes = ApiDocumentationTest.TestApplication.class,
        properties = "spring.config.name=api-docs-test")
@AutoConfigureMockMvc
class ApiDocumentationTest {

    @TestComponent
    @Configuration
    @EnableAutoConfiguration(exclude = DataSourceAutoConfiguration.class)
    @Import({MvcConfig.class, OpenApiConfig.class, UserController.class, ShopController.class,
            ShopReviewController.class, VoucherOrderController.class})
    static class TestApplication {
    }

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private StringRedisTemplate stringRedisTemplate;

    @MockBean
    private IUserService userService;

    @MockBean
    private IUserInfoService userInfoService;

    @MockBean
    private IShopService shopService;

    @MockBean
    private IShopReviewService reviewService;

    @MockBean
    private IVoucherOrderService voucherOrderService;

    @Test
    void servesDocumentationPageWithoutLogin() throws Exception {
        String html = mockMvc.perform(get("/doc.html"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andExpect(content().string(containsString("webjars/")))
                .andReturn().getResponse().getContentAsString();

        Matcher scripts = Pattern.compile("<script src=(webjars/[^ >]+)").matcher(html);
        assertTrue(scripts.find(), "文档页面应引用调试 UI 的脚本");
        do {
            mockMvc.perform(get("/" + scripts.group(1)))
                    .andExpect(status().isOk());
        } while (scripts.find());
    }

    @Test
    void exposesGroupConfigurationAndGeneratedControllerSchemas() throws Exception {
        mockMvc.perform(get("/v3/api-docs/swagger-config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.urls[0].url").value("/v3/api-docs/hmdp"));

        mockMvc.perform(get("/v3/api-docs/hmdp"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("黑马点评接口文档"))
                .andExpect(jsonPath("$.paths['/user/login'].post").exists())
                .andExpect(jsonPath("$.paths['/shop/{id}'].get").exists())
                .andExpect(jsonPath("$.paths['/shop/{shopId}/reviews'].get.security").isEmpty())
                .andExpect(jsonPath("$.paths['/shop/{shopId}/reviews'].post").exists())
                .andExpect(jsonPath("$.components.schemas.ShopReviewDTO.properties.score.type").value("integer"))
                .andExpect(jsonPath("$.components.schemas.LoginFormDTO").exists())
                .andExpect(jsonPath("$.components.securitySchemes.authorization.type").value("apiKey"))
                .andExpect(jsonPath("$.components.securitySchemes.authorization.in").value("header"))
                .andExpect(jsonPath("$.components.securitySchemes.authorization.name").value("authorization"))
                .andExpect(jsonPath("$.security[0].authorization").isArray());
    }

    @Test
    void stillRequiresLoginForProtectedBusinessEndpoints() throws Exception {
        mockMvc.perform(post("/shop/1/reviews").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"score\":4,\"content\":\"好\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/voucher-order"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/user/me"))
                .andExpect(status().isUnauthorized());
    }
}
