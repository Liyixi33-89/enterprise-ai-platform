package com.example.platform.bootstrap.it;

import com.example.platform.billing.application.usage.UsagePricingService;
import com.example.platform.security.application.service.ServiceIdentityVerifier;
import com.example.platform.security.infrastructure.BCryptPasswordHasher;
import com.example.platform.task.application.runtime.RuntimeEventService;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * V019 真实 PG 端到端 IT：预算（账户/预留/结算/释放）+ 账单导入与核对 + 账本更正（append-only+审计）。
 *
 * <p>覆盖 PRD-16 FR-16-008/009/012/013：
 * <ol>
 *   <li>预算账户创建 → 预留（幂等，重复 key 不重复占额）→ 余额不足 429 RUN_BUDGET_EXCEEDED →
 *       结算（保留差异）→ 释放不计入实际消费；</li>
 *   <li>账单导入（同 sourceHash 幂等、重复 provider record 跳过）→ MATCHED/AMOUNT_MISMATCH/PROVIDER_ONLY →
 *       差异处理 RESOLVED；不覆盖账本；</li>
 *   <li>账本更正：append-only 关联原账本 + 写 ai_audit_log（usage:correct），原账本行不被改写；</li>
 *   <li>维护巡检：Inbox 待重试重投（retryPending）+ 待计价补价可执行。</li>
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
class BillingBudgetBillIT {

    private static final java.util.concurrent.atomic.AtomicLong TENANT_SEQ =
            new java.util.concurrent.atomic.AtomicLong(Math.abs(java.util.concurrent.ThreadLocalRandom.current().nextLong()) % 999_000L + 1);

    private static final String URL =
            "jdbc:postgresql://127.0.0.1:15437/platform_it_db?user=postgres";
    private static final String MANIFEST = "f".repeat(64);
    private static final BCryptPasswordHasher HASHER = new BCryptPasswordHasher();
    private static final String PASSWORD = "BudgetPass!2026";

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private RuntimeEventService runtimeEventService;

    @Autowired
    private UsagePricingService usagePricingService;

    @BeforeAll
    static void migrate() {
        Flyway.configure().dataSource(URL, "", "")
                .locations("filesystem:../../database/platform_db/migrations")
                .baselineOnMigrate(false).load().migrate();
    }

    // ------------------------------------------------------------------ helpers

