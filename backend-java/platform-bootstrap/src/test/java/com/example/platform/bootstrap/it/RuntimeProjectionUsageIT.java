package com.example.platform.bootstrap.it;

import com.example.platform.security.application.service.ServiceIdentityVerifier;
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
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M1.3 真实 PG 端到端 IT：运行期事件消费 → 状态投影（Run/Task）+ Usage 账本。
 *
 * <p>覆盖卡级验收「重复/乱序/漏事件对账；账本按 callId+attempt 去重；投影序号不回退」：
 * <ol>
 *   <li>RunStatusChanged：投影推进 + Task 同步 + 幂等重投 + 旧序号忽略 + 缺口 RETRY_WAIT 不推进 + 补齐后清空 + 终态保护；</li>
 *   <li>UNKNOWN 投影为 WAITING + reconciliationRequired（不折叠 FAILED）；执行层 SUCCESS 被拒（DEAD）；</li>
 *   <li>不同内容复用 eventId → 409；未知事件类型 → 保存并 DEAD；</li>
 *   <li>UsageMeasured：入账 + 同事件重投幂等 + 同 callId/attemptNo 不重复入账 + attemptNo 递增分别入账 +
 *       UNKNOWN quantity=NULL/CORRECTION_REQUIRED + manifestHash 不匹配 403。</li>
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
class RuntimeProjectionUsageIT {

    private static final java.util.concurrent.atomic.AtomicLong TENANT_SEQ = new java.util.concurrent.atomic.AtomicLong(
            Math.abs(java.util.concurrent.ThreadLocalRandom.current().nextLong())
                    % 999_000L + 1);

    private static final String URL =
            "jdbc:postgresql://127.0.0.1:15437/platform_it_db?user=postgres";
    private static final String MANIFEST = "c".repeat(64);

    @Autowired
    private TestRestTemplate rest;

    @BeforeAll
    static void migrate() {
        Flyway.configure().dataSource(URL, "", "")
                .locations("filesystem:../../database/platform_db/migrations")
                .baselineOnMigrate(false).load().migrate();
    }

    // ------------------------------------------------------------------ helpers

    private static String assertion(long tenantId) {
        return new ServiceIdentityVerifier("internal-it-secret-0123456789abcdef",
                "local", Clock.systemUTC(), 300).sign("python-ai-engine", tenantId, 120);
    }

