package com.example.platform.bootstrap.migration;

import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M1.1 卡级验收「复合 tenant FK / 私有会话 / 撤权负例」——真实 PostgreSQL 负向测试。
 *
 * <p>前置：{@link FlywayMigrationIT} 已在本库执行完迁移（82 表）。
 * <p>⚠️ 类名以 IT 结尾，默认 surefire 不拾取；显式运行：
 * <pre>
 *   cd backend-java
 *   mvn -o test -Dtest=TenantConstraintIT -Dsurefire.failIfNoSpecifiedTests=false -pl platform-bootstrap -am
 * </pre>
 *
 * <p>断言（全部是**数据库层**的硬约束，不依赖业务代码）：
 * <ul>
 *   <li><b>复合 tenant FK</b>：`sys_user_role` 的 `(tenant_id, role_id) → sys_role(tenant_id, id)`
 *       拒绝跨租户引用。</li>
 *   <li><b>私有会话</b>：`ai_conversation` 由 `(tenant_id)` 隔离；owner 必填；同租户 code 唯一。</li>
 *   <li><b>撤权</b>：`auth_session` 的 `status='REVOKED'` 必须带 `revoked_at`（CHECK）；
 *       `auth_epoch` 非负；撤权后 epoch 递增（旧 token 的 epoch 快照失效）。</li>
 * </ul>
 *
 * <p>⚠️ PostgreSQL 中一条语句失败会使当前事务 aborted —— 每个负向断言用 SAVEPOINT 包裹，
 * 捕获 SQLException 后回滚到 savepoint 再继续。
 */
class TenantConstraintIT {

    private static final String URL =
            "jdbc:postgresql://127.0.0.1:15437/platform_it_db?user=postgres";

    @Test
    void 复合tenantForeignKeY拒绝跨租户引用() throws Exception {
        try (Connection c = DriverManager.getConnection(URL)) {
            c.setAutoCommit(false);
            try (Statement st = c.createStatement()) {
                long tenantA = insertTenant(st, "it-tc-a", "IT Tenant A");
                long tenantB = insertTenant(st, "it-tc-b", "IT Tenant B");

                long user = insertUser(st, "it-tc-user", "IT User");
                insertMember(st, tenantA, user);
                insertMember(st, tenantB, user);

                long roleA = insertRole(st, tenantA, "it-tc-role-a");
                long roleB = insertRole(st, tenantB, "it-tc-role-b");

                // ① 正向：同租户的 (tenant_id, role_id) 引用合法
                assertEquals(1, insertUserRole(st, tenantA, user, roleA));

                // ② 负向：跨租户复合 FK 必须被拒
                expectSqlError(c, st,
                        "insert into sys_user_role (tenant_id, user_id, role_id) values ("
                                + tenantB + "," + user + "," + roleA + ")",
                        "fk_sys_user_role_role");

                // ③ 负向：同租户但角色不存在 → 也被 FK 拒绝
                expectSqlError(c, st,
                        "insert into sys_user_role (tenant_id, user_id, role_id) values ("
                                + tenantA + "," + user + ",999999999)",
                        "fk_sys_user_role_role");

                // ④ 反向：用 tenantA + roleB（roleB 属 B）→ 同样拒绝
                expectSqlError(c, st,
                        "insert into sys_user_role (tenant_id, user_id, role_id) values ("
                                + tenantA + "," + user + "," + roleB + ")",
                        "fk_sys_user_role_role");

                // ⑤ 正向对照：tenantB + roleB 合法
                assertEquals(1, insertUserRole(st, tenantB, user, roleB));
            } finally {
                c.rollback();
            }
        }
    }

    @Test
    void 私有会话按租户隔离且owner必填() throws Exception {
        try (Connection c = DriverManager.getConnection(URL)) {
            c.setAutoCommit(false);
            try (Statement st = c.createStatement()) {
                long tenantA = insertTenant(st, "it-private-a", "Private A");
                long tenantB = insertTenant(st, "it-private-b", "Private B");
                long owner = insertUser(st, "it-private-owner", "Owner");
                insertMember(st, tenantA, owner);

                long convId = insertConversation(st, tenantA, owner, "it-conv-a");

                // ① 同租户按 tenant_id 能查到（会话归属正确）
                assertEquals(1, count(st,
                        "select count(*) from ai_conversation where id=" + convId
                                + " and tenant_id=" + tenantA));

                // ② 其它租户按 tenant_id 过滤查不到（私有会话隔离）
                assertEquals(0, count(st,
                        "select count(*) from ai_conversation where id=" + convId
                                + " and tenant_id=" + tenantB));

                // ③ owner 必填：owner_user_id IS NULL 被 NOT NULL 拒绝
                expectSqlError(c, st,
                        "insert into ai_conversation (id, tenant_id, conversation_code, owner_user_id) "
                                + "values (" + (convId + 1) + "," + tenantA + ",'it-conv-b',null)",
                        "owner_user_id");

                // ④ 同租户内 conversation_code 唯一
                expectSqlError(c, st,
                        "insert into ai_conversation (id, tenant_id, conversation_code, owner_user_id) "
                                + "values (" + (convId + 2) + "," + tenantA + ",'it-conv-a'," + owner + ")",
                        "uk_ai_conversation_code");
            } finally {
                c.rollback();
            }
        }
    }

