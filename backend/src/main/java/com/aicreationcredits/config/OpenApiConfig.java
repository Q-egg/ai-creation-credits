package com.aicreationcredits.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.GroupedOpenApi;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    private static final String TOKEN_HEADER = "authorization";

    @Bean
    public OpenAPI aiCreationCreditsOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("AI 创作平台接口文档")
                        .version("1.0")
                        .description("先调用登录接口获取 token，再在文档的授权设置中填写原始 token，无需添加 Bearer 前缀。"))
                .components(new Components().addSecuritySchemes(TOKEN_HEADER,
                        new SecurityScheme()
                                .type(SecurityScheme.Type.APIKEY)
                                .in(SecurityScheme.In.HEADER)
                                .name(TOKEN_HEADER)
                                .description("登录接口返回的原始 token；公开接口无需填写。")))
                .addSecurityItem(new SecurityRequirement().addList(TOKEN_HEADER));
    }

    @Bean
    public GroupedOpenApi aiCreationCreditsApi() {
        return GroupedOpenApi.builder()
                .group("ai-creation-credits")
                .packagesToScan("com.aicreationcredits.controller")
                .pathsToMatch("/**")
                .build();
    }
}
