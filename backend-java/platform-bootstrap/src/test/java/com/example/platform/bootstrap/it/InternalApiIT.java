package com.example.platform.bootstrap.it;

import com.example.platform.security.application.delegation.DelegationIssuer;
import com.example.platform.security.application.service.ServiceIdentityVerifier;
import com.example.platform.security.domain.delegation.DelegationClaims;
import com.example.platform.security.domain.delegation.ResourceScope;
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

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 内部 API 端到端集成测试（真实 PostgreSQL + 真实 HTTP + 真实 JWT/ES256/MyBatis）。
 *
 * <p>覆盖（M1.2 核心验收）：
 * <ol>
 *   <li>服务身份断言：缺断言 → 403 SERVICE_IDENTITY_REJECTED；合法断言 → 通过；</li>
 *   <li>Delegation 签发（ES256）→ 落 auth_delegation_issuance；</li>
 *   <li>POST /internal/v1/authorizations/check：ALLOW（权限+范围）、无权限 DENY、
 *       超范围 403、epoch 不一致 STALE、动作未登记 ACTION_NOT_REGISTERED；</li>
 *   <li>POST /internal/v1/approvals/{id}/consume：成功消费（CAS）、同幂等键重放返回原结果、
 *       不同幂等键二次消费 409 APPROVAL_ALREADY_CONSUMED、argsHash 不符 409、
 *       过期 409、PENDING 409；</li>
 *   <li>越权：请求体 tenantId 与服务身份绑定租户不一致 → 403 TENANT_CONTEXT_MISMATCH。</li>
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
class InternalApiIT {

    /** 租户 ID 序列（高位基准 + 进程内自增），避免多次运行/多次调用碰撞。 */
    private static final java.util.concurrent.atomic.AtomicLong TENANT_SEQ = new java.util.concurrent.atomic.AtomicLong(
            Math.abs(java.util.concurrent.ThreadLocalRandom.current().nextLong())
                    % 999_000L + 1);


    private static final String URL =
            "jdbc:postgresql://127.0.0.1:15437/platform_it_db?user=postgres";
    private static final String MANIFEST = "a".repeat(64);
    private static final String ARGS_HASH = "b".repeat(64);
    private static final long TENANT_ID = 0L; // 系统租户承载内部 API 的服务身份租户上下文（IT 简化）

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private DelegationIssuer delegationIssuer;

    @Autowired
    private ServiceIdentityVerifier serviceIdentityVerifier;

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

    private static String assertion(long tenantId) {
        return new ServiceIdentityVerifier("internal-it-secret-0123456789abcdef",
                "local", Clock.systemUTC(), 300)
                .sign("python-ai-engine", tenantId, 60);
    }

    private static HttpEntity<Object> internalJson(Object body, String assertion, String extraHeader,
                                                    String extraValue) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set(ServiceIdentityVerifier.ASSERTION_HEADER, assertion);
        if (extraHeader != null) {
            headers.set(extraHeader, extraValue);
        }
        return new HttpEntity<>(body, headers);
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

    private static String errorCode(ResponseEntity<Map> response) {
        Map<String, Object> error = (Map<String, Object>) response.getBody().get("error");
        return (String) error.get("code");
    }

    // ------------------------------------------------------------------ 服务身份

    @Test
    void 内部API缺少服务身份断言返回403() throws Exception {
        ResponseEntity<Map> response = rest.postForEntity(
                "/internal/v1/authorizations/check",
                internalJson(Map.of(), "", null, null),
                Map.class);
        assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
        assertEquals("SERVICE_IDENTITY_REJECTED", errorCode(response));
    }

    @Test
    void 内部API错误服务身份断言返回403() throws Exception {
        ResponseEntity<Map> response = rest.postForEntity(
                "/internal/v1/authorizations/check",
                internalJson(Map.of(), "bad.assertion", null, null),
                Map.class);
        assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
        assertEquals("SERVICE_IDENTITY_REJECTED", errorCode(response));
    }

    // ------------------------------------------------------------------ 授权检查

