package com.aicreationcredits.config;

import com.aicreationcredits.interceptor.LoginInterceptor;
import com.aicreationcredits.interceptor.RefreshTokenInterceptor;
import com.aicreationcredits.mapper.UserMapper;
import com.aicreationcredits.mapper.ConsoleAccountMapper;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import javax.annotation.Resource;


@Configuration
public class MvcConfig implements WebMvcConfigurer {

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Resource
    private UserMapper userMapper;

    @Resource
    private ConsoleAccountMapper consoleAccounts;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        //1.登录拦截器
        registry.addInterceptor(new LoginInterceptor()).excludePathPatterns(
                "/user/login",
                "/user/experience",
                "/auth/console/tickets",
                "/auth/console/session",
                "/user/code",
                "/credits/public/activities",
                "/community/public/**",
                "/content/public",
                "/content/public/reactions",
                "/content/public/inspirations",
                "/content/public/images/*/*",
                // 接口文档页面、静态资源和 OpenAPI 数据
                "/doc.html",
                "/webjars/**",
                "/swagger-ui.html",
                "/swagger-ui/**",
                "/v3/api-docs",
                "/v3/api-docs/**",
                "/user/logout",
                "/user/password/reset"
        ).order(1);

        //2.token刷新拦截器
        registry.addInterceptor(new RefreshTokenInterceptor(stringRedisTemplate, userMapper, consoleAccounts)).order(0);
    }
}
