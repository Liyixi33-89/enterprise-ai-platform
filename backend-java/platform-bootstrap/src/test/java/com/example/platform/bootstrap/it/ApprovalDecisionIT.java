package com.example.platform.bootstrap.it;

import com.example.platform.security.infrastructure.BCryptPasswordHasher;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 审批决策端点端到端集成测试（POST /api/v1/approvals/{approvalId}/decision）。
 *
 * <p>真实 PostgreSQL + 真实 HTTP + 真实 JWT + 真实 MyBatis。
 * 覆盖：APPROVE → APPROVED、REJECT → REJECTED、禁止自审批 403、重复决策 409、
 * 非 PENDING 状态 409、过期 409、未认证 401、无 tool:approve 权限 403。
 *
 * <p>⚠️ 类名以 IT 结尾，默认 surefire 不拾取；显式运行（见 verify.py）。
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=${PLATFORM_IT_DB_URL:jdbc:postgresql://127.0.0.1:15437/platform_it_db}",
                "spring.datasource.username=${PLATFORM_IT_DB_USER:postgres}",
                "spring.datasource.password=${PLATFORM_IT_DB_PASSWORD:}",
                "spring.flyway.enabled=false",
                "platform.persistence.enabled=true",
                "platform.scheduling.enabled=false",
                "platform.security.jwt-secret=it-secret-key-0123456789abcdef0123456789abcdef"
        })
class ApprovalDecisionIT {

    /** 租户 ID 序列（高位基准 + 进程内自增），避免多次运行/多次调用碰撞。 */
    private static final java.util.concurrent.atomic.AtomicLong TENANT_SEQ = new java.util.concurrent.atomic.AtomicLong(
            Math.abs(java.util.concurrent.ThreadLocalRandom.current().nextLong())
                    % 999_000L + 1);


    private static final String URL =
            "jdbc:postgresql://127.0.0.1:15437/platform_it_db?user=postgres";
    private static final String MANIFEST = "a".repeat(64);
    private static final String ARGS_HASH = "b".repeat(64);
    private static final BCryptPasswordHasher HASHER = new BCryptPasswordHasher();
    private static final String PASSWORD = "ApprovalPass!2026";

    @Autowired
    private TestRestTemplate rest;

    @BeforeAll
    static void migrate() {
        Flyway.configure()
                .dataSource(URL, "", "")
                .locations("filesystem:../../database/platform_db/migrations")
                .baselineOnMigrate(false)
                .load()
                .migrate();
    }

    // ------------------------------------------------------------------ 夹具

    private long[] seedTenantAndUsers(long tenant) throws Exception {
        try (Connection c = DriverManager.getConnection(URL)) {
            c.setAutoCommit(true);
            try (Statement st = c.createStatement()) {
                st.execute("INSERT INTO sys_tenant (id, code, name, contact_name, contact_email, "
                        + "tenant_type, default_timezone, created_by, status, policy_json) VALUES ("
                        + tenant + ", 'it-decision-" + tenant + "', 'IT Decision', 'IT', 'it@test.local', "
                        + "'ENTERPRISE', 'UTC', 0, 'ACTIVE', '{}'::jsonb)");
            }
            long requester = tenant + 1;
            long approver = tenant + 2;
            long role = tenant + 3;
            long perm = tenant + 4;
            String hash = HASHER.hash(PASSWORD);
            insertUser(c, requester, "it_req_" + tenant, hash);
            insertUser(c, approver, "it_appr_" + tenant, hash);
            try (Statement st = c.createStatement()) {
                st.execute("INSERT INTO sys_tenant_member (tenant_id, user_id, status) VALUES ("
                        + tenant + ", " + requester + ", 'ACTIVE')");
                st.execute("INSERT INTO sys_tenant_member (tenant_id, user_id, status) VALUES ("
                        + tenant + ", " + approver + ", 'ACTIVE')");
                st.execute("INSERT INTO sys_role (id, tenant_id, code, name, status) VALUES ("
                        + role + ", " + tenant + ", 'IT_APPROVER_" + tenant + "', 'IT Approver', 'ACTIVE')");
                st.execute("INSERT INTO sys_permission (id, tenant_id, code, name, action, resource_type, "
                        + "risk_level, status) VALUES (" + perm + ", " + tenant + ", 'tool:approve', "
                        + "'审批工具操作', 'approve', 'tool', 'HIGH', 'ACTIVE')");
                st.execute("INSERT INTO sys_role_permission (tenant_id, role_id, permission_id) VALUES ("
                        + tenant + ", " + role + ", " + perm + ")");
                st.execute("INSERT INTO sys_user_role (tenant_id, user_id, role_id) VALUES ("
                        + tenant + ", " + approver + ", " + role + ")");
            }
            return new long[]{requester, approver};
        }
    }

