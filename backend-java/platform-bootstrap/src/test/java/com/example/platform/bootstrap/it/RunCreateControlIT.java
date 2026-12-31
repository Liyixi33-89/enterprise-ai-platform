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
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M2.1 真实 PG 端到端 IT：Run+Task 创建（同事务 Manifest/投影/Outbox）+ 幂等键 + 取消/恢复意图。
 *
 * <p>覆盖 CONTRACT-008 §3.5 / §7.6 / §16 与 API契约 §2：
 * <ol>
 *   <li>POST /api/v1/ai/runs（Idempotency-Key）→ 202 runId/taskId/eventsUrl；
 *       platform_task(CREATED) / platform_run / ai_manifest（冻结 hash）/
 *       platform_run_projection(ACCEPTED) / platform_outbox(ExecuteRun, PENDING) 同事务落库；</li>
 *   <li>同键同内容重放 → 返回既有 runId（idempotentHit=true），不重复建 Run/命令；</li>
 *   <li>同键不同内容 → 409 COMMON_IDEMPOTENCY_CONFLICT；缺 Idempotency-Key → 400；</li>
 *   <li>取消（CANCEL_REQUESTED 意图，非终态）→ platform_run.cancel_requested_at + CancelRun 命令；
 *       重复取消幂等；恢复 → ResumeRun 命令携带原 manifestHash。</li>
 * </ol>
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
                "platform.environment=local",
                "platform.security.service-identity-secret=internal-it-secret-0123456789abcdef",
                "platform.security.jwt-secret=it-secret-key-0123456789abcdef0123456789abcdef"
        })
class RunCreateControlIT {

    private static final java.util.concurrent.atomic.AtomicLong TENANT_SEQ =
            new java.util.concurrent.atomic.AtomicLong(Math.abs(java.util.concurrent.ThreadLocalRandom.current().nextLong()) % 999_000L + 1);

    private static final String URL =
            "jdbc:postgresql://127.0.0.1:15437/platform_it_db?user=postgres";
    private static final BCryptPasswordHasher HASHER = new BCryptPasswordHasher();
    private static final String PASSWORD = "RunRunPass!2026";

    @Autowired
    private TestRestTemplate rest;

    @BeforeAll
    static void migrate() {
        Flyway.configure().dataSource(URL, "", "")
                .locations("filesystem:../../database/platform_db/migrations")
                .baselineOnMigrate(false).load().migrate();
    }

    // ------------------------------------------------------------------ helpers

