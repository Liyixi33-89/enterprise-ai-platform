package com.example.platform.bootstrap.it;

import com.example.platform.security.application.service.ServiceIdentityVerifier;
import com.example.platform.security.infrastructure.BCryptPasswordHasher;
import com.example.platform.task.application.projection.ProjectionReconciliationService;
import com.example.platform.task.domain.projection.ReconciliationFactSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M1.3 遗留补齐 真实 PG 端到端 IT：Usage 计价（价格版本 → 费用）+ 查询 API + 投影缺口对账。
 *
 * <p>覆盖：
 * <ol>
 *   <li>价格版本创建/发布（DRAFT→PUBLISHED CAS）→ UsageMeasured 入账后自动计价 → ai_billing_charge 金额/币种/快照；</li>
 *   <li>新价格版本不影响已入账历史费用（价格快照绑定）；缺价格不计价；UNKNOWN 不计价；</li>
 *   <li>GET /api/v1/usage/summary 需 usage:view（无权限 403）；有权限按币种返回 Decimal 字符串；</li>
 *   <li>投影缺口（reconciliation_required=true）→ 对账服务重放引擎事实 → 清空核验标记。</li>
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
class PricingAndReconciliationIT {

    private static final java.util.concurrent.atomic.AtomicLong TENANT_SEQ =
            new java.util.concurrent.atomic.AtomicLong(Math.abs(java.util.concurrent.ThreadLocalRandom.current().nextLong()) % 999_000L + 1);

    private static final String URL =
            "jdbc:postgresql://127.0.0.1:15437/platform_it_db?user=postgres";
    private static final String MANIFEST = "e".repeat(64);
    private static final BCryptPasswordHasher HASHER = new BCryptPasswordHasher();
    private static final String PASSWORD = "PricingPass!2026";

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private ProjectionReconciliationService reconciliationService;

    @Autowired
    private ReconciliationFactSource factSource;

    /** 对账事实来源：测试替身（真实 HTTP 客户端由 Python 侧测试覆盖）。 */
    @TestConfiguration
    static class StubFactSourceConfig {
        @Bean
        @Primary
        ReconciliationFactSource stubFactSource() {
            return new ReconciliationFactSource() {
                @Override
                public ReconciliationFacts fetch(long tenantId, long runId, Long afterEventSeq, int limit) {
                    return new ReconciliationFacts(
                            new ExecutionFact(40001L, runId, null, "SUCCESS", 3L, MANIFEST,
                                    null, null, null),
                            List.of(new EventFact("e2", 40001L, 2L, "ExecutionProgressed", "1.0",
                                            "{\"status\":\"RUNNING\"}", Instant.now()),
                                    new EventFact("e3", 40001L, 3L, "ExecutionSucceeded", "1.0",
                                            "{\"status\":\"SUCCEEDED\"}", Instant.now())),
                            null);
                }
            };
        }
    }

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

    private static HttpEntity<Object> bearer(Object body, String token) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        h.setBearerAuth(token);
        return new HttpEntity<>(body, h);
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