    private static void insertUser(Connection c, long id, String username, String hash) throws Exception {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO sys_user (id, username, display_name, email, password_hash, status) "
                        + "VALUES (?, ?, 'IT', ?, ?, 'ACTIVE')")) {
            ps.setLong(1, id);
            ps.setString(2, username);
            ps.setString(3, username + "@test.local");
            ps.setString(4, hash);
            ps.executeUpdate();
        }
    }

    private static long seedApproval(Connection c, long tenant, long requester, long approvalId,
                                     String status, String expiresSql) throws Exception {
        long runId = approvalId * 10 + 1;
        long policyId = approvalId * 10 + 2;
        try (Statement st = c.createStatement()) {
            st.execute("INSERT INTO platform_run (id, tenant_id, run_code, owner_user_id, run_type, "
                    + "target_id, target_version_id, manifest_id, manifest_hash, request_id, deadline_at) VALUES ("
                    + runId + ", " + tenant + ", 'run-dec-" + approvalId + "', " + requester + ", 'AGENT', 1, 1, "
                    + "'mf-1', '" + MANIFEST + "', 'req-dec-" + approvalId + "', NOW() + interval '1 hour')");
            st.execute("INSERT INTO ai_approval_policy (id, tenant_id, policy_code, policy_name, "
                    + "policy_version, risk_level, approval_mode, approval_config, status) VALUES ("
                    + policyId + ", " + tenant + ", 'it-dec-policy-" + approvalId + "', 'IT Policy', 1, 'HIGH', 'SINGLE', "
                    + "'{}'::jsonb, 'PUBLISHED')");
            st.execute("INSERT INTO ai_approval (id, tenant_id, approval_code, run_id, requester_user_id, "
                    + "tool_id, tool_version_id, policy_id, policy_version, resource_scope, action_code, "
                    + "input_hash, request_summary, status, expires_at) VALUES ("
                    + approvalId + ", " + tenant + ", 'apv-dec-" + approvalId + "', " + runId + ", " + requester + ", "
                    + "1, 50002, " + policyId + ", 1, '{}'::jsonb, 'tool.invoke', '" + ARGS_HASH
                    + "', '{}'::jsonb, '" + status + "', " + expiresSql + ")");
        }
        return runId;
    }

    private String login(String username) {
        ResponseEntity<Map> response = rest.postForEntity("/api/v1/auth/login",
                json(Map.of("username", username, "password", PASSWORD)), Map.class);
        assertEquals(HttpStatus.OK, response.getStatusCode(), "登录应成功: " + response.getBody());
        Map<String, Object> data = (Map<String, Object>) response.getBody().get("data");
        return (String) data.get("accessToken");
    }

    private static HttpEntity<Object> json(Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return new HttpEntity<>(body, headers);
    }

    private static HttpEntity<Object> bearer(Object body, String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(token);
        return new HttpEntity<>(body, headers);
    }

    private static String errorCode(ResponseEntity<Map> response) {
        Map<String, Object> error = (Map<String, Object>) response.getBody().get("error");
        return (String) error.get("code");
    }

    private static String queryString(Connection c, String sql, Object... args) throws Exception {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) {
                ps.setObject(i + 1, args[i]);
            }
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    // ------------------------------------------------------------------ 用例

    @Test
    void 审批决策_APPROVE与REJECT与负例全链路() throws Exception {
        long tenant = 930000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        long[] users = seedTenantAndUsers(tenant);
        long requester = users[0];
        long approver = users[1];

        String approverToken = login("it_appr_" + tenant);
        String requesterToken = login("it_req_" + tenant);

        long approvalApprove = tenant + 300;
        long approvalReject = tenant + 301;
        try (Connection c = DriverManager.getConnection(URL)) {
            seedApproval(c, tenant, requester, approvalApprove, "PENDING", "NOW() + interval '10 minutes'");
            seedApproval(c, tenant, requester, approvalReject, "PENDING", "NOW() + interval '10 minutes'");

            // ---- 未认证 → 401
            ResponseEntity<Map> noAuth = rest.exchange(
                    "/api/v1/approvals/" + approvalApprove + "/decision", HttpMethod.POST,
                    json(Map.of("decision", "APPROVE")), Map.class);
            assertEquals(HttpStatus.UNAUTHORIZED, noAuth.getStatusCode());

            // ---- 无 tool:approve 权限（发起人）→ 403 ACCESS_DENIED
            ResponseEntity<Map> noPerm = rest.exchange(
                    "/api/v1/approvals/" + approvalApprove + "/decision", HttpMethod.POST,
                    bearer(Map.of("decision", "APPROVE"), requesterToken), Map.class);
            assertEquals(HttpStatus.FORBIDDEN, noPerm.getStatusCode());
            assertEquals("ACCESS_DENIED", errorCode(noPerm));

            // ---- APPROVE → 200 APPROVED
            ResponseEntity<Map> approved = rest.exchange(
                    "/api/v1/approvals/" + approvalApprove + "/decision", HttpMethod.POST,
                    bearer(Map.of("decision", "APPROVE", "comment", "ok"), approverToken), Map.class);
            assertEquals(HttpStatus.OK, approved.getStatusCode(), "决策应 200: " + approved.getBody());
            Map<String, Object> data = (Map<String, Object>) approved.getBody().get("data");
            assertEquals("APPROVED", data.get("status"));
            assertEquals("APPROVE", data.get("decision"));
            assertEquals(String.valueOf(approver), data.get("approverUserId"));
            assertNotNull(data.get("decidedAt"));
            assertEquals("APPROVED", queryString(c,
                    "SELECT status FROM ai_approval WHERE tenant_id = ? AND id = ?", tenant, approvalApprove));
            assertEquals("1", queryString(c,
                    "SELECT count(*)::text FROM ai_approval_decision WHERE tenant_id = ? "
                            + "AND approval_request_id = ? AND approver_user_id = ? AND decision = 'APPROVE'",
                    tenant, approvalApprove, approver));

            // ---- 同一审批人重复决策 → 409 APPROVAL_DECISION_DUPLICATED
            ResponseEntity<Map> duplicate = rest.exchange(
                    "/api/v1/approvals/" + approvalApprove + "/decision", HttpMethod.POST,
                    bearer(Map.of("decision", "REJECT"), approverToken), Map.class);
            assertEquals(HttpStatus.CONFLICT, duplicate.getStatusCode());
            assertEquals("APPROVAL_DECISION_DUPLICATED", errorCode(duplicate));

            // ---- REJECT → 200 REJECTED
            ResponseEntity<Map> rejected = rest.exchange(
                    "/api/v1/approvals/" + approvalReject + "/decision", HttpMethod.POST,
                    bearer(Map.of("decision", "REJECT", "comment", "no"), approverToken), Map.class);
            assertEquals(HttpStatus.OK, rejected.getStatusCode(), "拒绝决策应 200: " + rejected.getBody());
            assertEquals("REJECTED", ((Map<String, Object>) rejected.getBody().get("data")).get("status"));
            assertEquals("REJECTED", queryString(c,
                    "SELECT status FROM ai_approval WHERE tenant_id = ? AND id = ?", tenant, approvalReject));

            // ---- 已 REJECTED 状态再决策（同审批人）→ 409 DECISION_DUPLICATED（先于状态检查）
            ResponseEntity<Map> afterReject = rest.exchange(
                    "/api/v1/approvals/" + approvalReject + "/decision", HttpMethod.POST,
                    bearer(Map.of("decision", "APPROVE"), approverToken), Map.class);
            assertEquals(HttpStatus.CONFLICT, afterReject.getStatusCode());
            assertEquals("APPROVAL_DECISION_DUPLICATED", errorCode(afterReject));
        }
    }

    @Test
    void 审批决策_禁止自审批与过期与非法状态() throws Exception {
        long tenant = 940000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        long[] users = seedTenantAndUsers(tenant);
        long requester = users[0];
        long approver = users[1];

        // 给发起人也授予 tool:approve 权限以验证「自审批」被业务规则拒绝
        try (Connection c = DriverManager.getConnection(URL)) {
            try (Statement st = c.createStatement()) {
                st.execute("INSERT INTO sys_user_role (tenant_id, user_id, role_id) VALUES ("
                        + tenant + ", " + requester + ", " + (tenant + 3) + ")");
            }
        }
        String requesterToken = login("it_req_" + tenant);
        String approverToken = login("it_appr_" + tenant);

        try (Connection c = DriverManager.getConnection(URL)) {
            long approvalSelf = tenant + 310;
            long approvalExpired = tenant + 311;
            long approvalCanceled = tenant + 312;
            seedApproval(c, tenant, requester, approvalSelf, "PENDING", "NOW() + interval '10 minutes'");
            seedApproval(c, tenant, requester, approvalExpired, "PENDING", "NOW() - interval '1 minute'");
            seedApproval(c, tenant, requester, approvalCanceled, "CANCELED", "NOW() + interval '10 minutes'");

            // ---- 自审批 → 403 APPROVAL_NOT_PERMITTED
            ResponseEntity<Map> self = rest.exchange(
                    "/api/v1/approvals/" + approvalSelf + "/decision", HttpMethod.POST,
                    bearer(Map.of("decision", "APPROVE"), requesterToken), Map.class);
            assertEquals(HttpStatus.FORBIDDEN, self.getStatusCode());
            assertEquals("APPROVAL_NOT_PERMITTED", errorCode(self));

            // ---- 过期 → 409 APPROVAL_EXPIRED（过期判定不持久化，状态保持 PENDING）
            ResponseEntity<Map> expired = rest.exchange(
                    "/api/v1/approvals/" + approvalExpired + "/decision", HttpMethod.POST,
                    bearer(Map.of("decision", "APPROVE"), approverToken), Map.class);
            assertEquals(HttpStatus.CONFLICT, expired.getStatusCode());
            assertEquals("APPROVAL_EXPIRED", errorCode(expired));
            assertEquals("PENDING", queryString(c,
                    "SELECT status FROM ai_approval WHERE tenant_id = ? AND id = ?", tenant, approvalExpired));

            // ---- 非 PENDING（CANCELED）→ 409 APPROVAL_STATE_INVALID
            ResponseEntity<Map> canceled = rest.exchange(
                    "/api/v1/approvals/" + approvalCanceled + "/decision", HttpMethod.POST,
                    bearer(Map.of("decision", "APPROVE"), approverToken), Map.class);
            assertEquals(HttpStatus.CONFLICT, canceled.getStatusCode());
            assertEquals("APPROVAL_STATE_INVALID", errorCode(canceled));

            // ---- 不存在 → 404 APPROVAL_NOT_FOUND
            ResponseEntity<Map> missing = rest.exchange(
                    "/api/v1/approvals/" + (tenant + 999) + "/decision", HttpMethod.POST,
                    bearer(Map.of("decision", "APPROVE"), approverToken), Map.class);
            assertEquals(HttpStatus.NOT_FOUND, missing.getStatusCode());
            assertEquals("APPROVAL_NOT_FOUND", errorCode(missing));
        }
    }

    private static void assertNotNull(Object value) {
        org.junit.jupiter.api.Assertions.assertNotNull(value);
    }
}