    private static HttpEntity<Object> json(Object body) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        return new HttpEntity<>(body, h);
    }

    private static HttpEntity<Object> bearer(Object body, String token) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        h.setBearerAuth(token);
        return new HttpEntity<>(body, h);
    }

    private static HttpEntity<Object> withHeader(HttpEntity<Object> base, String name, String value) {
        HttpHeaders h = new HttpHeaders();
        h.putAll(base.getHeaders());
        if (value != null) {
            h.set(name, value);
        }
        return new HttpEntity<>(base.getBody(), h);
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

    private String login(String username, String password) {
        ResponseEntity<Map> r = rest.postForEntity("/api/v1/auth/login",
                json(Map.of("username", username, "password", password)), Map.class);
        assertEquals(HttpStatus.OK, r.getStatusCode(), "登录应成功: " + r.getBody());
        return (String) ((Map<String, Object>) r.getBody().get("data")).get("accessToken");
    }

    /** seed：租户 + 管理员（run:create/cancel/resume/billing 全权限）。 */
    private static long[] seed(Connection c, long tenant) throws Exception {
        String hash = HASHER.hash(PASSWORD);
        try (Statement st = c.createStatement()) {
            st.execute("INSERT INTO sys_tenant (id, code, name, contact_name, contact_email, "
                    + "tenant_type, default_timezone, created_by, status, policy_json) VALUES ("
                    + tenant + ", 'it-run-" + tenant + "', 'IT Run', 'IT', 'it@run.local', "
                    + "'ENTERPRISE', 'UTC', 0, 'ACTIVE', '{}'::jsonb)");
        }
        long admin = tenant + 1;
        long role = tenant + 2;
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO sys_user (id, username, display_name, email, password_hash, status) "
                        + "VALUES (?, ?, 'IT', ?, ?, 'ACTIVE')")) {
            ps.setLong(1, admin);
            ps.setString(2, "it_run_admin_" + tenant);
            ps.setString(3, "it_run_admin_" + tenant + "@test.local");
            ps.setString(4, hash);
            ps.executeUpdate();
        }
        try (Statement st = c.createStatement()) {
            st.execute("INSERT INTO sys_tenant_member (tenant_id, user_id, status) VALUES ("
                    + tenant + ", " + admin + ", 'ACTIVE')");
            st.execute("INSERT INTO sys_role (id, tenant_id, code, name, status) VALUES ("
                    + role + ", " + tenant + ", 'IT_RUN_ADMIN_" + tenant + "', 'IT', 'ACTIVE')");
            st.execute("INSERT INTO sys_user_role (tenant_id, user_id, role_id) VALUES ("
                    + tenant + ", " + admin + ", " + role + ")");
            st.execute("INSERT INTO sys_permission "
                    + "(tenant_id, code, name, action, resource_type, risk_level, description, status) "
                    + "SELECT " + tenant + ", code, name, action, resource_type, risk_level, description, status "
                    + "FROM sys_permission WHERE tenant_id = 0 "
                    + "ON CONFLICT (tenant_id, code) DO NOTHING");
            st.execute("INSERT INTO sys_role_permission (tenant_id, role_id, permission_id) "
                    + "SELECT " + tenant + ", " + role + ", p.id FROM sys_permission p "
                    + "WHERE p.tenant_id = " + tenant + " AND p.code IN ("
                    + "'run:create','run:cancel','run:resume','run:view','task:create','task:view') "
                    + "ON CONFLICT (tenant_id, role_id, permission_id) DO NOTHING");
        }
        return new long[]{admin};
    }

    private static Map<String, Object> createRunBody(Long agentVersionId, Long workflowVersionId,
                                                     Long targetId, String inputRef,
                                                     String deadlineAt) {
        Map<String, Object> body = new LinkedHashMap<>();
        if (agentVersionId != null) {
            body.put("agentVersionId", agentVersionId);
        }
        if (workflowVersionId != null) {
            body.put("workflowVersionId", workflowVersionId);
        }
        if (targetId != null) {
            body.put("targetId", targetId);
        }
        if (inputRef != null) {
            body.put("inputRef", inputRef);
        }
        if (deadlineAt != null) {
            body.put("deadlineAt", deadlineAt);
        }
        return body;
    }

    // ------------------------------------------------------------------ 测试

    @Test
    void 创建Run同事务落库Manifest投影与Outbox且幂等重放返回既有Run() throws Exception {
        long tenant = 1410000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        try (Connection c = DriverManager.getConnection(URL)) {
            seed(c, tenant);
        }
        String token = login("it_run_admin_" + tenant, PASSWORD);

        Map<String, Object> body = createRunBody(5001L, null, null, null, null);
        HttpEntity<Object> req = withHeader(bearer(body, token), "Idempotency-Key", "idem-run-1");
        ResponseEntity<Map> created = rest.exchange("/api/v1/ai/runs", HttpMethod.POST, req, Map.class);
        assertEquals(HttpStatus.ACCEPTED, created.getStatusCode(), "创建 Run 应 202: " + created.getBody());
        Map<String, Object> data = (Map<String, Object>) created.getBody().get("data");
        String runId = (String) data.get("runId");
        String taskId = (String) data.get("taskId");
        assertEquals("/api/v1/ai/runs/" + runId + "/events", data.get("eventsUrl"));
        assertEquals(false, data.get("idempotentHit"));

        try (Connection c = DriverManager.getConnection(URL)) {
            long rid = Long.parseLong(runId);
            long tid = Long.parseLong(taskId);
            assertEquals("CREATED", queryString(c,
                    "SELECT status FROM platform_task WHERE tenant_id = ? AND id = ?", tenant, tid));
            assertEquals("AGENT", queryString(c,
                    "SELECT run_type FROM platform_run WHERE tenant_id = ? AND id = ?", tenant, rid));
            assertEquals(String.valueOf(tid), queryString(c,
                    "SELECT task_id::text FROM platform_run WHERE tenant_id = ? AND id = ?", tenant, rid));
            String manifestHash = queryString(c,
                    "SELECT manifest_hash FROM platform_run WHERE tenant_id = ? AND id = ?", tenant, rid);
            assertNotNull(manifestHash);
            assertEquals(64, manifestHash.length());
            assertEquals(manifestHash, queryString(c,
                    "SELECT manifest_hash FROM ai_manifest WHERE tenant_id = ? AND run_id = ?", tenant, rid),
                    "ai_manifest 冻结 Manifest 与 Run 绑定同一 hash");
            assertEquals("ACCEPTED", queryString(c,
                    "SELECT status FROM platform_run_projection WHERE tenant_id = ? AND run_id = ?",
                    tenant, rid));
            assertEquals("1", queryString(c,
                    "SELECT count(*)::text FROM platform_outbox WHERE tenant_id = ? "
                            + "AND message_type = 'ExecuteRun' AND status = 'PENDING'", tenant));
            String payload = queryString(c,
                    "SELECT payload_json::text FROM platform_outbox WHERE tenant_id = ? "
                            + "AND message_type = 'ExecuteRun'", tenant).replace(" ", "");
            assertTrue(payload.contains("\"type\":\"ExecuteRun\"")
                    && payload.contains("\"runId\":\"" + rid + "\"")
                    && payload.contains("\"manifestHash\":\"" + manifestHash + "\""),
                    "Outbox 信封应含 ExecuteRun 与绑定字段: " + payload);
        }

        // 同键同内容重放 → 既有 Run（不重复建 Run/命令）
        ResponseEntity<Map> replay = rest.exchange("/api/v1/ai/runs", HttpMethod.POST, req, Map.class);
        assertEquals(HttpStatus.ACCEPTED, replay.getStatusCode());
        Map<String, Object> replayData = (Map<String, Object>) replay.getBody().get("data");
        assertEquals(runId, replayData.get("runId"));
        assertEquals(taskId, replayData.get("taskId"));
        assertEquals(true, replayData.get("idempotentHit"));
        try (Connection c = DriverManager.getConnection(URL)) {
            assertEquals("1", queryString(c,
                    "SELECT count(*)::text FROM platform_run WHERE tenant_id = ?", tenant));
            assertEquals("1", queryString(c,
                    "SELECT count(*)::text FROM platform_outbox WHERE tenant_id = ? "
                            + "AND message_type = 'ExecuteRun'", tenant));
        }
    }

    @Test
    void 同幂等键不同内容返回409且缺幂等键返回400() throws Exception {
        long tenant = 1420000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        try (Connection c = DriverManager.getConnection(URL)) {
            seed(c, tenant);
        }
        String token = login("it_run_admin_" + tenant, PASSWORD);

        HttpEntity<Object> first = withHeader(
                bearer(createRunBody(5001L, null, null, null, null), token),
                "Idempotency-Key", "idem-conflict-1");
        ResponseEntity<Map> ok = rest.exchange("/api/v1/ai/runs", HttpMethod.POST, first, Map.class);
        assertEquals(HttpStatus.ACCEPTED, ok.getStatusCode());

        // 同键不同内容（agentVersionId 不同）→ 409 COMMON_IDEMPOTENCY_CONFLICT
        HttpEntity<Object> conflict = withHeader(
                bearer(createRunBody(9999L, null, null, null, null), token),
                "Idempotency-Key", "idem-conflict-1");
        ResponseEntity<Map> conflictResp = rest.exchange("/api/v1/ai/runs", HttpMethod.POST,
                conflict, Map.class);
        assertEquals(HttpStatus.CONFLICT, conflictResp.getStatusCode(),
                "同键不同内容应 409: " + conflictResp.getBody());
        assertEquals("COMMON_IDEMPOTENCY_CONFLICT",
                ((Map<String, Object>) conflictResp.getBody().get("error")).get("code"));

        // 缺 Idempotency-Key → 400
        ResponseEntity<Map> missing = rest.exchange("/api/v1/ai/runs", HttpMethod.POST,
                bearer(createRunBody(5001L, null, null, null, null), token), Map.class);
        assertEquals(HttpStatus.BAD_REQUEST, missing.getStatusCode());

        // agentVersionId / workflowVersionId 二者皆空 → 400
        HttpEntity<Object> neither = withHeader(
                bearer(createRunBody(null, null, null, null, null), token),
                "Idempotency-Key", "idem-neither-1");
        ResponseEntity<Map> neitherResp = rest.exchange("/api/v1/ai/runs", HttpMethod.POST,
                neither, Map.class);
        assertEquals(HttpStatus.BAD_REQUEST, neitherResp.getStatusCode());
    }

    @Test
    void WorkflowRun创建写入WORKFLOW类型且取消恢复为意图并追加命令() throws Exception {
        long tenant = 1430000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        try (Connection c = DriverManager.getConnection(URL)) {
            seed(c, tenant);
        }
        String token = login("it_run_admin_" + tenant, PASSWORD);

        HttpEntity<Object> req = withHeader(
                bearer(createRunBody(null, 7001L, null, "obj://input/run-1", null), token),
                "Idempotency-Key", "idem-wf-1");
        ResponseEntity<Map> created = rest.exchange("/api/v1/ai/runs", HttpMethod.POST, req, Map.class);
        assertEquals(HttpStatus.ACCEPTED, created.getStatusCode(), "创建 Workflow Run 应 202: " + created.getBody());
        Map<String, Object> data = (Map<String, Object>) created.getBody().get("data");
        long runId = Long.parseLong((String) data.get("runId"));
        try (Connection c = DriverManager.getConnection(URL)) {
            assertEquals("WORKFLOW", queryString(c,
                    "SELECT run_type FROM platform_run WHERE tenant_id = ? AND id = ?", tenant, runId));
            assertEquals("WORKFLOW", queryString(c,
                    "SELECT entry_type FROM ai_manifest WHERE tenant_id = ? AND run_id = ?", tenant, runId));
            String payload = queryString(c,
                    "SELECT payload_json::text FROM platform_outbox WHERE tenant_id = ? "
                            + "AND message_type = 'ExecuteRun'", tenant).replace(" ", "");
            assertTrue(payload.contains("\"workflowVersionId\":\"7001\""),
                    "Workflow Run 的 ExecuteRun 应携带 workflowVersionId: " + payload);
            assertTrue(!payload.contains("\"agentVersionId\""),
                    "ExecuteRun payload 不得出现 agentVersionId: " + payload);
        }

        // 取消：控制意图 CANCEL_REQUESTED + CancelRun 命令；platform_run.cancel_requested_at 落库
        Map<String, Object> cancelBody = new LinkedHashMap<>();
        cancelBody.put("reason", "USER_REQUEST");
        ResponseEntity<Map> cancel = rest.exchange("/api/v1/ai/runs/" + runId + "/cancel",
                HttpMethod.POST, bearer(cancelBody, token), Map.class);
        assertEquals(HttpStatus.ACCEPTED, cancel.getStatusCode(), "取消应 202: " + cancel.getBody());
        assertEquals("CANCEL_REQUESTED",
                ((Map<String, Object>) cancel.getBody().get("data")).get("status"));
        try (Connection c = DriverManager.getConnection(URL)) {
            assertNotNull(queryString(c,
                    "SELECT cancel_requested_at::text FROM platform_run WHERE tenant_id = ? AND id = ?",
                    tenant, runId), "取消意图写入 platform_run.cancel_requested_at");
            assertEquals("1", queryString(c,
                    "SELECT count(*)::text FROM platform_outbox WHERE tenant_id = ? "
                            + "AND message_type = 'CancelRun'", tenant));
        }
        // 重复取消 → 幂等，不追加新命令
        ResponseEntity<Map> cancelAgain = rest.exchange("/api/v1/ai/runs/" + runId + "/cancel",
                HttpMethod.POST, bearer(cancelBody, token), Map.class);
        assertEquals(HttpStatus.ACCEPTED, cancelAgain.getStatusCode());
        try (Connection c = DriverManager.getConnection(URL)) {
            assertEquals("1", queryString(c,
                    "SELECT count(*)::text FROM platform_outbox WHERE tenant_id = ? "
                            + "AND message_type = 'CancelRun'", tenant));
        }
        // 取消中的 Run 拒绝恢复（409）
        ResponseEntity<Map> resumeCanceled = rest.exchange("/api/v1/ai/runs/" + runId + "/resume",
                HttpMethod.POST, bearer(new LinkedHashMap<>(), token), Map.class);
        assertEquals(HttpStatus.CONFLICT, resumeCanceled.getStatusCode());

        // 另一租户/新 Run：恢复命令携带原 manifestHash
        HttpEntity<Object> req2 = withHeader(
                bearer(createRunBody(5001L, null, null, null, null), token),
                "Idempotency-Key", "idem-resume-1");
        ResponseEntity<Map> created2 = rest.exchange("/api/v1/ai/runs", HttpMethod.POST, req2, Map.class);
        long runId2 = Long.parseLong((String) ((Map<String, Object>) created2.getBody().get("data"))
                .get("runId"));
        String manifestHash2;
        try (Connection c = DriverManager.getConnection(URL)) {
            manifestHash2 = queryString(c,
                    "SELECT manifest_hash FROM platform_run WHERE tenant_id = ? AND id = ?",
                    tenant, runId2);
        }
        Map<String, Object> resumeBody = new LinkedHashMap<>();
        resumeBody.put("checkpointRef", "checkpoint://run/" + runId2 + "/ckpt-3");
        ResponseEntity<Map> resume = rest.exchange("/api/v1/ai/runs/" + runId2 + "/resume",
                HttpMethod.POST, bearer(resumeBody, token), Map.class);
        assertEquals(HttpStatus.ACCEPTED, resume.getStatusCode(), "恢复应 202: " + resume.getBody());
        assertEquals("RESUME_REQUESTED",
                ((Map<String, Object>) resume.getBody().get("data")).get("status"));
        try (Connection c = DriverManager.getConnection(URL)) {
            assertNotNull(queryString(c,
                    "SELECT resume_requested_at::text FROM platform_run WHERE tenant_id = ? AND id = ?",
                    tenant, runId2));
            String resumePayload = queryString(c,
                    "SELECT payload_json::text FROM platform_outbox WHERE tenant_id = ? "
                            + "AND message_type = 'ResumeRun'", tenant).replace(" ", "");
            assertTrue(resumePayload.contains("\"manifestHash\":\"" + manifestHash2 + "\""),
                    "ResumeRun 必须携带原 Manifest hash: " + resumePayload);
            assertTrue(resumePayload.contains("\"checkpointRef\":\"checkpoint://run/" + runId2 + "/ckpt-3\""));
        }
        // 未登录访问 → 401
        ResponseEntity<Map> unauth = rest.exchange("/api/v1/ai/runs", HttpMethod.POST,
                json(createRunBody(1L, null, null, null, null)), Map.class);
        assertEquals(HttpStatus.UNAUTHORIZED, unauth.getStatusCode());
    }
}