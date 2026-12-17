package com.example.platform.bootstrap.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * Springdoc OpenAPI 基线配置。
 *
 * <p>契约真源：contracts/openapi/java-platform/public-v1.yaml；本文档是运行时生成视图，
 * <b>不得</b>替代契约真源（ARCH-011 / CONTRACT-001 §1.1）。
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI platformOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Java Platform Public API")
                        .version("0.1.0-skeleton")
                        .description("运行时生成的接口文档；契约真源为 contracts/openapi/java-platform/public-v1.yaml"))
                .servers(List.of(new Server().url("/api/v1").description("Java 公网 API 根")));
    }
}