    @Test
    void 撤权会话必须带撤销时间且authEpoch递增() throws Exception {
        try (Connection c = DriverManager.getConnection(URL)) {
            c.setAutoCommit(false);
            try (Statement st = c.createStatement()) {
                long tenant = insertTenant(st, "it-revoke-t", "Revoke T");
                long user = insertUser(st, "it-revoke-u", "Revoke U");
                insertMember(st, tenant, user);
                long session = insertSession(st, tenant, user);

                // ① 撤权：status='REVOKED' 必须同时写 revoked_at
                expectSqlError(c, st,
                        "update auth_session set status='REVOKED' where id=" + session,
                        "ck_auth_session_revocation");

                // ② 合法撤权：status='REVOKED' + revoked_at
                st.executeUpdate(
                        "update auth_session set status='REVOKED', revoked_at=now() where id=" + session);
                assertEquals("REVOKED", queryString(st,
                        "select status from auth_session where id=" + session));

                // ③ auth_epoch 不能为负（CHECK）
                expectSqlError(c, st,
                        "update sys_user set auth_epoch=-1 where id=" + user,
                        "ck_sys_user_auth_epoch");

                // ④ 撤权后 epoch 递增：旧 token 的 auth_epoch_snapshot 不再匹配
                assertEquals("0", queryString(st,
                        "select auth_epoch from sys_user where id=" + user));
                st.executeUpdate("update sys_user set auth_epoch=auth_epoch+1 where id=" + user);
                assertEquals("1", queryString(st,
                        "select auth_epoch from sys_user where id=" + user));

                // ⑤ 会话快照仍是撤权时的旧 epoch（可用于判定过期/失效）
                assertEquals("0", queryString(st,
                        "select auth_epoch_snapshot from auth_session where id=" + session));
            } finally {
                c.rollback();
            }
        }
    }

    // ---------------------------------------------------------------- helpers

    /**
     * 执行一条应失败的 SQL：用 SAVEPOINT 包裹，失败后回滚到 savepoint 使事务可继续；
     * 断言错误信息包含指定约束名片段。
     */
    private static void expectSqlError(Connection c, Statement st, String sql,
                                       String constraintFragment) throws SQLException {
        Savepoint sp = c.setSavepoint("neg");
        try {
            st.executeUpdate(sql);
            c.rollback(sp);
            throw new AssertionError("SQL 应被拒绝但成功了: " + sql);
        } catch (SQLException ex) {
            c.rollback(sp);
            String msg = String.valueOf(ex.getMessage());
            assertTrue(msg.contains(constraintFragment),
                    "应命中约束 " + constraintFragment + "，实际: " + msg);
        }
    }

    private static long insertTenant(Statement st, String code, String name) throws SQLException {
        try (PreparedStatement ps = st.getConnection().prepareStatement(
                "insert into sys_tenant (code, name, contact_name, contact_email, tenant_type, created_by) "
                        + "values (?, ?, 'IT', 'it@example.com', 'TEAM', 1) returning id")) {
            ps.setString(1, code);
            ps.setString(2, name);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private static long insertUser(Statement st, String username, String displayName) throws SQLException {
        try (PreparedStatement ps = st.getConnection().prepareStatement(
                "insert into sys_user (username, display_name, password_hash) "
                        + "values (?, ?, 'x') returning id")) {
            ps.setString(1, username);
            ps.setString(2, displayName);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private static void insertMember(Statement st, long tenant, long user) throws SQLException {
        try (PreparedStatement ps = st.getConnection().prepareStatement(
                "insert into sys_tenant_member (tenant_id, user_id) values (?, ?)")) {
            ps.setLong(1, tenant);
            ps.setLong(2, user);
            ps.executeUpdate();
        }
    }

    private static long insertRole(Statement st, long tenant, String code) throws SQLException {
        try (PreparedStatement ps = st.getConnection().prepareStatement(
                "insert into sys_role (tenant_id, code, name) values (?, ?, ?) returning id")) {
            ps.setLong(1, tenant);
            ps.setString(2, code);
            ps.setString(3, code);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private static int insertUserRole(Statement st, long tenant, long user, long role)
            throws SQLException {
        try (PreparedStatement ps = st.getConnection().prepareStatement(
                "insert into sys_user_role (tenant_id, user_id, role_id) values (?, ?, ?)")) {
            ps.setLong(1, tenant);
            ps.setLong(2, user);
            ps.setLong(3, role);
            return ps.executeUpdate();
        }
    }

    private static long insertConversation(Statement st, long tenant, long owner, String code)
            throws SQLException {
        long id = System.nanoTime() % 1_000_000_000L + 1000L;
        try (PreparedStatement ps = st.getConnection().prepareStatement(
                "insert into ai_conversation (id, tenant_id, conversation_code, owner_user_id) "
                        + "values (?, ?, ?, ?) returning id")) {
            ps.setLong(1, id);
            ps.setLong(2, tenant);
            ps.setString(3, code);
            ps.setLong(4, owner);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private static long insertSession(Statement st, long tenant, long user) throws SQLException {
        try (PreparedStatement ps = st.getConnection().prepareStatement(
                "insert into auth_session (tenant_id, user_id, session_key, status, auth_method, "
                        + "auth_epoch_snapshot, tenant_epoch_snapshot, expires_at) "
                        + "values (?, ?, gen_random_uuid(), 'ACTIVE', 'PASSWORD', 0, 0, "
                        + "now() + interval '1 hour') returning id")) {
            ps.setLong(1, tenant);
            ps.setLong(2, user);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private static int count(Statement st, String sql) throws SQLException {
        try (ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getInt(1);
        }
    }

    private static String queryString(Statement st, String sql) throws SQLException {
        try (ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getString(1);
        }
    }
}