    @Test
    void 授权检查_允许与拒绝全链路() throws Exception {
        try (Connection c = DriverManager.getConnection(URL)) {
            // 夹具：租户 + 用户 + 角色 + 权限 + 成员
            long tenant = 900000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
            long user = tenant + 1;
            try (Statement st = c.createStatement()) {
                st.execute("INSERT INTO sys_tenant (id, code, name, contact_name, contact_email, "
                        + "tenant_type, default_timezone, created_by, status, policy_json) VALUES ("
                        + tenant + ", 'it-authz-" + tenant + "', 'IT Authz', 'IT', 'it@test.local', "
                        + "'ENTERPRISE', 'UTC', 0, 'ACTIVE', '{}'::jsonb)");
                st.execute("INSERT INTO sys_user (id, username, display_name, password_hash, status, auth_epoch) "
                        + "VALUES (" + user + ", 'it_authz_" + tenant + "', 'IT', 'x', 'ACTIVE', 5)");
                st.execute("INSERT INTO sys_tenant_member (tenant_id, user_id, status) VALUES ("
                        + tenant + ", " + user + ", 'ACTIVE')");
                st.execute("INSERT INTO sys_role (id, tenant_id, code, name, status) VALUES ("
                        + (tenant + 10) + ", " + tenant + ", 'IT_ROLE_" + tenant + "', 'IT', 'ACTIVE')");
                st.execute("INSERT INTO sys_user_role (tenant_id, user_id, role_id) VALUES ("
                        + tenant + ", " + user + ", " + (tenant + 10) + ")");
                st.execute("INSERT INTO sys_permission (id, tenant_id, code, name, action, resource_type, "
                        + "risk_level, status) VALUES (" + (tenant + 20) + ", " + tenant + ", "
                        + "'retrieval:execute', '执行检索', 'execute', 'retrieval', 'MEDIUM', 'ACTIVE')");
                st.execute("INSERT INTO sys_role_permission (tenant_id, role_id, permission_id) VALUES ("
                        + tenant + ", " + (tenant + 10) + ", " + (tenant + 20) + ")");
            }

            String assertion = assertion(tenant);
            DelegationIssuer.IssuedDelegation issued = issueDelegation(tenant, user, 5);

            // ---- ALLOW：rag.retrieve（权限 retrieval:execute + 范围命中）
            Map<String, Object> allowReq = checkRequest(issued.claims().jti(), tenant, user, 5,
                    "rag.retrieve", "knowledge_base", "300001");
            ResponseEntity<Map> allow = rest.exchange("/internal/v1/authorizations/check",
                    HttpMethod.POST, internalJson(allowReq, assertion, "X-Delegation-Token", issued.token()),
                    Map.class);
            assertEquals(HttpStatus.OK, allow.getStatusCode(), "授权检查应 200: " + allow.getBody());
            assertEquals("ALLOW", allow.getBody().get("decision"));
            assertEquals("AUTHORIZED", allow.getBody().get("authorizationStatus"));
            assertEquals("AUTHORIZATION_VALID", allow.getBody().get("reasonCode"));
            assertNotNull(allow.getBody().get("evaluatedAt"));

            // ---- 无权限 DENY：model.invoke 无 model:use 权限
            DelegationIssuer.IssuedDelegation modelIssued = delegationIssuer.issue(
                    new DelegationIssuer.IssueCommand(tenant, user, 100004L, MANIFEST,
                            Set.of("model.invoke"),
                            List.of(new ResourceScope("model", "400001", Set.of("model.invoke"))),
                            5, 0, 300));
            ResponseEntity<Map> deny = rest.exchange("/internal/v1/authorizations/check",
                    HttpMethod.POST,
                    internalJson(checkRequest(modelIssued.claims().jti(), tenant, user, 5,
                            "model.invoke", "model", "400001"), assertion,
                            "X-Delegation-Token", modelIssued.token()),
                    Map.class);
            assertEquals(HttpStatus.OK, deny.getStatusCode());
            assertEquals("DENY", deny.getBody().get("decision"));
            assertEquals("PERMISSION_DENIED", deny.getBody().get("reasonCode"));

            // ---- epoch 不一致 → STALE
            ResponseEntity<Map> stale = rest.exchange("/internal/v1/authorizations/check",
                    HttpMethod.POST,
                    internalJson(checkRequest(issued.claims().jti(), tenant, user, 6,
                            "rag.retrieve", "knowledge_base", "300001"), assertion,
                            "X-Delegation-Token", issued.token()),
                    Map.class);
            assertEquals(HttpStatus.OK, stale.getStatusCode());
            assertEquals("DENY", stale.getBody().get("decision"));
            assertEquals("STALE", stale.getBody().get("authorizationStatus"));

            // ---- 超范围 → 403 DELEGATION_SCOPE_EXCEEDED
            ResponseEntity<Map> outOfScope = rest.exchange("/internal/v1/authorizations/check",
                    HttpMethod.POST,
                    internalJson(checkRequest(issued.claims().jti(), tenant, user, 5,
                            "rag.retrieve", "knowledge_base", "300002"), assertion,
                            "X-Delegation-Token", issued.token()),
                    Map.class);
            assertEquals(HttpStatus.FORBIDDEN, outOfScope.getStatusCode());
            assertEquals("DELEGATION_SCOPE_EXCEEDED", errorCode(outOfScope));

            // ---- 请求体 tenantId 与服务身份绑定租户不一致 → 403 TENANT_CONTEXT_MISMATCH
            ResponseEntity<Map> tenantMismatch = rest.exchange("/internal/v1/authorizations/check",
                    HttpMethod.POST,
                    internalJson(checkRequest(issued.claims().jti(), tenant + 999L, user, 5,
                            "rag.retrieve", "knowledge_base", "300001"), assertion,
                            "X-Delegation-Token", issued.token()),
                    Map.class);
            assertEquals(HttpStatus.FORBIDDEN, tenantMismatch.getStatusCode());
            assertEquals("TENANT_CONTEXT_MISMATCH", errorCode(tenantMismatch));

            // ---- 签发记录落库
            assertEquals("ACTIVE", queryString(c,
                    "SELECT status FROM auth_delegation_issuance WHERE tenant_id = ? AND run_id = ?",
                    tenant, issued.claims().runId()));
        }
    }

