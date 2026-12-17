package com.example.platform.bootstrap.migration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M1.1 卡级验收「双账号跨库拒绝」：真实 PostgreSQL 账号权限负向测试（ADR-203 §5.2）。
 *
 * <p>前提：{@link FlywayMigrationIT} 已在该库上执行完 V016（创建 6 个角色 + 授权）。
 *
 * <p>断言：
 * <ul>
 *   <li>{@code platform_app_role} 能连 platform 库（DML 正常）；</li>
 *   <li>{@code platform_app_role} 连模拟 engine 库被拒（CONNECT 权限不足）；</li>
 *   <li>{@code platform_app_role} 不能 CREATE TABLE（无 DDL）；</li>
 *   <li>{@code platform_readonly_role} 只能 SELECT，不能 INSERT。</li>
 * </ul>
 *
 * <p>⚠️ 类名以 {@code IT} 结尾，默认 surefire 不拾取；需显式运行（见 README「IT」）。
 */
class RoleIsolationIT {

    private static final String ADMIN_URL =
            "jdbc:postgresql://127.0.0.1:15437/postgres?user=postgres";
    private static final String PLATFORM_DB = "platform_it_db";
    private static final String ENGINE_PROBE_DB = "engine_probe_db_java";

    private static String url(String db, String user) {
        return "jdbc:postgresql://127.0.0.1:15437/" + db + "?user=" + user;
    }

    @Test
    void 双账号跨库拒绝与权限分离() throws Exception {
        // 独立于测试顺序：先确保 platform 库已迁移到 V016（幂等；已迁移则无操作）
        Flyway.configure()
                .dataSource(url(PLATFORM_DB, "postgres"), "", "")
                .locations("filesystem:../../database/platform_db/migrations")
                .baselineOnMigrate(false)
                .load()
                .migrate();

        try (Connection admin = DriverManager.getConnection(ADMIN_URL);
             Statement st = admin.createStatement()) {
            st.execute("DROP DATABASE IF EXISTS " + ENGINE_PROBE_DB);
            st.execute("CREATE DATABASE " + ENGINE_PROBE_DB);
            // ADR-203 §5.3：engine 库初始化时必须 REVOKE CONNECT FROM PUBLIC
            st.execute("REVOKE CONNECT ON DATABASE " + ENGINE_PROBE_DB + " FROM PUBLIC");
            st.execute("REVOKE CONNECT ON DATABASE " + ENGINE_PROBE_DB + " FROM platform_app_role");
        }

        try {
            // 1) platform_app_role 可连 platform 库
            try (Connection c = DriverManager.getConnection(url(PLATFORM_DB, "platform_app_role"));
                 Statement st = c.createStatement()) {
                assertEquals(1, queryInt(st, "select count(*) from sys_tenant"));
            }

            // 2) platform_app_role 连 engine 库必须被拒（CONNECT 权限不足）
            SQLException denied = assertThrows(SQLException.class, () -> {
                try (Connection c = DriverManager.getConnection(
                        url(ENGINE_PROBE_DB, "platform_app_role"))) {
                    c.createStatement().execute("select 1");
                }
            }, "platform_app_role 不应能连接 engine 库");
            assertTrue(String.valueOf(denied.getMessage()).contains("permission denied"),
                    "应为 permission denied，实际: " + denied.getMessage());

            // 3) platform_app_role 无 DDL 权限
            SQLException ddl = assertThrows(SQLException.class, () -> {
                try (Connection c = DriverManager.getConnection(url(PLATFORM_DB, "platform_app_role"));
                     Statement st = c.createStatement()) {
                    st.execute("create table _ddl_probe_java (id int)");
                }
            }, "platform_app_role 不应能 CREATE TABLE");
            assertTrue(String.valueOf(ddl.getMessage()).contains("permission denied"),
                    "应为 permission denied，实际: " + ddl.getMessage());

            // 4) platform_readonly_role 仅只读
            try (Connection c = DriverManager.getConnection(url(PLATFORM_DB, "platform_readonly_role"));
                 Statement st = c.createStatement()) {
                assertEquals(1, queryInt(st, "select count(*) from sys_tenant"));
            }
            SQLException insert = assertThrows(SQLException.class, () -> {
                try (Connection c = DriverManager.getConnection(url(PLATFORM_DB, "platform_readonly_role"));
                     Statement st = c.createStatement()) {
                    st.execute("insert into sys_tenant (code, name) values ('ro_probe', 'ro_probe')");
                }
            }, "platform_readonly_role 不应能 INSERT");
            assertTrue(String.valueOf(insert.getMessage()).contains("permission denied"),
                    "应为 permission denied，实际: " + insert.getMessage());
        } finally {
            try (Connection admin = DriverManager.getConnection(ADMIN_URL);
                 Statement st = admin.createStatement()) {
                st.execute("DROP DATABASE IF EXISTS " + ENGINE_PROBE_DB);
            }
        }
    }

    private static int queryInt(Statement st, String sql) throws Exception {
        try (ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getInt(1);
        }
    }
}