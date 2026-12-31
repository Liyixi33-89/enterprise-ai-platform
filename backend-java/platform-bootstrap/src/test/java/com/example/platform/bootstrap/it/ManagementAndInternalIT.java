package com.example.platform.bootstrap.it;

import com.example.platform.model.infrastructure.secret.AesGcmSecretDecryptor;
import com.example.platform.security.application.service.ServiceIdentityVerifier;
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
import java.time.Clock;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 真实 PG 端到端 IT：角色/用户管理、refresh 轮换、审批创建与策略、manifest 冻结、runtime-events、
 * secret-leases。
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
                "platform.security.jwt-secret=it-secret-key-0123456789abcdef0123456789abcdef",
                "platform.security.kek=AQIDBAUGBwgJCgsMDQ4PEBESExQVFhcYGRobHB0eHyA="
        })
class ManagementAndInternalIT {

    /** 租户 ID 序列（高位基准 + 进程内自增），避免多次运行/多次调用碰撞。 */
    private static final java.util.concurrent.atomic.AtomicLong TENANT_SEQ = new java.util.concurrent.atomic.AtomicLong(
            Math.abs(java.util.concurrent.ThreadLocalRandom.current().nextLong())
                    % 999_000L + 1);


    private static final String URL =
            "jdbc:postgresql://127.0.0.1:15437/platform_it_db?user=postgres";
    private static final String KEK = "AQIDBAUGBwgJCgsMDQ4PEBESExQVFhcYGRobHB0eHyA=";
    private static final String PASSWORD = "MgmtPass!2026";
    private static final BCryptPasswordHasher HASHER = new BCryptPasswordHasher();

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