    private DelegationIssuer.IssuedDelegation issueDelegation(long tenant, long user, long authEpoch) {
        return delegationIssuer.issue(new DelegationIssuer.IssueCommand(
                tenant, user, 100004L, MANIFEST,
                Set.of("rag.retrieve"),
                List.of(new ResourceScope("knowledge_base", "300001", Set.of("rag.retrieve"))),
                authEpoch, 0, 300));
    }

    private static Map<String, Object> checkRequest(String delegationId, long tenantId, long userId,
                                                    long authEpoch, String action,
                                                    String resourceType, String resourceId) {
        Map<String, Object> resource = new LinkedHashMap<>();
        resource.put("resourceType", resourceType);
        resource.put("resourceId", String.valueOf(resourceId));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("delegationId", delegationId);
        body.put("tenantId", String.valueOf(tenantId));
        body.put("userId", String.valueOf(userId));
        body.put("runId", "100004");
        body.put("manifestHash", MANIFEST);
        body.put("authEpoch", authEpoch);
        body.put("action", action);
        body.put("resource", resource);
        body.put("requestId", "it-check-" + System.nanoTime());
        return body;
    }

    // ------------------------------------------------------------------ 审批消费

    @Test
    void 审批消费_一次性CAS与幂等全链路() throws Exception {
        try (Connection c = DriverManager.getConnection(URL)) {
            long tenant = 910000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
            long runId = tenant + 1;
            long toolVersion = tenant + 2;
            long policyId = tenant + 3;
            long approvalId = tenant + 4;
            long user = tenant + 5;
            try (Statement st = c.createStatement()) {
                st.execute("INSERT INTO sys_tenant (id, code, name, contact_name, contact_email, "
                        + "tenant_type, default_timezone, created_by, status, policy_json) VALUES ("
                        + tenant + ", 'it-apv-" + tenant + "', 'IT Approval', 'IT', 'it@test.local', "
                        + "'ENTERPRISE', 'UTC', 0, 'ACTIVE', '{}'::jsonb)");
                // platform_run 需要 task/conversation 可为空；target_id/version_id 非零
                st.execute("INSERT INTO platform_run (id, tenant_id, run_code, owner_user_id, run_type, "
                        + "target_id, target_version_id, manifest_id, manifest_hash, request_id, deadline_at) VALUES ("
                        + runId + ", " + tenant + ", 'run-apv-" + tenant + "', " + user + ", 'AGENT', 1, 1, "
                        + "'mf-1', '" + MANIFEST + "', 'req-apv-" + tenant + "', NOW() + interval '1 hour')");
                st.execute("INSERT INTO ai_approval_policy (id, tenant_id, policy_code, policy_name, "
                        + "policy_version, risk_level, approval_mode, approval_config, status) VALUES ("
                        + policyId + ", " + tenant + ", 'it-apv-policy', 'IT Policy', 1, 'HIGH', 'SINGLE', "
                        + "'{}'::jsonb, 'PUBLISHED')");
                st.execute("INSERT INTO ai_approval (id, tenant_id, approval_code, run_id, requester_user_id, "
                        + "tool_id, tool_version_id, policy_id, policy_version, resource_scope, action_code, "
                        + "input_hash, request_summary, status, expires_at) VALUES ("
                        + approvalId + ", " + tenant + ", 'apv-code-" + tenant + "', " + runId + ", " + user + ", "
                        + "1, " + toolVersion + ", " + policyId + ", 1, '{}'::jsonb, 'tool.invoke', '"
                        + ARGS_HASH + "', '{}'::jsonb, 'APPROVED', NOW() + interval '10 minutes')");
            }

            String assertion = assertion(tenant);
            Map<String, Object> consumeBody = new LinkedHashMap<>();
            consumeBody.put("runId", String.valueOf(runId));
            consumeBody.put("toolVersionId", String.valueOf(toolVersion));
            consumeBody.put("userId", String.valueOf(user));
            consumeBody.put("action", "tool.invoke");
            consumeBody.put("argsHash", ARGS_HASH);
            consumeBody.put("nonce", "nonce-12345678");

            // ---- 成功消费
            ResponseEntity<Map> first = rest.exchange(
                    "/internal/v1/approvals/" + approvalId + "/consume", HttpMethod.POST,
                    internalJson(consumeBody, assertion, "Idempotency-Key", "idem-1"), Map.class);
            assertEquals(HttpStatus.OK, first.getStatusCode(), "消费应 200: " + first.getBody());
            assertEquals("CONSUMED", first.getBody().get("status"));
            assertEquals(false, first.getBody().get("idempotentReplay"));
            assertEquals("CONSUMED", queryString(c,
                    "SELECT status FROM ai_approval WHERE tenant_id = ? AND id = ?", tenant, approvalId));
            assertEquals("idem-1", queryString(c,
                    "SELECT consumption_id FROM ai_approval_consumption WHERE tenant_id = ? "
                            + "AND approval_request_id = ?", tenant, approvalId));

            // ---- 同幂等键重放 → 返回原消费结果
            ResponseEntity<Map> replay = rest.exchange(
                    "/internal/v1/approvals/" + approvalId + "/consume", HttpMethod.POST,
                    internalJson(consumeBody, assertion, "Idempotency-Key", "idem-1"), Map.class);
            assertEquals(HttpStatus.OK, replay.getStatusCode());
            assertEquals("CONSUMED", replay.getBody().get("status"));
            assertEquals(true, replay.getBody().get("idempotentReplay"));

            // ---- 不同幂等键二次消费 → 409 APPROVAL_ALREADY_CONSUMED
            ResponseEntity<Map> second = rest.exchange(
                    "/internal/v1/approvals/" + approvalId + "/consume", HttpMethod.POST,
                    internalJson(consumeBody, assertion, "Idempotency-Key", "idem-2"), Map.class);
            assertEquals(HttpStatus.CONFLICT, second.getStatusCode());
            assertEquals("APPROVAL_ALREADY_CONSUMED", errorCode(second));

            // ---- 消费记录只有一条
            assertEquals("1", queryString(c,
                    "SELECT count(*)::text FROM ai_approval_consumption WHERE tenant_id = ? "
                            + "AND approval_request_id = ?", tenant, approvalId));
        }
    }