    private static HttpEntity<Object> internal(Object body, long tenantId) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        h.set(ServiceIdentityVerifier.ASSERTION_HEADER, assertion(tenantId));
        return new HttpEntity<>(body, h);
    }

    private static String errorCode(ResponseEntity<Map> r) {
        return (String) ((Map<String, Object>) r.getBody().get("error")).get("code");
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

    /** seed：租户 + Task + Run（Run.task_id 绑定 Task）。 */
    private static long[] seedRun(Connection c, long tenant, long taskId, long runId) throws Exception {
        try (Statement st = c.createStatement()) {
            st.execute("INSERT INTO sys_tenant (id, code, name, contact_name, contact_email, "
                    + "tenant_type, default_timezone, created_by, status, policy_json) VALUES ("
                    + tenant + ", 'it-proj-" + tenant + "', 'IT Proj', 'IT', 'it@test.local', "
                    + "'ENTERPRISE', 'UTC', 0, 'ACTIVE', '{}'::jsonb)");
            st.execute("INSERT INTO platform_task (id, tenant_id, task_code, owner_user_id, "
                    + "task_type, title, status) VALUES (" + taskId + ", " + tenant
                    + ", 'task-proj-" + taskId + "', 1, 'AI_EXECUTION', 'IT Task', 'CREATED')");
            st.execute("INSERT INTO platform_run (id, tenant_id, run_code, task_id, owner_user_id, "
                    + "run_type, target_id, target_version_id, manifest_id, manifest_hash, request_id, "
                    + "deadline_at) VALUES (" + runId + ", " + tenant + ", 'run-proj-" + runId + "', "
                    + taskId + ", 1, 'AGENT', 1, 1, 'mf-1', '" + MANIFEST + "', 'req-proj-" + runId
                    + "', NOW() + interval '1 hour')");
        }
        return new long[]{tenant, taskId, runId};
    }

    private static Map<String, Object> runStatusBody(String eventId, long runId, long taskId,
                                                      long executionId, long seq, String status,
                                                      Map<String, Object> extra) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("runId", String.valueOf(runId));
        payload.put("taskId", String.valueOf(taskId));
        payload.put("executionId", String.valueOf(executionId));
        payload.put("status", status);
        payload.put("eventSeq", seq);
        payload.put("occurredAt", Instant.now().toString());
        payload.putAll(extra == null ? Map.of() : extra);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("eventId", eventId);
        body.put("schemaVersion", "1.0");
        body.put("eventType", "RunStatusChanged");
        body.put("payload", payload);
        return body;
    }

    private static Map<String, Object> usageBody(String eventId, long runId, long taskId,
                                                 String callId, int attemptNo,
                                                 String usageStatus, Integer input,
                                                 Integer output, String manifestHash) {
        Map<String, Object> usage = new LinkedHashMap<>();
        usage.put("providerId", "provider-1");
        usage.put("modelVersionId", "mv-1");
        usage.put("providerRequestId", "req-1");
        usage.put("usageSource", "PROVIDER_RESPONSE");
        usage.put("usageStatus", usageStatus);
        usage.put("metricType", "CHAT_COMPLETION");
        usage.put("inputTokens", input);
        usage.put("outputTokens", output);
        usage.put("occurredAt", Instant.now().toString());
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("usageId", "usage-" + callId + "-" + attemptNo);
        payload.put("runId", String.valueOf(runId));
        payload.put("taskId", String.valueOf(taskId));
        payload.put("executionId", "40001");
        payload.put("manifestHash", manifestHash);
        payload.put("callId", callId);
        payload.put("attemptNo", attemptNo);
        payload.put("usage", usage);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("eventId", eventId);
        body.put("schemaVersion", "1.0");
        body.put("eventType", "UsageMeasured");
        body.put("payload", payload);
        return body;
    }

    private ResponseEntity<Map> postEvent(Object body, long tenantId) {
        return rest.exchange("/internal/v1/runtime-events", HttpMethod.POST,
                internal(body, tenantId), Map.class);
    }

    // ------------------------------------------------------------------ 投影

    @Test
    void 运行期事件驱动状态投影且幂等乱序缺口保护() throws Exception {
        long tenant = 1110000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        long taskId = tenant + 10;
        long runId = tenant + 20;
        try (Connection c = DriverManager.getConnection(URL)) {
            seedRun(c, tenant, taskId, runId);
        }

        // 1) seq=1 RUNNING → 应用
        String evt1 = UUID.randomUUID().toString();
        Map<String, Object> body1 = runStatusBody(evt1, runId, taskId, 40001, 1, "RUNNING", null);
        ResponseEntity<Map> r1 = postEvent(body1, tenant);
        assertEquals(HttpStatus.ACCEPTED, r1.getStatusCode(), "应 202: " + r1.getBody());
        assertEquals(true, r1.getBody().get("created"));
        assertEquals("PROCESSED", r1.getBody().get("outcome"));

        try (Connection c = DriverManager.getConnection(URL)) {
            assertEquals("RUNNING", queryString(c,
                    "SELECT status FROM platform_run_projection WHERE tenant_id = ? AND run_id = ?",
                    tenant, runId));
            assertEquals("1", queryString(c,
                    "SELECT last_event_sequence::text FROM platform_run_projection WHERE tenant_id = ? AND run_id = ?",
                    tenant, runId));
            assertEquals("40001", queryString(c,
                    "SELECT current_execution_id::text FROM platform_run_projection WHERE tenant_id = ? AND run_id = ?",
                    tenant, runId));
            assertEquals("RUNNING", queryString(c,
                    "SELECT status FROM platform_task WHERE tenant_id = ? AND id = ?", tenant, taskId));
            assertEquals("PROCESSED", queryString(c,
                    "SELECT status FROM platform_inbox WHERE tenant_id = ? AND message_id = ?",
                    tenant, UUID.fromString(evt1)));
        }

        // 2) 同 eventId 重投（同内容）→ created=false，已完结幂等跳过（不再分发）
        ResponseEntity<Map> r1dup = postEvent(body1, tenant);
        assertEquals(HttpStatus.ACCEPTED, r1dup.getStatusCode());
        assertEquals(false, r1dup.getBody().get("created"));
        assertEquals("PROCESSED", r1dup.getBody().get("outcome"));

        // 3) 旧序号（seq=1）但新 eventId 且状态不同 → IGNORED，不回退
        ResponseEntity<Map> stale = postEvent(
                runStatusBody(UUID.randomUUID().toString(), runId, taskId, 40001, 1, "FAILED", null), tenant);
        assertEquals(HttpStatus.ACCEPTED, stale.getStatusCode());
        assertEquals("IGNORED", stale.getBody().get("outcome"));

        // 4) 缺口 seq=3（当前 seq=1）→ RETRY_WAIT：不推进序号/状态，登记待补序号 + 核验标记
        String gapEventId = UUID.randomUUID().toString();
        Map<String, Object> gapBody = runStatusBody(gapEventId, runId, taskId, 40001, 3, "SUCCEEDED", null);
        ResponseEntity<Map> gap = postEvent(gapBody, tenant);
        assertEquals(HttpStatus.ACCEPTED, gap.getStatusCode());
        assertEquals("RETRY_WAIT", gap.getBody().get("outcome"));

        try (Connection c = DriverManager.getConnection(URL)) {
            assertEquals("RUNNING", queryString(c,
                    "SELECT status FROM platform_run_projection WHERE tenant_id = ? AND run_id = ?",
                    tenant, runId), "缺口事件不得推进状态");
            assertEquals("1", queryString(c,
                    "SELECT last_event_sequence::text FROM platform_run_projection WHERE tenant_id = ? AND run_id = ?",
                    tenant, runId), "缺口事件不得推进事件序号");
            assertEquals("true", queryString(c,
                    "SELECT reconciliation_required::text FROM platform_run_projection WHERE tenant_id = ? AND run_id = ?",
                    tenant, runId));
            assertEquals("3", queryString(c,
                    "SELECT pending_gap_sequence::text FROM platform_run_projection WHERE tenant_id = ? AND run_id = ?",
                    tenant, runId));
            assertEquals("RETRY_WAIT", queryString(c,
                    "SELECT status FROM platform_inbox WHERE tenant_id = ? AND message_id = ?",
                    tenant, UUID.fromString(gapEventId)));
        }

        // 5) 不同内容复用同一 eventId → 409 COMMON_IDEMPOTENCY_CONFLICT
        ResponseEntity<Map> conflict = postEvent(
                runStatusBody(evt1, runId, taskId, 40001, 2, "FAILED", null), tenant);
        assertEquals(HttpStatus.CONFLICT, conflict.getStatusCode());
        assertEquals("COMMON_IDEMPOTENCY_CONFLICT", errorCode(conflict));

        // 6) seq=2 WAITING+reconciliation（UNKNOWN 语义）→ 应用；缺口 3 未补仍标核验
        String evt2 = UUID.randomUUID().toString();
        Map<String, Object> waitExtra = new LinkedHashMap<>();
        waitExtra.put("waitingReason", "RECONCILIATION");
        waitExtra.put("reconciliationRequired", true);
        waitExtra.put("errorCode", "TOOL_RESULT_UNKNOWN");
        ResponseEntity<Map> r2 = postEvent(
                runStatusBody(evt2, runId, taskId, 40001, 2, "WAITING", waitExtra), tenant);
        assertEquals("PROCESSED", r2.getBody().get("outcome"));

        try (Connection c = DriverManager.getConnection(URL)) {
            assertEquals("WAITING", queryString(c,
                    "SELECT status FROM platform_run_projection WHERE tenant_id = ? AND run_id = ?",
                    tenant, runId));
            assertEquals("RECONCILIATION", queryString(c,
                    "SELECT waiting_reason FROM platform_run_projection WHERE tenant_id = ? AND run_id = ?",
                    tenant, runId));
            assertEquals("true", queryString(c,
                    "SELECT reconciliation_required::text FROM platform_run_projection WHERE tenant_id = ? AND run_id = ?",
                    tenant, runId));
            assertEquals("TOOL_RESULT_UNKNOWN", queryString(c,
                    "SELECT reconciliation_reason FROM platform_run_projection WHERE tenant_id = ? AND run_id = ?",
                    tenant, runId));
            assertEquals("WAITING", queryString(c,
                    "SELECT status FROM platform_task WHERE tenant_id = ? AND id = ?", tenant, taskId));
        }

        // 7) 重投缺口事件（同 eventId、同内容，platform_inbox 为 RETRY_WAIT 允许重放）：
        //    现在 lastSeq=2，incoming seq=3 == last+1 → 应用并清空缺口/核验标记
        ResponseEntity<Map> gapReplay = postEvent(gapBody, tenant);
        assertEquals(HttpStatus.ACCEPTED, gapReplay.getStatusCode());
        assertEquals(false, gapReplay.getBody().get("created"));
        assertEquals("PROCESSED", gapReplay.getBody().get("outcome"));

        try (Connection c = DriverManager.getConnection(URL)) {
            assertEquals("SUCCEEDED", queryString(c,
                    "SELECT status FROM platform_run_projection WHERE tenant_id = ? AND run_id = ?",
                    tenant, runId));
            assertEquals("3", queryString(c,
                    "SELECT last_event_sequence::text FROM platform_run_projection WHERE tenant_id = ? AND run_id = ?",
                    tenant, runId));
            assertNull(queryString(c,
                    "SELECT pending_gap_sequence::text FROM platform_run_projection WHERE tenant_id = ? AND run_id = ?",
                    tenant, runId), "缺口补齐后应清空 pending_gap_sequence");
            assertEquals("false", queryString(c,
                    "SELECT reconciliation_required::text FROM platform_run_projection WHERE tenant_id = ? AND run_id = ?",
                    tenant, runId));
            assertEquals("SUCCEEDED", queryString(c,
                    "SELECT status FROM platform_task WHERE tenant_id = ? AND id = ?", tenant, taskId));
        }

        // 8) 终态保护：seq=4 FAILED → IGNORED（已确认终态不得被不同状态覆盖）
        ResponseEntity<Map> terminal = postEvent(
                runStatusBody(UUID.randomUUID().toString(), runId, taskId, 40001, 4, "FAILED", null), tenant);
        assertEquals("IGNORED", terminal.getBody().get("outcome"));

        try (Connection c = DriverManager.getConnection(URL)) {
            assertEquals("SUCCEEDED", queryString(c,
                    "SELECT status FROM platform_run_projection WHERE tenant_id = ? AND run_id = ?",
                    tenant, runId));
            assertEquals("SUCCEEDED", queryString(c,
                    "SELECT status FROM platform_task WHERE tenant_id = ? AND id = ?", tenant, taskId));
        }
    }

    @Test
    void UNKNOWN投影不折叠失败且执行层SUCCESS被拒进入DEAD() throws Exception {
        long tenant = 1120000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        long taskId = tenant + 10;
        long runId = tenant + 20;
        try (Connection c = DriverManager.getConnection(URL)) {
            seedRun(c, tenant, taskId, runId);
        }

        postEvent(runStatusBody(UUID.randomUUID().toString(), runId, taskId, 40001, 1, "RUNNING", null), tenant);

        Map<String, Object> unknown = new LinkedHashMap<>();
        unknown.put("waitingReason", "RECONCILIATION");
        unknown.put("reconciliationRequired", true);
        unknown.put("errorCode", "TOOL_RESULT_UNKNOWN");
        ResponseEntity<Map> r = postEvent(
                runStatusBody(UUID.randomUUID().toString(), runId, taskId, 40001, 2, "WAITING", unknown), tenant);
        assertEquals("PROCESSED", r.getBody().get("outcome"));

        // 执行层值 SUCCESS 不得出现在投影层（DEC-API-003 §2.3）→ 事件被拒 → DEAD
        String badEventId = UUID.randomUUID().toString();
        ResponseEntity<Map> bad = postEvent(
                runStatusBody(badEventId, runId, taskId, 40001, 3, "SUCCESS", null), tenant);
        assertEquals(HttpStatus.ACCEPTED, bad.getStatusCode());
        assertEquals("DEAD", bad.getBody().get("outcome"));

        try (Connection c = DriverManager.getConnection(URL)) {
            assertEquals("WAITING", queryString(c,
                    "SELECT status FROM platform_run_projection WHERE tenant_id = ? AND run_id = ?",
                    tenant, runId), "UNKNOWN 语义不得折叠为 FAILED");
            assertEquals("DEAD", queryString(c,
                    "SELECT status FROM platform_inbox WHERE tenant_id = ? AND message_id = ?",
                    tenant, UUID.fromString(badEventId)));
        }

        // 未知事件类型 → 保存并 DEAD（不静默丢弃）
        String unknownTypeId = UUID.randomUUID().toString();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("eventId", unknownTypeId);
        body.put("schemaVersion", "1.0");
        body.put("eventType", "SomeFutureEvent");
        body.put("payload", Map.of("x", 1));
        ResponseEntity<Map> unknownType = postEvent(body, tenant);
        assertEquals(HttpStatus.ACCEPTED, unknownType.getStatusCode());
        assertEquals("DEAD", unknownType.getBody().get("outcome"));
        try (Connection c = DriverManager.getConnection(URL)) {
            assertEquals("1", queryString(c,
                    "SELECT count(*)::text FROM platform_inbox WHERE tenant_id = ? AND message_id = ?",
                    tenant, UUID.fromString(unknownTypeId)));
        }
    }

    // ------------------------------------------------------------------ Usage 账本

    @Test
    void UsageMeasured入账按callId加attemptNo去重且UNKNOWN不记零() throws Exception {
        long tenant = 1130000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        long taskId = tenant + 10;
        long runId = tenant + 20;
        try (Connection c = DriverManager.getConnection(URL)) {
            seedRun(c, tenant, taskId, runId);
        }

        // 1) 合法 UsageMeasured → 入账
        String evt1 = UUID.randomUUID().toString();
        Map<String, Object> usageBody1 =
                usageBody(evt1, runId, taskId, "call-1", 1, "VERIFIED", 1200, 300, MANIFEST);
        ResponseEntity<Map> r1 = postEvent(usageBody1, tenant);
        assertEquals(HttpStatus.ACCEPTED, r1.getStatusCode(), "应 202: " + r1.getBody());
        assertEquals("PROCESSED", r1.getBody().get("outcome"));

        try (Connection c = DriverManager.getConnection(URL)) {
            assertEquals("1500.00000000", queryString(c,
                    "SELECT quantity::text FROM ai_usage_record WHERE tenant_id = ? AND call_id = ? AND attempt_no = 1",
                    tenant, "call-1"));
            assertEquals("VALIDATED", queryString(c,
                    "SELECT usage_status FROM ai_usage_record WHERE tenant_id = ? AND call_id = ? AND attempt_no = 1",
                    tenant, "call-1"));
            assertEquals("CHAT_COMPLETION", queryString(c,
                    "SELECT usage_type FROM ai_usage_record WHERE tenant_id = ? AND call_id = ? AND attempt_no = 1",
                    tenant, "call-1"));
            assertEquals("1", queryString(c,
                    "SELECT count(*)::text FROM ai_usage_record WHERE tenant_id = ?", tenant));
        }

        // 2) 同 eventId、同内容重投 → 幂等（已完结跳过），不重复入账
        ResponseEntity<Map> r1dup = postEvent(usageBody1, tenant);
        assertEquals(HttpStatus.ACCEPTED, r1dup.getStatusCode());
        assertEquals(false, r1dup.getBody().get("created"));
        assertEquals("PROCESSED", r1dup.getBody().get("outcome"));

        // 3) 新 eventId 但同 callId + attemptNo → 账本业务幂等键命中 → IGNORED（不重复入账）
        ResponseEntity<Map> r2 = postEvent(
                usageBody(UUID.randomUUID().toString(), runId, taskId, "call-1", 1, "VERIFIED", 1200, 300, MANIFEST),
                tenant);
        assertEquals(HttpStatus.ACCEPTED, r2.getStatusCode());
        assertEquals("IGNORED", r2.getBody().get("outcome"));
        try (Connection c = DriverManager.getConnection(URL)) {
            assertEquals("1", queryString(c,
                    "SELECT count(*)::text FROM ai_usage_record WHERE tenant_id = ? AND call_id = ?",
                    tenant, "call-1"));
        }

        // 4) 同 callId 不同 attemptNo → 分别入账（重试 attempt 不得丢弃）
        ResponseEntity<Map> r3 = postEvent(
                usageBody(UUID.randomUUID().toString(), runId, taskId, "call-1", 2, "VERIFIED", 900, 100, MANIFEST),
                tenant);
        assertEquals("PROCESSED", r3.getBody().get("outcome"));
        try (Connection c = DriverManager.getConnection(URL)) {
            assertEquals("2", queryString(c,
                    "SELECT count(*)::text FROM ai_usage_record WHERE tenant_id = ? AND call_id = ?",
                    tenant, "call-1"));
        }

        // 5) UNKNOWN → quantity=NULL、usage_status=CORRECTION_REQUIRED（不得记 0）
        ResponseEntity<Map> unknown = postEvent(
                usageBody(UUID.randomUUID().toString(), runId, taskId, "call-unknown", 1, "UNKNOWN", null, null, MANIFEST),
                tenant);
        assertEquals("PROCESSED", unknown.getBody().get("outcome"));
        try (Connection c = DriverManager.getConnection(URL)) {
            assertNull(queryString(c,
                    "SELECT quantity::text FROM ai_usage_record WHERE tenant_id = ? AND call_id = ?",
                    tenant, "call-unknown"), "UNKNOWN 不得写 0，quantity 应为 NULL");
            assertEquals("CORRECTION_REQUIRED", queryString(c,
                    "SELECT usage_status FROM ai_usage_record WHERE tenant_id = ? AND call_id = ?",
                    tenant, "call-unknown"));
        }

        // 6) manifestHash 不匹配 → 403 SEC_MANIFEST_HASH_MISMATCH，且不入账
        ResponseEntity<Map> mismatch = postEvent(
                usageBody(UUID.randomUUID().toString(), runId, taskId, "call-mismatch", 1, "VERIFIED", 10, 5, "d".repeat(64)),
                tenant);
        assertEquals(HttpStatus.FORBIDDEN, mismatch.getStatusCode());
        assertEquals("SEC_MANIFEST_HASH_MISMATCH", errorCode(mismatch));
        try (Connection c = DriverManager.getConnection(URL)) {
            assertEquals("0", queryString(c,
                    "SELECT count(*)::text FROM ai_usage_record WHERE tenant_id = ? AND call_id = ?",
                    tenant, "call-mismatch"));
        }
        assertNotNull(unknown.getBody());
        assertTrue(unknown.getBody().containsKey("eventId"));
    }
}