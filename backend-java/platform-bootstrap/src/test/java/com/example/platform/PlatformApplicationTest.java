package com.example.platform;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 启动上下文测试：验证 Spring Boot 组合根可装配（含 MyBatis Mapper / 应用服务 / 控制器）。
 *
 * <p>使用 H2 内存库（MODE=PostgreSQL）避免触碰真实 platform_db；真实 PostgreSQL 迁移/IT
 * 属 M1.1 任务卡（见 开发任务清单.md 与 AuthTenantIT）。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:platform_ctx;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false",
        "platform.scheduling.enabled=false"
})
class PlatformApplicationTest {

    @Test
    void contextLoads() {
    }
}