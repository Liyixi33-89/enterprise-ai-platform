package com.example.platform.bootstrap.migration;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M1.1 卡级验收「空库迁移」：Java 用 Flyway 在空库执行 platform_db 全部迁移。
 *
 * <p>⚠️ 本类名以 {@code IT} 结尾，默认 surefire 不拾取（CI 安全）；需显式运行：
 * <pre>
 *   cd backend-java
 *   mvn -o test -Dtest=FlywayMigrationIT -DfailIfNoSpecifiedTests=false -pl platform-bootstrap -am
 * </pre>
 *
 * <p>环境：本机 / WSL PostgreSQL（默认 127.0.0.1:15437，trust 认证）。
 * 连接串可用 {@code PLATFORM_IT_DB_URL} 覆盖；本类会先 DROP/CREATE 目标库，
 * 保证「空库」前提可重复执行（不可指向生产库）。
 *
 * <p>断言：
 * <ul>
 *   <li>Flyway 迁移成功（V001～V016 + R__ 可重复迁移）；</li>
 *   <li>迁移后业务表数量 = 82（与 database/platform_db/ddl 权威源一致）；</li>
 *   <li>关键表存在（sys_tenant / sys_user / sys_tenant_member / sys_member_invitation / platform_outbox / platform_inbox）；</li>
 *   <li>种子数据：sys_role = 7 个内置角色；sys_permission(tenant_id=0) = 101 条。</li>
 * </ul>
 */
class FlywayMigrationIT {

    private static final String DEFAULT_URL =
            "jdbc:postgresql://127.0.0.1:15437/platform_it_db?user=postgres";
    private static final String ADMIN_URL =
            "jdbc:postgresql://127.0.0.1:15437/postgres?user=postgres";

    @Test
    void 空库执行Flyway迁移且表与种子符合预期() throws Exception {
        String url = System.getenv("PLATFORM_IT_DB_URL");
        if (url == null || url.isBlank()) {
            url = DEFAULT_URL;
        }
        String locations = System.getenv("PLATFORM_FLYWAY_LOCATIONS");
        if (locations == null || locations.isBlank()) {
            // surefire 的工作目录是 platform-bootstrap/ → 仓库根的 database/ 需上两级
            locations = "filesystem:../../database/platform_db/migrations";
        }

        resetEmptyDatabase();

        Flyway flyway = Flyway.configure()
                .dataSource(url, "", "")
                .locations(locations)
                .baselineOnMigrate(false)
                .load();

        var result = flyway.migrate();
        assertTrue(result.migrationsExecuted > 0, "空库应至少执行一次迁移");

        var info = flyway.info();
        MigrationInfo[] applied = info.applied();
        assertTrue(applied.length >= 18,
                "应至少应用 18 个迁移（V001~V016 + 2 个 R__ 种子）");

        try (Connection conn = DriverManager.getConnection(url);
             Statement st = conn.createStatement()) {

            assertEquals(82, queryInt(st,
                    "select count(*) from information_schema.tables "
                            + "where table_schema='public' and table_name <> 'flyway_schema_history'"),
                    "platform_db 迁移后业务表应为 82 张（与 ddl 权威源一致；flyway_schema_history 不计）");

            for (String table : new String[]{
                    "sys_tenant", "sys_user", "sys_tenant_member", "sys_member_invitation",
                    "platform_outbox", "platform_inbox", "sys_permission", "sys_role"}) {
                assertEquals(1, queryInt(st,
                        "select count(*) from information_schema.tables where table_schema='public' and table_name='"
                                + table + "'"),
                        "表应存在: " + table);
            }

            assertEquals(7, queryInt(st, "select count(*) from sys_role"), "内置角色应为 7 个");
            assertEquals(101, queryInt(st, "select count(*) from sys_permission where tenant_id = 0"),
                    "种子权限应为 101 条");
        }
    }

    private static int queryInt(Statement st, String sql) throws Exception {
        try (ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getInt(1);
        }
    }

    /**
     * 重置为「空库」：DROP DATABASE + CREATE DATABASE（保证测试可重复执行）。
     *
     * <p>⚠️ 不可指向生产库；测试库名固定在 {@code platform_it_db}。
     */
    static void resetEmptyDatabase() throws Exception {
        String adminUrl = System.getenv("PLATFORM_IT_ADMIN_URL");
        if (adminUrl == null || adminUrl.isBlank()) {
            adminUrl = ADMIN_URL;
        }
        try (Connection admin = DriverManager.getConnection(adminUrl);
             Statement st = admin.createStatement()) {
            st.execute("DROP DATABASE IF EXISTS platform_it_db WITH (FORCE)");
            st.execute("CREATE DATABASE platform_it_db");
        }
    }
}