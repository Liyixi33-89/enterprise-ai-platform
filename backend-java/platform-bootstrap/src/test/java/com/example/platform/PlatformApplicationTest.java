package com.example.platform;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 启动上下文测试：验证 Spring Boot 组合根可装配。
 *
 * <p>数据源为占位配置（无 Flyway、无数据库连接），不触碰真实 platform_db；
 * 真实 PostgreSQL 迁移/IT 属 M1.1 任务卡（见 开发任务清单.md）。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:postgresql://localhost:5432/platform_db",
        "spring.flyway.enabled=false",
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration,"
                + "org.springframework.boot.autoconfigure.jdbc.DataSourceTransactionManagerAutoConfiguration"
})
class PlatformApplicationTest {

    @Test
    void contextLoads() {
    }
}