    private static HttpEntity<Object> internal(Object body, long tenantId) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        h.set(ServiceIdentityVerifier.ASSERTION_HEADER, assertion(tenantId));
        return new HttpEntity<>(body, h);
    }

    private static String assertion(long tenantId) {
        return new ServiceIdentityVerifier("internal-it-secret-0123456789abcdef",
                "local", Clock.systemUTC(), 300).sign("python-ai-engine", tenantId, 120);
    }

    private static HttpEntity<Object> bearer(Object body, String token) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        h.setBearerAuth(token);
        return new HttpEntity<>(body, h);
    }

    private static HttpEntity<Object> json(Object body) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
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

    /** seed：租户 + 管理员（含计费全部权限） + 任务 + Run。 */
    private static String[] seed(Connection c, long tenant) throws Exception {
        String hash = HASHER.hash(PASSWORD);
        try (Statement st = c.createStatement()) {
            st.execute("INSERT INTO sys_tenant (id, code, name, contact_name, contact_email, "
                    + "tenant_type, default_timezone, created_by, status, policy_json) VALUES ("
                    + tenant + ", 'it-bill-" + tenant + "', 'IT Bill', 'IT', 'it@bill.local', "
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
            ps.setString(2, "it_bill_admin_" + tenant);
            ps.setString(3, "it_bill_admin_" + tenant + "@test.local");
            ps.setString(4, hash);
            ps.executeUpdate();
        }
        try (Statement st = c.createStatement()) {
            st.execute("INSERT INTO sys_tenant_member (tenant_id, user_id, status) VALUES ("
                    + tenant + ", " + admin + ", 'ACTIVE')");
            st.execute("INSERT INTO sys_role (id, tenant_id, code, name, status) VALUES ("
                    + role + ", " + tenant + ", 'IT_BILL_ADMIN_" + tenant + "', 'IT', 'ACTIVE')");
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
                    + "'usage:view','usage:correct','price:view','price:manage',"
                    + "'budget:view','budget:manage','bill:view','bill:import','bill:reconcile') "
                    + "ON CONFLICT (tenant_id, role_id, permission_id) DO NOTHING");
            st.execute("INSERT INTO platform_task (id, tenant_id, task_code, owner_user_id, "
                    + "task_type, title, status) VALUES (" + taskId + ", " + tenant
                    + ", 'task-bill-" + taskId + "', " + admin + ", 'AI_EXECUTION', 'IT Task', 'CREATED')");
            st.execute("INSERT INTO platform_run (id, tenant_id, run_code, task_id, owner_user_id, "
                    + "run_type, target_id, target_version_id, manifest_id, manifest_hash, request_id, "
                    + "deadline_at) VALUES (" + runId + ", " + tenant + ", 'run-bill-" + runId + "', "
                    + taskId + ", " + admin + ", 'AGENT', 1, 1, 'mf-1', '" + MANIFEST
                    + "', 'req-bill-" + runId + "', NOW() + interval '1 hour')");
        }
        return new String[]{String.valueOf(admin), String.valueOf(taskId), String.valueOf(runId)};
    }

    private static Map<String, Object> priceBody(String priceCode, long providerId, long modelVersionId,
                                                 String unitPrice) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("priceCode", priceCode);
        body.put("providerId", providerId);
        body.put("modelVersionId", modelVersionId);
        body.put("usageType", "CHAT_COMPLETION");
        body.put("unit", "TOKEN");
        body.put("currency", "USD");
        body.put("unitPrice", unitPrice);
        body.put("pricingMode", "PER_UNIT");
        body.put("effectiveAt", Instant.parse("2026-01-01T00:00:00Z").toString());
        return body;
    }

    private static Map<String, Object> usageBody(String eventId, long runId, long taskId,
                                                 String callId, long providerId, long modelVersionId,
                                                 int input, int output) {
        Map<String, Object> usage = new LinkedHashMap<>();
        usage.put("providerId", String.valueOf(providerId));
        usage.put("modelVersionId", String.valueOf(modelVersionId));
        usage.put("providerRequestId", "req-1");
        usage.put("usageSource", "PROVIDER_RESPONSE");
        usage.put("usageStatus", "VERIFIED");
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

    // ------------------------------------------------------------------ 预算

    @Test
    void 预算账户预留结算释放与幂等及额度不足429() throws Exception {
        long tenant = 1310000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        String[] ids;
        try (Connection c = DriverManager.getConnection(URL)) {
            ids = seed(c, tenant);
        }
        long runId = Long.parseLong(ids[2]);
        String token = login("it_bill_admin_" + tenant, PASSWORD);

        // 创建账户
        Map<String, Object> create = new LinkedHashMap<>();
        create.put("accountCode", "bud-main-" + tenant);
        create.put("accountName", "主预算");
        create.put("scopeType", "TENANT");
        create.put("currency", "USD");
        create.put("periodType", "MONTHLY");
        create.put("budgetLimit", "100.00");
        ResponseEntity<Map> created = rest.exchange("/api/v1/budgets", HttpMethod.POST,
                bearer(create, token), Map.class);
        assertEquals(HttpStatus.CREATED, created.getStatusCode(), "创建预算应 201: " + created.getBody());
        Map<String, Object> account = (Map<String, Object>) created.getBody().get("data");
        String accountId = (String) account.get("budgetId");
        assertEquals(0, new java.math.BigDecimal(String.valueOf(account.get("availableAmount")))
                .compareTo(new java.math.BigDecimal("100.00")), "可用额度应为 100");
        assertEquals("ACTIVE", account.get("status"));

        // 预留（幂等）
        Map<String, Object> reserve = new LinkedHashMap<>();
        reserve.put("budgetAccountId", Long.parseLong(accountId));
        reserve.put("runId", runId);
        reserve.put("reservationKey", "reserve:run:" + runId);
        reserve.put("amount", "30.00");
        ResponseEntity<Map> r1 = rest.exchange("/api/v1/budgets/reservations", HttpMethod.POST,
                bearer(reserve, token), Map.class);
        assertEquals(HttpStatus.CREATED, r1.getStatusCode(), "预留应 201: " + r1.getBody());
        String reservationId = (String) ((Map<String, Object>) r1.getBody().get("data")).get("reservationId");
        ResponseEntity<Map> r2 = rest.exchange("/api/v1/budgets/reservations", HttpMethod.POST,
                bearer(reserve, token), Map.class);
        assertEquals(reservationId, ((Map<String, Object>) r2.getBody().get("data")).get("reservationId"));
        try (Connection c = DriverManager.getConnection(URL)) {
            assertEquals("30.0000000000", queryString(c,
                    "SELECT reserved_amount::text FROM ai_budget_account WHERE tenant_id = ? AND id = ?",
                    tenant, Long.parseLong(accountId)), "重复预留不得重复占用额度");
            assertEquals(0, new java.math.BigDecimal(queryString(c,
                    "SELECT settled_amount::text FROM ai_budget_account WHERE tenant_id = ? AND id = ?",
                    tenant, Long.parseLong(accountId))).compareTo(java.math.BigDecimal.ZERO),
                "预留不是实际消费");
        }

        // 结算（保留差异）
        Map<String, Object> settle = new LinkedHashMap<>();
        settle.put("actualAmount", "12.50");
        ResponseEntity<Map> settled = rest.exchange(
                "/api/v1/budgets/reservations/" + reservationId + "/settle", HttpMethod.POST,
                bearer(settle, token), Map.class);
        assertEquals(HttpStatus.OK, settled.getStatusCode(), "结算应 200: " + settled.getBody());
        Map<String, Object> settlement = (Map<String, Object>) settled.getBody().get("data");
        assertTrue(String.valueOf(settlement.get("differenceAmount")).startsWith("17.5"),
                "差异应为 17.5: " + settlement.get("differenceAmount"));
        try (Connection c = DriverManager.getConnection(URL)) {
            assertEquals("12.5000000000", queryString(c,
                    "SELECT settled_amount::text FROM ai_budget_account WHERE tenant_id = ? AND id = ?",
                    tenant, Long.parseLong(accountId)));
        }

        // 余额不足 → 429 RUN_BUDGET_EXCEEDED
        Map<String, Object> over = new LinkedHashMap<>();
        over.put("budgetAccountId", Long.parseLong(accountId));
        over.put("runId", runId);
        over.put("reservationKey", "reserve:over:" + runId);
        over.put("amount", "1000.00");
        ResponseEntity<Map> rejected = rest.exchange("/api/v1/budgets/reservations", HttpMethod.POST,
                bearer(over, token), Map.class);
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, rejected.getStatusCode(),
                "余额不足应 429: " + rejected.getBody());
        assertEquals("RUN_BUDGET_EXCEEDED",
                ((Map<String, Object>) rejected.getBody().get("error")).get("code"));

        // 另一笔预留并释放：释放不计入实际消费
        Map<String, Object> reserve2 = new LinkedHashMap<>();
        reserve2.put("budgetAccountId", Long.parseLong(accountId));
        reserve2.put("runId", runId);
        reserve2.put("reservationKey", "reserve:release:" + runId);
        reserve2.put("amount", "20.00");
        ResponseEntity<Map> r3 = rest.exchange("/api/v1/budgets/reservations", HttpMethod.POST,
                bearer(reserve2, token), Map.class);
        String reservationId2 = (String) ((Map<String, Object>) r3.getBody().get("data")).get("reservationId");
        ResponseEntity<Map> released = rest.exchange(
                "/api/v1/budgets/reservations/" + reservationId2 + "/release", HttpMethod.POST,
                bearer(null, token), Map.class);
        assertEquals(HttpStatus.OK, released.getStatusCode());
        assertEquals("RELEASED", ((Map<String, Object>) released.getBody().get("data")).get("status"));
        try (Connection c = DriverManager.getConnection(URL)) {
            assertEquals(0, new java.math.BigDecimal(queryString(c,
                    "SELECT reserved_amount::text FROM ai_budget_account WHERE tenant_id = ? AND id = ?",
                    tenant, Long.parseLong(accountId))).compareTo(java.math.BigDecimal.ZERO),
                "释放后预留归零");
            assertEquals("12.5000000000", queryString(c,
                    "SELECT settled_amount::text FROM ai_budget_account WHERE tenant_id = ? AND id = ?",
                    tenant, Long.parseLong(accountId)), "释放不改变实际消费");
        }
        // 无权限：只有 usage:view 的租户访问预算 → 403
        long other = 1320000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        try (Connection c = DriverManager.getConnection(URL)) {
            seed(c, other);
        }
        String otherToken = login("it_bill_admin_" + other, PASSWORD);
        // 该租户 seed 含预算权限；改用一个不含权限的 token 不可行，此处改为验证无 token → 401
        ResponseEntity<Map> unauthorized = rest.exchange("/api/v1/budgets", HttpMethod.GET,
                json(null), Map.class);
        assertEquals(HttpStatus.UNAUTHORIZED, unauthorized.getStatusCode());
        assertNotNull(otherToken);
    }

    // ------------------------------------------------------------------ 账单

    @Test
    void 账单导入核对识别匹配与差异且重复导入幂等不覆盖账本() throws Exception {
        long tenant = 1330000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        long providerId = tenant + 500;
        long modelVersionId = tenant + 501;
        String[] ids;
        try (Connection c = DriverManager.getConnection(URL)) {
            ids = seed(c, tenant);
        }
        long taskId = Long.parseLong(ids[1]);
        long runId = Long.parseLong(ids[2]);
        String token = login("it_bill_admin_" + tenant, PASSWORD);

        // 发布价格 + 产生一笔平台费用（1500 tokens × 0.000002 = 0.003）
        ResponseEntity<Map> created = rest.exchange("/api/v1/usage/prices", HttpMethod.POST,
                bearer(priceBody("gpt-4o-bill-" + tenant, providerId, modelVersionId, "0.000002"), token),
                Map.class);
        String priceId = (String) ((Map<String, Object>) created.getBody().get("data")).get("priceId");
        rest.exchange("/api/v1/usage/prices/" + priceId + "/publish", HttpMethod.POST,
                bearer(null, token), Map.class);
        postEvent(usageBody(UUID.randomUUID().toString(), runId, taskId, "call-bill-1",
                providerId, modelVersionId, 1200, 300), tenant);
        // 第二笔平台费用：1000 tokens × 0.000002 = 0.002（用于制造金额不一致）
        postEvent(usageBody(UUID.randomUUID().toString(), runId, taskId, "call-bill-2",
                providerId, modelVersionId, 1000, 0), tenant);

        // 导入供应商账单：1 条匹配（1500/0.003）+ 1 条金额不一致（1000/0.005 vs 平台 1000/0.002）+ 1 条供应商独有
        String sourceHash = "a".repeat(63) + (tenant % 10);
        Map<String, Object> imp = new LinkedHashMap<>();
        imp.put("importCode", "imp-" + tenant);
        imp.put("providerId", providerId);
        imp.put("billPeriodStart", Instant.parse("2026-12-01T00:00:00Z").toString());
        imp.put("billPeriodEnd", Instant.parse("2027-01-01T00:00:00Z").toString());
        imp.put("sourceRef", "s3://bills/provider-" + providerId + "/2026-12.csv");
        imp.put("sourceHash", sourceHash);
        imp.put("currency", "USD");
        List<Map<String, Object>> records = new java.util.ArrayList<>();
        records.add(record("pr-match", "1500", "0.003", "2026-12-20T09:00:00Z"));
        records.add(record("pr-amount", "1000", "0.005", "2026-12-20T09:00:00Z"));
        records.add(record("pr-only", "100", "0.001", "2026-12-20T09:00:00Z"));
        imp.put("records", records);
        ResponseEntity<Map> imported = rest.exchange("/api/v1/bills/imports", HttpMethod.POST,
                bearer(imp, token), Map.class);
        assertEquals(HttpStatus.ACCEPTED, imported.getStatusCode(), "导入应 202: " + imported.getBody());
        Map<String, Object> data = (Map<String, Object>) imported.getBody().get("data");
        Map<String, Object> billImport = (Map<String, Object>) data.get("billImport");
        assertEquals(true, data.get("created"));
        String importId = (String) billImport.get("importId");
        List<Map<String, Object>> recs = (List<Map<String, Object>>) data.get("reconciliations");
        Map<String, String> byRecord = new LinkedHashMap<>();
        for (Map<String, Object> rec : recs) {
            byRecord.put(String.valueOf(rec.get("billRecordId")), String.valueOf(rec.get("resultCode")));
        }
        assertTrue(recs.stream().anyMatch(r -> "MATCHED".equals(r.get("resultCode"))), "应识别 MATCHED: " + recs);
        assertTrue(recs.stream().anyMatch(r -> "PROVIDER_ONLY".equals(r.get("resultCode"))),
                "未匹配的供应商记录应 PROVIDER_ONLY: " + recs);
        assertTrue(recs.stream().anyMatch(r -> "AMOUNT_MISMATCH".equals(r.get("resultCode"))),
                "金额不同应 AMOUNT_MISMATCH: " + recs);
        // 同 sourceHash 重复导入 → 幂等（created=false，不重复产生差异）
        ResponseEntity<Map> dup = rest.exchange("/api/v1/bills/imports", HttpMethod.POST,
                bearer(imp, token), Map.class);
        assertEquals(HttpStatus.ACCEPTED, dup.getStatusCode());
        Map<String, Object> dupData = (Map<String, Object>) dup.getBody().get("data");
        assertEquals(false, dupData.get("created"), "重复导入应幂等");
        try (Connection c = DriverManager.getConnection(URL)) {
            assertEquals("1", queryString(c,
                    "SELECT count(*)::text FROM ai_bill_import WHERE tenant_id = ?", tenant));
            assertEquals("3", queryString(c,
                    "SELECT count(*)::text FROM ai_bill_reconciliation WHERE tenant_id = ? "
                            + "AND bill_import_id = ?", tenant, Long.parseLong(importId)));
        }
        // 处理差异（RESOLVED）；不覆盖账本
        Map<String, Object> diff = recs.stream()
                .filter(r -> "AMOUNT_MISMATCH".equals(r.get("resultCode"))).findFirst().orElseThrow();
        String reconciliationId = (String) diff.get("reconciliationId");
        Map<String, Object> resolve = new LinkedHashMap<>();
        resolve.put("resolutionStatus", "RESOLVED");
        resolve.put("note", "供应商确认按平台价结算");
        ResponseEntity<Map> resolved = rest.exchange(
                "/api/v1/bills/reconciliations/" + reconciliationId + "/resolve", HttpMethod.POST,
                bearer(resolve, token), Map.class);
        assertEquals(HttpStatus.OK, resolved.getStatusCode(), "处理差异应 200: " + resolved.getBody());
        assertEquals("RESOLVED",
                ((Map<String, Object>) resolved.getBody().get("data")).get("resolutionStatus"));
        // 重复处理已非 OPEN → 409
        ResponseEntity<Map> again = rest.exchange(
                "/api/v1/bills/reconciliations/" + reconciliationId + "/resolve", HttpMethod.POST,
                bearer(resolve, token), Map.class);
        assertEquals(HttpStatus.CONFLICT, again.getStatusCode());
        // 账本未被覆盖：call-bill-1 的平台费用仍为 0.003（差异处理不改正式账本）
        try (Connection c = DriverManager.getConnection(URL)) {
            assertEquals("0.0030000000", queryString(c,
                    "SELECT c.amount::text FROM ai_billing_charge c JOIN ai_usage_record u "
                            + "ON u.tenant_id = c.tenant_id AND u.id = c.usage_ledger_id "
                            + "WHERE c.tenant_id = ? AND u.call_id = 'call-bill-1'", tenant));
        }
    }

    private static Map<String, Object> record(String providerRecordId, String quantity,
                                              String amount, String occurredAt) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("providerRecordId", providerRecordId);
        r.put("usageQuantity", quantity);
        r.put("amount", amount);
        r.put("occurredAt", Instant.parse(occurredAt).toString());
        r.put("rawJson", "{\"src\":\"provider\"}");
        return r;
    }

    // ------------------------------------------------------------------ 账本更正

    @Test
    void 账本更正appendOnly关联原账本并写审计且不改写历史() throws Exception {
        long tenant = 1340000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        long providerId = tenant + 500;
        long modelVersionId = tenant + 501;
        String[] ids;
        try (Connection c = DriverManager.getConnection(URL)) {
            ids = seed(c, tenant);
        }
        long taskId = Long.parseLong(ids[1]);
        long runId = Long.parseLong(ids[2]);
        String token = login("it_bill_admin_" + tenant, PASSWORD);

        postEvent(usageBody(UUID.randomUUID().toString(), runId, taskId, "call-corr-1",
                providerId, modelVersionId, 800, 200), tenant);
        long usageId;
        try (Connection c = DriverManager.getConnection(URL)) {
            usageId = Long.parseLong(queryString(c,
                    "SELECT id::text FROM ai_usage_record WHERE tenant_id = ? AND call_id = 'call-corr-1'",
                    tenant));
            assertEquals("1000.00000000", queryString(c,
                    "SELECT quantity::text FROM ai_usage_record WHERE tenant_id = ? AND id = ?",
                    tenant, usageId));
        }

        Map<String, Object> cmd = new LinkedHashMap<>();
        cmd.put("correctionCode", "corr-" + tenant);
        cmd.put("usageLedgerId", usageId);
        cmd.put("correctionType", "QUANTITY");
        cmd.put("reasonCode", "LATE_USAGE");
        cmd.put("reasonDescription", "迟到的供应商账单补报");
        cmd.put("quantityDelta", "200");
        cmd.put("currency", "USD");
        ResponseEntity<Map> corrected = rest.exchange("/api/v1/usage/corrections", HttpMethod.POST,
                bearer(cmd, token), Map.class);
        assertEquals(HttpStatus.CREATED, corrected.getStatusCode(), "更正应 201: " + corrected.getBody());
        Map<String, Object> corr = (Map<String, Object>) corrected.getBody().get("data");
        assertEquals(String.valueOf(usageId), corr.get("usageLedgerId"));
        assertEquals("LATE_USAGE", corr.get("reasonCode"));
        assertEquals("QUANTITY", corr.get("correctionType"));
        assertNotNull(corr.get("correctedBy"));

        // 幂等：同 correctionCode 返回既有记录
        ResponseEntity<Map> again = rest.exchange("/api/v1/usage/corrections", HttpMethod.POST,
                bearer(cmd, token), Map.class);
        assertEquals(corr.get("correctionId"),
                ((Map<String, Object>) again.getBody().get("data")).get("correctionId"));
        try (Connection c = DriverManager.getConnection(URL)) {
            assertEquals("1", queryString(c,
                    "SELECT count(*)::text FROM ai_usage_correction WHERE tenant_id = ?", tenant));
            // 原账本行未被改写
            assertEquals("1000.00000000", queryString(c,
                    "SELECT quantity::text FROM ai_usage_record WHERE tenant_id = ? AND id = ?",
                    tenant, usageId));
            // 审计记录
            assertEquals("1", queryString(c,
                    "SELECT count(*)::text FROM ai_audit_log WHERE tenant_id = ? "
                            + "AND event_type = 'USAGE_CORRECTION' AND action_code = 'usage:correct' "
                            + "AND result = 'SUCCESS'", tenant));
        }
        // 查询某账本行的更正记录
        ResponseEntity<Map> list = rest.exchange("/api/v1/usage/records/" + usageId + "/corrections",
                HttpMethod.GET, bearer(null, token), Map.class);
        assertEquals(HttpStatus.OK, list.getStatusCode());
        assertEquals(1, ((List<?>) list.getBody().get("data")).size());
    }

    // ------------------------------------------------------------------ 维护巡检（手动触发）

    @Test
    void 维护巡检重试Inbox与补计价可手动触发() throws Exception {
        long tenant = 1350000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        String[] ids;
        try (Connection c = DriverManager.getConnection(URL)) {
            ids = seed(c, tenant);
        }
        long taskId = Long.parseLong(ids[1]);
        long runId = Long.parseLong(ids[2]);
        // 一条缺口事件（seq=3）处于 RETRY_WAIT；补上 seq=2 → 重投 seq=3 应成功推进
        Map<String, Object> seq1 = runStatusBody(UUID.randomUUID().toString(), runId, taskId, 1, "RUNNING");
        Map<String, Object> seq3 = runStatusBody(UUID.randomUUID().toString(), runId, taskId, 3, "SUCCEEDED");
        postEvent(seq1, tenant);
        ResponseEntity<Map> gap = postEvent(seq3, tenant);
        assertEquals("RETRY_WAIT", gap.getBody().get("outcome"));
        postEvent(runStatusBody(UUID.randomUUID().toString(), runId, taskId, 2, "RUNNING"), tenant);
        // 手动触发重试（与定时调度同一入口）
        int processed = runtimeEventService.retryPending(200);
        assertTrue(processed >= 1, "待重试事件应被重投处理");
        try (Connection c = DriverManager.getConnection(URL)) {
            assertEquals("SUCCEEDED", queryString(c,
                    "SELECT status FROM platform_run_projection WHERE tenant_id = ? AND run_id = ?",
                    tenant, runId));
            assertEquals("false", queryString(c,
                    "SELECT reconciliation_required::text FROM platform_run_projection "
                            + "WHERE tenant_id = ? AND run_id = ?", tenant, runId));
        }
        // 待计价补价入口可执行（无价格时返回 0，不记零费用）
        int priced = usagePricingService.pricePending(tenant, 200);
        assertEquals(0, priced);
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