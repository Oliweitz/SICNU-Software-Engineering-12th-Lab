package com.example.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI 元数据（Swagger UI 仅 dev 开启，访问 {@code /swagger-ui/index.html}）
 *
 * <p>文档 JSON 地址 {@code /v3/api-docs}；已在 SecurityConfig 限制为本机回环访问， 生产环境（prod profile）通过 {@code
 * springdoc.*.enabled=false} 完全关闭。
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI aiTrialOpenApi() {
        return new OpenAPI()
                .info(
                        new Info()
                                .title("师范专业 AI 试讲台系统 API")
                                .version("v1")
                                .description(
                                        "统一前缀 /api/v1，统一响应 Result{code,message,data}。"
                                                + "认证方式为 JWT：先调用登录接口获取 token，再在 Swagger UI 右上角 Authorize 填入 token。"))
                .components(
                        new Components()
                                .addSecuritySchemes(
                                        "bearerAuth",
                                        new SecurityScheme()
                                                .type(SecurityScheme.Type.HTTP)
                                                .scheme("bearer")
                                                .bearerFormat("JWT")));
    }
}