    private static HttpEntity<Object> internal(Object body, long tenantId) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        h.set(ServiceIdentityVerifier.ASSERTION_HEADER, assertion(tenantId));
        return new HttpEntity<>(body, h);
    }

    private static HttpEntity<Object> internalBearer(Object body, long tenantId, String token) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        h.set(ServiceIdentityVerifier.ASSERTION_HEADER, assertion(tenantId));
        h.setBearerAuth(token);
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

    private String login(String username, String password) {
        ResponseEntity<Map> r = rest.postForEntity("/api/v1/auth/login",
                json(Map.of("username", username, "password", password)), Map.class);
        assertEquals(HttpStatus.OK, r.getStatusCode(), "登录应成功: " + r.getBody());
        return (String) ((Map<String, Object>) r.getBody().get("data")).get("accessToken");
    }

    /** 建租户 + 管理员用户（角色/用户/审批/策略所需全部权限码）。 */
    private static long seedTenantAdmin(long tenant) throws Exception {
        String hash = HASHER.hash(PASSWORD);
        try (Connection c = DriverManager.getConnection(URL)) {
            c.setAutoCommit(true);
            try (Statement st = c.createStatement()) {
                st.execute("INSERT INTO sys_tenant (id, code, name, contact_name, contact_email, "
                        + "tenant_type, default_timezone, created_by, status, policy_json) VALUES ("
                        + tenant + ", 'it-mgmt-" + tenant + "', 'IT Mgmt', 'IT', 'it@test.local', "
                        + "'ENTERPRISE', 'UTC', 0, 'ACTIVE', '{}'::jsonb)");
            }
            long admin = tenant + 1;
            long role = tenant + 2;
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO sys_user (id, username, display_name, email, password_hash, status) "
                            + "VALUES (?, ?, 'IT', ?, ?, 'ACTIVE')")) {
                ps.setLong(1, admin);
                ps.setString(2, "it_mgmt_admin_" + tenant);
                ps.setString(3, "it_mgmt_admin_" + tenant + "@test.local");
                ps.setString(4, hash);
                ps.executeUpdate();
            }
            try (Statement st = c.createStatement()) {
                st.execute("INSERT INTO sys_tenant_member (tenant_id, user_id, status) VALUES ("
                        + tenant + ", " + admin + ", 'ACTIVE')");
                st.execute("INSERT INTO sys_role (id, tenant_id, code, name, status) VALUES ("
                        + role + ", " + tenant + ", 'IT_MGMT_ADMIN_" + tenant + "', 'IT', 'ACTIVE')");
                st.execute("INSERT INTO sys_user_role (tenant_id, user_id, role_id) VALUES ("
                        + tenant + ", " + admin + ", " + role + ")");
                // 授权种子权限目录里需要的权限码到该角色（从 tenant_id=0 复制实例化）
                // 先把平台权限目录（tenant_id=0）实例化到本租户（角色授予要求权限码在租户目录内）
                st.execute("INSERT INTO sys_permission "
                        + "(tenant_id, code, name, action, resource_type, risk_level, description, status) "
                        + "SELECT " + tenant + ", code, name, action, resource_type, risk_level, description, status "
                        + "FROM sys_permission WHERE tenant_id = 0 "
                        + "ON CONFLICT (tenant_id, code) DO NOTHING");
                st.execute("INSERT INTO sys_role_permission (tenant_id, role_id, permission_id) "
                        + "SELECT " + tenant + ", " + role + ", p.id FROM sys_permission p "
                        + "WHERE p.tenant_id = " + tenant + " "
                        + "AND p.code IN ('role:view','role:create','role:grant','role:revoke',"
                        + "'user:view','user:create','tool:publish','tool:view','tool:approve') "
                        + "ON CONFLICT (tenant_id, role_id, permission_id) DO NOTHING");
            }
            return admin;
        }
    }

    private static void seedRun(Connection c, long tenant, long runId, long owner) throws Exception {
        try (Statement st = c.createStatement()) {
            st.execute("INSERT INTO platform_run (id, tenant_id, run_code, owner_user_id, run_type, "
                    + "target_id, target_version_id, manifest_id, manifest_hash, request_id, deadline_at) "
                    + "VALUES (" + runId + ", " + tenant + ", 'run-mgmt-" + runId + "', " + owner
                    + ", 'AGENT', 1, 1, 'mf-1', '" + "a".repeat(64) + "', 'req-mgmt-" + runId
                    + "', NOW() + interval '1 hour')");
        }
    }

    // ------------------------------------------------------------------ 角色 / 用户 API

    @Test
    void 角色与用户管理API全链路() throws Exception {
        long tenant = 970000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        long admin = seedTenantAdmin(tenant);
        String token = login("it_mgmt_admin_" + tenant, PASSWORD);

        // ---- 创建角色
        Map<String, Object> roleBody = new LinkedHashMap<>();
        roleBody.put("code", "DATA_ANALYST");
        roleBody.put("name", "数据分析员");
        roleBody.put("description", "IT");
        ResponseEntity<Map> createdRole = rest.exchange("/api/v1/roles", HttpMethod.POST,
                bearer(roleBody, token), Map.class);
        assertEquals(HttpStatus.CREATED, createdRole.getStatusCode(), "创建角色应 201: " + createdRole.getBody());
        String roleId = (String) ((Map<String, Object>) createdRole.getBody().get("data")).get("roleId");
        assertNotNull(roleId);

        // ---- 重复 code → 409
        ResponseEntity<Map> dupRole = rest.exchange("/api/v1/roles", HttpMethod.POST,
                bearer(roleBody, token), Map.class);
        assertEquals(HttpStatus.CONFLICT, dupRole.getStatusCode());
        assertEquals("COMMON_STATE_CONFLICT", errorCode(dupRole));

        // ---- 授予权限（目录内）
        ResponseEntity<Map> granted = rest.exchange("/api/v1/roles/" + roleId + "/permissions",
                HttpMethod.POST, bearer(Map.of("permissionCodes", List.of("agent:execute")), token),
                Map.class);
        assertEquals(HttpStatus.OK, granted.getStatusCode(), "授予权限应 200: " + granted.getBody());
        assertTrue(((List<?>) ((Map<String, Object>) granted.getBody().get("data"))
                .get("permissions")).contains("agent:execute"));

        // ---- 授予目录外权限 → 422
        ResponseEntity<Map> badGrant = rest.exchange("/api/v1/roles/" + roleId + "/permissions",
                HttpMethod.POST, bearer(Map.of("permissionCodes", List.of("nope:action")), token),
                Map.class);
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, badGrant.getStatusCode());
        assertEquals("COMMON_SCHEMA_INVALID", errorCode(badGrant));

        // ---- 角色列表含新建角色
        ResponseEntity<Map> roles = rest.exchange("/api/v1/roles?page=1&size=50", HttpMethod.GET,
                bearer(null, token), Map.class);
        assertEquals(HttpStatus.OK, roles.getStatusCode());
        assertTrue(((List<?>) ((Map<String, Object>) roles.getBody().get("data")).get("items")).stream()
                .anyMatch(i -> "DATA_ANALYST".equals(((Map<?, ?>) i).get("code"))));

        // ---- 创建用户并绑定角色
        Map<String, Object> userBody = new LinkedHashMap<>();
        userBody.put("username", "it_mgmt_bob_" + tenant);
        userBody.put("displayName", "Bob");
        userBody.put("email", "it_mgmt_bob_" + tenant + "@test.local");
        userBody.put("password", "BobPassw0rd!");
        userBody.put("roleCodes", List.of("DATA_ANALYST"));
        ResponseEntity<Map> createdUser = rest.exchange("/api/v1/users", HttpMethod.POST,
                bearer(userBody, token), Map.class);
        assertEquals(HttpStatus.CREATED, createdUser.getStatusCode(), "创建用户应 201: " + createdUser.getBody());
        Map<String, Object> userData = (Map<String, Object>) createdUser.getBody().get("data");
        String userId = (String) userData.get("userId");
        assertTrue(((List<?>) userData.get("roles")).contains("DATA_ANALYST"));

        // ---- 重复用户名 → 409
        ResponseEntity<Map> dupUser = rest.exchange("/api/v1/users", HttpMethod.POST,
                bearer(userBody, token), Map.class);
        assertEquals(HttpStatus.CONFLICT, dupUser.getStatusCode());
        assertEquals("COMMON_STATE_CONFLICT", errorCode(dupUser));

        // ---- 用户列表 & 详情
        ResponseEntity<Map> users = rest.exchange("/api/v1/users?page=1&size=50", HttpMethod.GET,
                bearer(null, token), Map.class);
        assertEquals(HttpStatus.OK, users.getStatusCode());
        assertTrue(((List<?>) ((Map<String, Object>) users.getBody().get("data")).get("items")).stream()
                .anyMatch(i -> userId.equals(((Map<?, ?>) i).get("userId"))));

        // ---- 新用户可用新密码登录（BCrypt 哈希落库验证）
        ResponseEntity<Map> newLogin = rest.postForEntity("/api/v1/auth/login",
                json(Map.of("username", "it_mgmt_bob_" + tenant, "password", "BobPassw0rd!")), Map.class);
        assertEquals(HttpStatus.OK, newLogin.getStatusCode(), "新用户应能登录: " + newLogin.getBody());

        try (Connection c = DriverManager.getConnection(URL)) {
            assertEquals("ACTIVE", queryString(c,
                    "SELECT status FROM sys_user WHERE id = ?", Long.parseLong(userId)));
            assertEquals("1", queryString(c,
                    "SELECT count(*)::text FROM sys_user_role WHERE tenant_id = ? AND user_id = ?",
                    tenant, Long.parseLong(userId)));
        }
    }

    // ------------------------------------------------------------------ refresh 轮换

    @Test
    void 登录签发RefreshToken并轮换与重放检测() throws Exception {
        long tenant = 980000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        seedTenantAdmin(tenant);

        ResponseEntity<Map> login = rest.postForEntity("/api/v1/auth/login",
                json(Map.of("username", "it_mgmt_admin_" + tenant, "password", PASSWORD)), Map.class);
        assertEquals(HttpStatus.OK, login.getStatusCode(), "登录应成功: " + login.getBody());
        Map<String, Object> data = (Map<String, Object>) login.getBody().get("data");
        String refreshToken = (String) data.get("refreshToken");
        assertNotNull(refreshToken);
        assertTrue(refreshToken.length() > 20, "应签发 refresh token");

        // ---- 刷新轮换成功
        ResponseEntity<Map> refreshed = rest.postForEntity("/api/v1/auth/refresh",
                json(Map.of("refreshToken", refreshToken)), Map.class);
        assertEquals(HttpStatus.OK, refreshed.getStatusCode(), "刷新应成功: " + refreshed.getBody());
        Map<String, Object> refreshedData = (Map<String, Object>) refreshed.getBody().get("data");
        String newRefresh = (String) refreshedData.get("refreshToken");
        assertNotNull(newRefresh);
        assertTrue(!refreshToken.equals(newRefresh), "应轮换出新 refresh token");
        assertNotNull(refreshedData.get("accessToken"));

        // ---- 重放旧 refresh token → 401（撤销整族 + 会话）
        ResponseEntity<Map> replay = rest.postForEntity("/api/v1/auth/refresh",
                json(Map.of("refreshToken", refreshToken)), Map.class);
        assertEquals(HttpStatus.UNAUTHORIZED, replay.getStatusCode(), "重放应 401");
        assertEquals("UNAUTHORIZED", errorCode(replay));

        // ---- 重放后会话已撤销 → 新 refresh token 也被撤销（401）
        ResponseEntity<Map> afterReplay = rest.postForEntity("/api/v1/auth/refresh",
                json(Map.of("refreshToken", newRefresh)), Map.class);
        assertEquals(HttpStatus.UNAUTHORIZED, afterReplay.getStatusCode(), "会话撤销后应 401");

        // ---- 空 token → 401
        ResponseEntity<Map> blank = rest.postForEntity("/api/v1/auth/refresh",
                json(Map.of("refreshToken", " ")), Map.class);
        assertTrue(blank.getStatusCode().is4xxClientError());
    }

    // ------------------------------------------------------------------ 审批策略 + 审批创建

    @Test
    void 审批策略与审批创建全链路() throws Exception {
        long tenant = 990000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        long admin = seedTenantAdmin(tenant);
        String token = login("it_mgmt_admin_" + tenant, PASSWORD);
        long runId = tenant + 100;
        try (Connection c = DriverManager.getConnection(URL)) {
            seedRun(c, tenant, runId, admin);
        }

        // ---- 创建审批策略（DRAFT，版本 1）
        Map<String, Object> policyBody = new LinkedHashMap<>();
        policyBody.put("policyCode", "HIGH_TOOL_APPROVAL");
        policyBody.put("policyName", "高风险工具审批策略");
        policyBody.put("riskLevel", "HIGH");
        policyBody.put("approvalMode", "SINGLE");
        policyBody.put("approvalConfigJson", "{}");
        ResponseEntity<Map> createdPolicy = rest.exchange("/api/v1/approval-policies",
                HttpMethod.POST, bearer(policyBody, token), Map.class);
        assertEquals(HttpStatus.CREATED, createdPolicy.getStatusCode(),
                "创建策略应 201: " + createdPolicy.getBody());
        Map<String, Object> policyData = (Map<String, Object>) createdPolicy.getBody().get("data");
        String policyId = (String) policyData.get("policyId");
        assertEquals(1, policyData.get("policyVersion"));
        assertEquals("DRAFT", policyData.get("status"));

        // ---- 发布策略
        ResponseEntity<Map> published = rest.exchange(
                "/api/v1/approval-policies/" + policyId + "/publish", HttpMethod.POST,
                bearer(null, token), Map.class);
        assertEquals(HttpStatus.OK, published.getStatusCode(), "发布应 200: " + published.getBody());
        assertEquals("PUBLISHED", ((Map<String, Object>) published.getBody().get("data")).get("status"));

        // ---- 再次创建同 policyCode → 版本 2
        ResponseEntity<Map> v2 = rest.exchange("/api/v1/approval-policies", HttpMethod.POST,
                bearer(policyBody, token), Map.class);
        assertEquals(HttpStatus.CREATED, v2.getStatusCode());
        assertEquals(2, ((Map<String, Object>) v2.getBody().get("data")).get("policyVersion"));

        // ---- 内部 API 创建审批（PENDING）
        String argsHash = "b".repeat(64);
        Map<String, Object> approvalBody = new LinkedHashMap<>();
        approvalBody.put("runId", String.valueOf(runId));
        approvalBody.put("requesterUserId", String.valueOf(admin));
        approvalBody.put("toolId", "50001");
        approvalBody.put("toolVersionId", "50002");
        approvalBody.put("policyId", policyId);
        approvalBody.put("actionCode", "tool.invoke");
        approvalBody.put("inputHash", argsHash);
        approvalBody.put("resourceScopeJson", "{}");
        approvalBody.put("requestSummaryJson", "{}");
        approvalBody.put("ttlSeconds", 600);
        ResponseEntity<Map> createdApproval = rest.exchange("/internal/v1/approvals",
                HttpMethod.POST, internal(approvalBody, tenant), Map.class);
        assertEquals(HttpStatus.CREATED, createdApproval.getStatusCode(),
                "创建审批应 201: " + createdApproval.getBody());
        Map<String, Object> approvalData = (Map<String, Object>) createdApproval.getBody();
        String approvalId = (String) approvalData.get("approvalId");
        assertEquals("PENDING", approvalData.get("status"));
        assertEquals(argsHash, approvalData.get("inputHash"));

        // ---- 用审批决策端点：管理员（发起人）自审批 → 403 APPROVAL_NOT_PERMITTED
        ResponseEntity<Map> selfDecision = rest.exchange(
                "/api/v1/approvals/" + approvalId + "/decision", HttpMethod.POST,
                bearer(Map.of("decision", "APPROVE"), token), Map.class);
        assertEquals(HttpStatus.FORBIDDEN, selfDecision.getStatusCode());
        assertEquals("APPROVAL_NOT_PERMITTED", errorCode(selfDecision));

        try (Connection c = DriverManager.getConnection(URL)) {
            assertEquals("PENDING", queryString(c,
                    "SELECT status FROM ai_approval WHERE tenant_id = ? AND id = ?",
                    tenant, Long.parseLong(approvalId)));
            assertEquals("PUBLISHED", queryString(c,
                    "SELECT status FROM ai_approval_policy WHERE tenant_id = ? AND id = ?",
                    tenant, Long.parseLong(policyId)));
        }
    }

    // ------------------------------------------------------------------ manifest / runtime-events / secret-leases

    @Test
    void manifest冻结与runtimeEvents幂等() throws Exception {
        long tenant = 1010000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        long admin = seedTenantAdmin(tenant);
        long runId = tenant + 100;
        String manifestHash = "c".repeat(64);
        try (Connection c = DriverManager.getConnection(URL)) {
            seedRun(c, tenant, runId, admin);
            try (Statement st = c.createStatement()) {
                st.execute("INSERT INTO ai_manifest (tenant_id, run_id, manifest_hash, schema_version, "
                        + "content, entry_type, entry_version_id, dependency_count, dependency_hash, "
                        + "deadline_at) VALUES (" + tenant + ", " + runId + ", '" + manifestHash
                        + "', '1.0', '{\"manifestSchemaVersion\":\"1.0\",\"identity\":{\"runId\":\""
                        + runId + "\"},\"agent\":{\"agentId\":\"1\"}}'::jsonb, 'AGENT', 500, 2, '"
                        + "d".repeat(64) + "', NOW() + interval '10 minutes')");
            }
        }

        // ---- GET manifest（服务身份）
        ResponseEntity<Map> manifest = rest.exchange(
                "/internal/v1/runs/" + runId + "/manifest", HttpMethod.GET,
                internal(null, tenant), Map.class);
        assertEquals(HttpStatus.OK, manifest.getStatusCode(), "manifest 应 200: " + manifest.getBody());
        assertEquals(manifestHash, manifest.getBody().get("manifestHash"));
        assertEquals("1.0", manifest.getBody().get("manifestSchemaVersion"));
        assertEquals("AGENT", manifest.getBody().get("entryType"));
        assertEquals(2, manifest.getBody().get("dependencyCount"));
        assertNotNull(manifest.getBody().get("identity"), "应带回冻结快照内容顶层字段");
        assertNotNull(manifest.getHeaders().getCacheControl());

        // ---- 不存在 run → 404
        ResponseEntity<Map> missing = rest.exchange(
                "/internal/v1/runs/" + (runId + 999) + "/manifest", HttpMethod.GET,
                internal(null, tenant), Map.class);
        assertEquals(HttpStatus.NOT_FOUND, missing.getStatusCode());

        // ---- runtime-events 幂等登记
        String eventId = UUID.randomUUID().toString();
        Map<String, Object> eventBody = new LinkedHashMap<>();
        eventBody.put("eventId", eventId);
        eventBody.put("schemaVersion", "1.0");
        eventBody.put("payload", Map.of("kind", "RUN_PROGRESS", "runId", String.valueOf(runId)));
        ResponseEntity<Map> first = rest.exchange("/internal/v1/runtime-events",
                HttpMethod.POST, internal(eventBody, tenant), Map.class);
        assertEquals(HttpStatus.ACCEPTED, first.getStatusCode(), "应 202: " + first.getBody());
        assertEquals(true, first.getBody().get("created"));

        ResponseEntity<Map> second = rest.exchange("/internal/v1/runtime-events",
                HttpMethod.POST, internal(eventBody, tenant), Map.class);
        assertEquals(HttpStatus.ACCEPTED, second.getStatusCode());
        assertEquals(false, second.getBody().get("created"), "重复登记应幂等（created=false）");

        try (Connection c = DriverManager.getConnection(URL)) {
            assertEquals("1", queryString(c,
                    "SELECT count(*)::text FROM platform_inbox WHERE message_id = ?",
                    UUID.fromString(eventId)));
        }
    }

    @Test
    void secretLeases签发与负例() throws Exception {
        long tenant = 1020000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        long admin = seedTenantAdmin(tenant);
        long runId = tenant + 100;
        long providerId = tenant + 200;
        long modelId = tenant + 300;
        long modelVersionId = tenant + 301;
        long apiKeyId = tenant + 400;
        String jti = "jti-it-" + tenant;
        try (Connection c = DriverManager.getConnection(URL)) {
            seedRun(c, tenant, runId, admin);
            try (Statement st = c.createStatement()) {
                // Provider / Model / ModelVersion / ApiKey（密钥用测试工具 AES-GCM 信封加密）
                st.execute("INSERT INTO ai_provider_config (id, tenant_id, code, name, provider_type, "
                        + "api_protocol, auth_type, status) VALUES (" + providerId + ", " + tenant + ", "
                        + "'openai', 'OpenAI', 'OPENAI_COMPATIBLE', 'OPENAI', 'API_KEY', 'ACTIVE')");
                st.execute("INSERT INTO ai_model_config (id, tenant_id, provider_id, code, name, "
                        + "model_code, model_type, status) VALUES (" + modelId + ", " + tenant + ", "
                        + providerId + ", 'gpt-4o', 'GPT-4o', 'gpt-4o', 'CHAT', 'ACTIVE')");
                st.execute("INSERT INTO ai_model_version (id, tenant_id, model_id, version, "
                        + "capabilities_json, profile_json, definition_hash, status, published_at) VALUES ("
                        + modelVersionId + ", " + tenant + ", " + modelId + ", 1, '{}'::jsonb, "
                        + "'{}'::jsonb, '" + "e".repeat(64) + "', 'PUBLISHED', NOW())");
            }
            AesGcmSecretDecryptor.Envelope env = AesGcmSecretDecryptor.encryptForTest(
                    KEK, tenant, providerId, apiKeyId, "CHAT", "sk-it-secret-value");
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO ai_api_key (id, tenant_id, provider_id, key_name, purpose, "
                            + "ciphertext, nonce, wrapped_dek, kek_version, encryption_algorithm, status) "
                            + "VALUES (?, ?, ?, 'it-key', 'CHAT', ?, ?, ?, 'kek-v1', 'AES-256-GCM', 'ACTIVE')")) {
                ps.setLong(1, apiKeyId);
                ps.setLong(2, tenant);
                ps.setLong(3, providerId);
                ps.setBytes(4, env.ciphertext());
                ps.setBytes(5, env.nonce());
                ps.setBytes(6, env.wrappedDek());
                ps.executeUpdate();
            }
            // 有效 Delegation 签发记录（jti 的 SHA-256）
            byte[] jtiHash = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(jti.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO auth_delegation_issuance (tenant_id, user_id, jti_hash, audience, "
                            + "run_id, manifest_hash, actions_json, resources_json, auth_epoch_snapshot, "
                            + "tenant_epoch_snapshot, issued_at, expires_at, status) VALUES (?, ?, ?, "
                            + "'python-ai-engine', ?, ?, '[]'::jsonb, '[]'::jsonb, 0, 0, NOW(), "
                            + "NOW() + interval '10 minutes', 'ACTIVE')")) {
                ps.setLong(1, tenant);
                ps.setLong(2, admin);
                ps.setBytes(3, jtiHash);
                ps.setLong(4, runId);
                ps.setString(5, "a".repeat(64));
                ps.executeUpdate();
            }
        }

        Map<String, Object> leaseBody = new LinkedHashMap<>();
        leaseBody.put("tenantId", String.valueOf(tenant));
        leaseBody.put("runId", String.valueOf(runId));
        leaseBody.put("providerId", String.valueOf(providerId));
        leaseBody.put("modelVersionId", String.valueOf(modelVersionId));
        leaseBody.put("purpose", "provider-auth");
        leaseBody.put("delegationJti", jti);
        leaseBody.put("requestId", "req-lease-" + tenant);
        leaseBody.put("requestedTtlSeconds", 300);

        // ---- 合法签发：返回解密后的 secretValue + no-store
        ResponseEntity<Map> lease = rest.exchange("/internal/v1/secret-leases",
                HttpMethod.POST, internal(leaseBody, tenant), Map.class);
        assertEquals(HttpStatus.OK, lease.getStatusCode(), "secret-leases 应 200: " + lease.getBody());
        assertEquals("sk-it-secret-value", lease.getBody().get("secretValue"));
        assertEquals("provider-auth", lease.getBody().get("purpose"));
        assertEquals(jti, lease.getBody().get("delegationJti"));
        assertNotNull(lease.getBody().get("jti"));
        assertNotNull(lease.getBody().get("leaseId"));
        assertTrue(lease.getHeaders().getFirst("Cache-Control").contains("no-store"),
                "响应必须 no-store");

        // ---- 无效 delegationJti → 403 DELEGATION_INVALID
        Map<String, Object> badJti = new LinkedHashMap<>(leaseBody);
        badJti.put("delegationJti", "jti-unknown");
        ResponseEntity<Map> invalidJti = rest.exchange("/internal/v1/secret-leases",
                HttpMethod.POST, internal(badJti, tenant), Map.class);
        assertEquals(HttpStatus.FORBIDDEN, invalidJti.getStatusCode());
        assertEquals("DELEGATION_INVALID", errorCode(invalidJti));

        // ---- 请求体 tenantId 与服务身份租户不一致 → 403 TENANT_CONTEXT_MISMATCH
        Map<String, Object> badTenant = new LinkedHashMap<>(leaseBody);
        badTenant.put("tenantId", String.valueOf(tenant + 1));
        ResponseEntity<Map> mismatch = rest.exchange("/internal/v1/secret-leases",
                HttpMethod.POST, internal(badTenant, tenant), Map.class);
        assertEquals(HttpStatus.FORBIDDEN, mismatch.getStatusCode());
        assertEquals("TENANT_CONTEXT_MISMATCH", errorCode(mismatch));

        // ---- Key 禁用后拒绝签发新租约 → 403
        try (Connection c = DriverManager.getConnection(URL);
             Statement st = c.createStatement()) {
            st.execute("UPDATE ai_api_key SET status = 'DISABLED' WHERE id = " + apiKeyId);
        }
        ResponseEntity<Map> disabledKey = rest.exchange("/internal/v1/secret-leases",
                HttpMethod.POST, internal(leaseBody, tenant), Map.class);
        assertEquals(HttpStatus.FORBIDDEN, disabledKey.getStatusCode());
        assertEquals("ACCESS_DENIED", errorCode(disabledKey));

        // 确认 secretValue 未写入审计/日志表（仅响应）——platform_inbox/ai_audit_log 无该明文
        try (Connection c = DriverManager.getConnection(URL)) {
            assertEquals("0", queryString(c,
                    "SELECT count(*)::text FROM ai_audit_log WHERE tenant_id = ? "
                            + "AND metadata_json::text LIKE '%sk-it-secret-value%'", tenant));
        }
    }
}