    private static HttpEntity<Object> json(Object body) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        return new HttpEntity<>(body, h);
    }

    /** seed：租户 + 管理员（含 usage:view） + 任务 + Run。 */
    private static String[] seed(Connection c, long tenant, boolean withUsageView) throws Exception {
        String hash = HASHER.hash(PASSWORD);
        try (Statement st = c.createStatement()) {
            st.execute("INSERT INTO sys_tenant (id, code, name, contact_name, contact_email, "
                    + "tenant_type, default_timezone, created_by, status, policy_json) VALUES ("
                    + tenant + ", 'it-price-" + tenant + "', 'IT Price', 'IT', 'it@test.local', "
                    + "'ENTERPRISE', 'UTC', 0, 'ACTIVE', '{}'::jsonb)");
        }
        long admin = tenant + 1;
        long role = tenant + 2;
        long taskId = tenant + 10;
        long runId = tenant + 20;
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO sys_user (id, username, display_name, email, password_hash, status) "
                        + "VALUES (?, ?, 'IT', ?, ?, 'ACTIVE')")) {
            ps.setLong(1, admin);
            ps.setString(2, "it_price_admin_" + tenant);
            ps.setString(3, "it_price_admin_" + tenant + "@test.local");
            ps.setString(4, hash);
            ps.executeUpdate();
        }
        try (Statement st = c.createStatement()) {
            st.execute("INSERT INTO sys_tenant_member (tenant_id, user_id, status) VALUES ("
                    + tenant + ", " + admin + ", 'ACTIVE')");
            st.execute("INSERT INTO sys_role (id, tenant_id, code, name, status) VALUES ("
                    + role + ", " + tenant + ", 'IT_PRICE_ADMIN_" + tenant + "', 'IT', 'ACTIVE')");
            st.execute("INSERT INTO sys_user_role (tenant_id, user_id, role_id) VALUES ("
                    + tenant + ", " + admin + ", " + role + ")");
            st.execute("INSERT INTO sys_permission "
                    + "(tenant_id, code, name, action, resource_type, risk_level, description, status) "
                    + "SELECT " + tenant + ", code, name, action, resource_type, risk_level, description, status "
                    + "FROM sys_permission WHERE tenant_id = 0 "
                    + "ON CONFLICT (tenant_id, code) DO NOTHING");
            String permList = withUsageView
                    ? "'usage:view','price:view','price:manage'"
                    : "'price:view'";
            st.execute("INSERT INTO sys_role_permission (tenant_id, role_id, permission_id) "
                    + "SELECT " + tenant + ", " + role + ", p.id FROM sys_permission p "
                    + "WHERE p.tenant_id = " + tenant + " AND p.code IN (" + permList + ") "
                    + "ON CONFLICT (tenant_id, role_id, permission_id) DO NOTHING");
            st.execute("INSERT INTO platform_task (id, tenant_id, task_code, owner_user_id, "
                    + "task_type, title, status) VALUES (" + taskId + ", " + tenant
                    + ", 'task-price-" + taskId + "', " + admin + ", 'AI_EXECUTION', 'IT Task', 'CREATED')");
            st.execute("INSERT INTO platform_run (id, tenant_id, run_code, task_id, owner_user_id, "
                    + "run_type, target_id, target_version_id, manifest_id, manifest_hash, request_id, "
                    + "deadline_at) VALUES (" + runId + ", " + tenant + ", 'run-price-" + runId + "', "
                    + taskId + ", " + admin + ", 'AGENT', 1, 1, 'mf-1', '" + MANIFEST
                    + "', 'req-price-" + runId + "', NOW() + interval '1 hour')");
        }
        return new String[]{String.valueOf(admin), String.valueOf(taskId), String.valueOf(runId)};
    }

    private static Map<String, Object> priceBody(String priceCode, long providerId, long modelVersionId,
                                                 String unitPrice, String unit, String currency) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("priceCode", priceCode);
        body.put("providerId", providerId);
        body.put("modelVersionId", modelVersionId);
        body.put("usageType", "CHAT_COMPLETION");
        body.put("unit", unit);
        body.put("currency", currency);
        body.put("unitPrice", unitPrice);
        body.put("pricingMode", "PER_UNIT");
        body.put("effectiveAt", Instant.parse("2026-01-01T00:00:00Z").toString());
        return body;
    }

    private static Map<String, Object> usageBody(String eventId, long runId, long taskId,
                                                 String callId, String providerId,
                                                 String modelVersionId, String status,
                                                 Integer input, Integer output) {
        Map<String, Object> usage = new LinkedHashMap<>();
        usage.put("providerId", providerId);
        usage.put("modelVersionId", modelVersionId);
        usage.put("providerRequestId", "req-1");
        usage.put("usageSource", "PROVIDER_RESPONSE");
        usage.put("usageStatus", status);
        usage.put("metricType", "CHAT_COMPLETION");
        usage.put("inputTokens", input);
        usage.put("outputTokens", output);
        usage.put("occurredAt", Instant.parse("2026-12-20T09:00:00Z").toString());
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("usageId", "usage-" + callId);
        payload.put("runId", String.valueOf(runId));
        payload.put("taskId", String.valueOf(taskId));
        payload.put("executionId", "40001");
        payload.put("manifestHash", MANIFEST);
        payload.put("callId", callId);
        payload.put("attemptNo", 1);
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

    // ------------------------------------------------------------------ 测试

    @Test
    void 价格版本发布后UsageMeasured入账即计价且新价格不影响历史费用() throws Exception {
        long tenant = 1210000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        long providerId = tenant + 500;
        long modelVersionId = tenant + 501;
        String[] ids = null;
        try (Connection c = DriverManager.getConnection(URL)) {
            ids = seed(c, tenant, true);
        }
        long taskId = Long.parseLong(ids[1]);
        long runId = Long.parseLong(ids[2]);
        String token = login("it_price_admin_" + tenant, PASSWORD);

        // 1) 创建价格版本（DRAFT，版本 1），发布
        ResponseEntity<Map> created = rest.exchange("/api/v1/usage/prices", HttpMethod.POST,
                bearer(priceBody("gpt-4o-input-" + tenant, providerId, modelVersionId,
                        "0.000002", "TOKEN", "USD"), token), Map.class);
        assertEquals(HttpStatus.CREATED, created.getStatusCode(), "创建价格应 201: " + created.getBody());
        Map<String, Object> priceData = (Map<String, Object>) created.getBody().get("data");
        String priceId = (String) priceData.get("priceId");
        assertEquals(1, priceData.get("version"));
        assertEquals("DRAFT", priceData.get("status"));

        ResponseEntity<Map> published = rest.exchange(
                "/api/v1/usage/prices/" + priceId + "/publish", HttpMethod.POST,
                bearer(null, token), Map.class);
        assertEquals(HttpStatus.OK, published.getStatusCode());
        assertEquals("PUBLISHED", ((Map<String, Object>) published.getBody().get("data")).get("status"));
        // 重复发布 → 409
        ResponseEntity<Map> republish = rest.exchange(
                "/api/v1/usage/prices/" + priceId + "/publish", HttpMethod.POST,
                bearer(null, token), Map.class);
        assertEquals(HttpStatus.CONFLICT, republish.getStatusCode());

        // 2) UsageMeasured → 入账 + 自动计价
        ResponseEntity<Map> r1 = postEvent(usageBody(UUID.randomUUID().toString(), runId, taskId,
                "call-price-1", String.valueOf(providerId), String.valueOf(modelVersionId),
                "VERIFIED", 1200, 300), tenant);
        assertEquals(HttpStatus.ACCEPTED, r1.getStatusCode(), "应 202: " + r1.getBody());
        assertEquals("PROCESSED", r1.getBody().get("outcome"));

        try (Connection c = DriverManager.getConnection(URL)) {
            assertEquals("0.0030000000", queryString(c,
                    "SELECT amount::text FROM ai_billing_charge WHERE tenant_id = ? "
                            + "AND charge_type = 'CHAT_COMPLETION' ORDER BY id DESC LIMIT 1", tenant),
                    "1500 tokens × 0.000002 = 0.003");
            assertEquals("USD", queryString(c,
                    "SELECT currency FROM ai_billing_charge WHERE tenant_id = ? ORDER BY id DESC LIMIT 1",
                    tenant));
            assertEquals(String.valueOf(Long.parseLong(priceId)), queryString(c,
                    "SELECT price_version_id::text FROM ai_billing_charge WHERE tenant_id = ? "
                            + "ORDER BY id DESC LIMIT 1", tenant));
            String snapshot = queryString(c,
                    "SELECT calculation_snapshot::text FROM ai_billing_charge WHERE tenant_id = ? "
                            + "ORDER BY id DESC LIMIT 1", tenant);
            assertTrue(snapshot.contains("\"priceVersion\"") && snapshot.replace(" ", "")
                    .contains("\"priceVersion\":1"), "快照应记录价格版本: " + snapshot);
        }

        // 3) 价格上涨（新版本 v2）——不影响历史费用（快照绑定）
        ResponseEntity<Map> v2 = rest.exchange("/api/v1/usage/prices", HttpMethod.POST,
                bearer(priceBody("gpt-4o-input-" + tenant, providerId, modelVersionId,
                        "0.000010", "TOKEN", "USD"), token), Map.class);
        assertEquals(HttpStatus.CREATED, v2.getStatusCode());
        assertEquals(2, ((Map<String, Object>) v2.getBody().get("data")).get("version"));
        String priceId2 = (String) ((Map<String, Object>) v2.getBody().get("data")).get("priceId");
        rest.exchange("/api/v1/usage/prices/" + priceId2 + "/publish", HttpMethod.POST,
                bearer(null, token), Map.class);

        // 新调用按新价格
        postEvent(usageBody(UUID.randomUUID().toString(), runId, taskId,
                "call-price-2", String.valueOf(providerId), String.valueOf(modelVersionId),
                "VERIFIED", 1000, 0), tenant);
        try (Connection c = DriverManager.getConnection(URL)) {
            // 历史费用不变
            assertEquals("0.0030000000", queryString(c,
                    "SELECT amount::text FROM ai_billing_charge WHERE tenant_id = ? "
                            + "AND charge_code LIKE 'charge-%-CHAT_COMPLETION' ORDER BY id ASC LIMIT 1", tenant));
            // 新费用按 v2：1000 × 0.000010 = 0.01
            assertEquals("0.0100000000", queryString(c,
                    "SELECT amount::text FROM ai_billing_charge WHERE tenant_id = ? "
                            + "AND price_version_id = ?", tenant, Long.parseLong(priceId2)));
        }

        // 4) UNKNOWN 用量不计价（不得记 0 元）
        postEvent(usageBody(UUID.randomUUID().toString(), runId, taskId,
                "call-price-unknown", String.valueOf(providerId), String.valueOf(modelVersionId),
                "UNKNOWN", null, null), tenant);
        try (Connection c = DriverManager.getConnection(URL)) {
            assertEquals("0", queryString(c,
                    "SELECT count(*)::text FROM ai_billing_charge c JOIN ai_usage_record u "
                            + "ON u.tenant_id = c.tenant_id AND u.id = c.usage_ledger_id "
                            + "JOIN ai_usage_record ur ON ur.tenant_id = u.tenant_id AND ur.id = u.id "
                            + "WHERE u.tenant_id = ? AND u.call_id = 'call-price-unknown'", tenant));
        }

        // 5) 缺价格（不同 modelVersion）不计价、不套用其他模型价格
        postEvent(usageBody(UUID.randomUUID().toString(), runId, taskId,
                "call-price-noprice", String.valueOf(providerId), String.valueOf(modelVersionId + 9),
                "VERIFIED", 100, 0), tenant);
        try (Connection c = DriverManager.getConnection(URL)) {
            assertEquals("0", queryString(c,
                    "SELECT count(*)::text FROM ai_billing_charge WHERE tenant_id = ? "
                            + "AND charge_type = 'CHAT_COMPLETION' AND usage_ledger_id IN ("
                            + "SELECT id FROM ai_usage_record WHERE tenant_id = ? "
                            + "AND call_id = 'call-price-noprice')", tenant, tenant));
        }
    }

    @Test
    void Usage查询API需权限且汇总按币种返回Decimal字符串() throws Exception {
        long tenant = 1220000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        long providerId = tenant + 500;
        long modelVersionId = tenant + 501;
        String[] ids;
        try (Connection c = DriverManager.getConnection(URL)) {
            ids = seed(c, tenant, true);
        }
        long taskId = Long.parseLong(ids[1]);
        long runId = Long.parseLong(ids[2]);
        String token = login("it_price_admin_" + tenant, PASSWORD);

        // 发布价格并产生一笔费用
        ResponseEntity<Map> created = rest.exchange("/api/v1/usage/prices", HttpMethod.POST,
                bearer(priceBody("gpt-4o-q-" + tenant, providerId, modelVersionId,
                        "0.000002", "TOKEN", "USD"), token), Map.class);
        String priceId = (String) ((Map<String, Object>) created.getBody().get("data")).get("priceId");
        rest.exchange("/api/v1/usage/prices/" + priceId + "/publish", HttpMethod.POST,
                bearer(null, token), Map.class);
        postEvent(usageBody(UUID.randomUUID().toString(), runId, taskId,
                "call-q-1", String.valueOf(providerId), String.valueOf(modelVersionId),
                "VERIFIED", 1200, 300), tenant);

        // 汇总
        ResponseEntity<Map> summary = rest.exchange("/api/v1/usage/summary", HttpMethod.GET,
                bearer(null, token), Map.class);
        assertEquals(HttpStatus.OK, summary.getStatusCode(), "summary 应 200: " + summary.getBody());
        Map<String, Object> data = (Map<String, Object>) summary.getBody().get("data");
        assertEquals("1", String.valueOf(data.get("totalCalls")));
        List<Map<String, Object>> costs = (List<Map<String, Object>>) data.get("costsByCurrency");
        assertEquals(1, costs.size());
        assertEquals("USD", costs.get(0).get("currency"));
        assertTrue(String.valueOf(costs.get(0).get("finalAmount")).startsWith("0.003"),
                "金额应为 Decimal 字符串: " + costs.get(0).get("finalAmount"));

        // 账本记录查询
        ResponseEntity<Map> records = rest.exchange("/api/v1/usage/records?page=1&size=10",
                HttpMethod.GET, bearer(null, token), Map.class);
        assertEquals(HttpStatus.OK, records.getStatusCode());
        List<Map<String, Object>> items =
                (List<Map<String, Object>>) ((Map<String, Object>) records.getBody().get("data")).get("items");
        assertTrue(items.stream().anyMatch(i -> "call-q-1".equals(i.get("callId"))));

        // 某 Run 明细
        ResponseEntity<Map> runRecords = rest.exchange("/api/v1/usage/runs/" + runId,
                HttpMethod.GET, bearer(null, token), Map.class);
        assertEquals(HttpStatus.OK, runRecords.getStatusCode());
        assertTrue(((List<?>) runRecords.getBody().get("data")).size() >= 1);

        // 无 usage:view 权限 → 403
        long otherTenant = 1230000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        try (Connection c = DriverManager.getConnection(URL)) {
            seed(c, otherTenant, false);
        }
        String noPermToken = login("it_price_admin_" + otherTenant, PASSWORD);
        ResponseEntity<Map> forbidden = rest.exchange("/api/v1/usage/summary", HttpMethod.GET,
                bearer(null, noPermToken), Map.class);
        assertEquals(HttpStatus.FORBIDDEN, forbidden.getStatusCode(), "无 usage:view 应 403");
    }

    @Test
    void 投影缺口核验后由对账服务重放事实并清空标记() throws Exception {
        long tenant = 1240000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        String[] ids;
        try (Connection c = DriverManager.getConnection(URL)) {
            ids = seed(c, tenant, true);
        }
        long taskId = Long.parseLong(ids[1]);
        long runId = Long.parseLong(ids[2]);

        // 1) seq=1 正常 → 2) seq=3 缺口 → reconciliation_required = true, pending_gap_sequence = 3
        postEvent(runStatusBody(UUID.randomUUID().toString(), runId, taskId, 1, "RUNNING"), tenant);
        postEvent(runStatusBody(UUID.randomUUID().toString(), runId, taskId, 3, "SUCCEEDED"), tenant);
        try (Connection c = DriverManager.getConnection(URL)) {
            assertEquals("true", queryString(c,
                    "SELECT reconciliation_required::text FROM platform_run_projection "
                            + "WHERE tenant_id = ? AND run_id = ?", tenant, runId));
        }

        // 3) 对账服务：查询权威事实（stub：seq 2 RUNNING、seq 3 SUCCEEDED）→ 重放 → 清空核验
        ProjectionReconciliationService.Report report =
                reconciliationService.reconcileTenant(tenant, 50);
        assertTrue(report.candidates() >= 1);
        assertTrue(report.reconciled() >= 1, "应至少对账成功 1 条");

        try (Connection c = DriverManager.getConnection(URL)) {
            assertEquals("false", queryString(c,
                    "SELECT reconciliation_required::text FROM platform_run_projection "
                            + "WHERE tenant_id = ? AND run_id = ?", tenant, runId));
            assertNull(queryString(c,
                    "SELECT pending_gap_sequence::text FROM platform_run_projection "
                            + "WHERE tenant_id = ? AND run_id = ?", tenant, runId),
                    "缺口补齐后应清空 pending_gap_sequence");
            assertEquals("SUCCEEDED", queryString(c,
                    "SELECT status FROM platform_run_projection WHERE tenant_id = ? AND run_id = ?",
                    tenant, runId));
            assertEquals("3", queryString(c,
                    "SELECT last_event_sequence::text FROM platform_run_projection "
                            + "WHERE tenant_id = ? AND run_id = ?", tenant, runId));
            assertEquals("SUCCEEDED", queryString(c,
                    "SELECT status FROM platform_task WHERE tenant_id = ? AND id = ?", tenant, taskId));
        }
        assertNotNull(factSource);
    }

    private static Map<String, Object> runStatusBody(String eventId, long runId, long taskId,
                                                      long seq, String status) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("runId", String.valueOf(runId));
        payload.put("taskId", String.valueOf(taskId));
        payload.put("executionId", "40001");
        payload.put("status", status);
        payload.put("eventSeq", seq);
        payload.put("occurredAt", Instant.now().toString());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("eventId", eventId);
        body.put("schemaVersion", "1.0");
        body.put("eventType", "RunStatusChanged");
        body.put("payload", payload);
        return body;
    }
}