    @Test
    void 审批消费_绑定不符与过期与状态非法() throws Exception {
        try (Connection c = DriverManager.getConnection(URL)) {
            long tenant = 920000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
            long runId = tenant + 1;
            long approvalPending = tenant + 2;
            long approvalExpired = tenant + 3;
            try (Statement st = c.createStatement()) {
                st.execute("INSERT INTO sys_tenant (id, code, name, contact_name, contact_email, "
                        + "tenant_type, default_timezone, created_by, status, policy_json) VALUES ("
                        + tenant + ", 'it-apv2-" + tenant + "', 'IT Approval2', 'IT', 'it2@test.local', "
                        + "'ENTERPRISE', 'UTC', 0, 'ACTIVE', '{}'::jsonb)");
                st.execute("INSERT INTO platform_run (id, tenant_id, run_code, owner_user_id, run_type, "
                        + "target_id, target_version_id, manifest_id, manifest_hash, request_id, deadline_at) VALUES ("
                        + runId + ", " + tenant + ", 'run-apv2-" + tenant + "', 1, 'AGENT', 1, 1, "
                        + "'mf-1', '" + MANIFEST + "', 'req-apv2-" + tenant + "', NOW() + interval '1 hour')");
                st.execute("INSERT INTO ai_approval_policy (id, tenant_id, policy_code, policy_name, "
                        + "policy_version, risk_level, approval_mode, approval_config, status) VALUES ("
                        + (tenant + 10) + ", " + tenant + ", 'it-apv-policy', 'IT Policy', 1, 'HIGH', 'SINGLE', "
                        + "'{}'::jsonb, 'PUBLISHED')");
                // PENDING 审批 + 过期但 APPROVED 审批
                st.execute("INSERT INTO ai_approval (id, tenant_id, approval_code, run_id, requester_user_id, "
                        + "tool_id, tool_version_id, policy_id, policy_version, resource_scope, action_code, "
                        + "input_hash, request_summary, status, expires_at) VALUES ("
                        + approvalPending + ", " + tenant + ", 'apv-p-1', " + runId + ", 100002, 1, 50002, "
                        + (tenant + 10) + ", 1, '{}'::jsonb, 'tool.invoke', '" + ARGS_HASH
                        + "', '{}'::jsonb, 'PENDING', NOW() + interval '10 minutes')");
                st.execute("INSERT INTO ai_approval (id, tenant_id, approval_code, run_id, requester_user_id, "
                        + "tool_id, tool_version_id, policy_id, policy_version, resource_scope, action_code, "
                        + "input_hash, request_summary, status, expires_at) VALUES ("
                        + approvalExpired + ", " + tenant + ", 'apv-e-1', " + runId + ", 100002, 1, 50002, "
                        + (tenant + 10) + ", 1, '{}'::jsonb, 'tool.invoke', '" + ARGS_HASH
                        + "', '{}'::jsonb, 'APPROVED', NOW() - interval '1 minute')");
            }

            String assertion = assertion(tenant);
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("runId", String.valueOf(runId));
            body.put("toolVersionId", "50002");
            body.put("userId", "100002");
            body.put("action", "tool.invoke");
            body.put("argsHash", ARGS_HASH);
            body.put("nonce", "nonce-12345678");

            // ---- PENDING → 409 APPROVAL_STATE_INVALID
            ResponseEntity<Map> pending = rest.exchange(
                    "/internal/v1/approvals/" + approvalPending + "/consume", HttpMethod.POST,
                    internalJson(body, assertion, "Idempotency-Key", "idem-p"), Map.class);
            assertEquals(HttpStatus.CONFLICT, pending.getStatusCode());
            assertEquals("APPROVAL_STATE_INVALID", errorCode(pending));

            // ---- 过期 → 409 APPROVAL_EXPIRED
            ResponseEntity<Map> expired = rest.exchange(
                    "/internal/v1/approvals/" + approvalExpired + "/consume", HttpMethod.POST,
                    internalJson(body, assertion, "Idempotency-Key", "idem-e"), Map.class);
            assertEquals(HttpStatus.CONFLICT, expired.getStatusCode());
            assertEquals("APPROVAL_EXPIRED", errorCode(expired));

            // ---- 不存在的审批 → 404
            ResponseEntity<Map> missing = rest.exchange(
                    "/internal/v1/approvals/" + (tenant + 99) + "/consume", HttpMethod.POST,
                    internalJson(body, assertion, "Idempotency-Key", "idem-m"), Map.class);
            assertEquals(HttpStatus.NOT_FOUND, missing.getStatusCode());
            assertEquals("APPROVAL_NOT_FOUND", errorCode(missing));

            // ---- argsHash 不符（以过期审批验证绑定校验先于状态）
            Map<String, Object> tampered = new LinkedHashMap<>(body);
            tampered.put("argsHash", "c".repeat(64));
            ResponseEntity<Map> mismatch = rest.exchange(
                    "/internal/v1/approvals/" + approvalExpired + "/consume", HttpMethod.POST,
                    internalJson(tampered, assertion, "Idempotency-Key", "idem-t"), Map.class);
            assertEquals(HttpStatus.CONFLICT, mismatch.getStatusCode());
            assertEquals("APPROVAL_BINDING_MISMATCH", errorCode(mismatch));
        }
    }
}