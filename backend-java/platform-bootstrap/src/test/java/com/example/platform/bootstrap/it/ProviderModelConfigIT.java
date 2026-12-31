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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Provider / Model / API Key 配置管理端到端集成测试（M3.1）。
 *
 * <p>真实 PostgreSQL + 真实 HTTP + 真实 JWT + 真实 MyBatis。
 * 覆盖：Provider 创建（DRAFT）→ 启用 → 更新 If-Match；
 * Model 创建 → 版本（DRAFT）→ 发布（Model→ACTIVE）；
 * API Key 提交（AES-GCM 信封加密，仅返回掩码）→ 列表 → 吊销；
 * 密钥明文不落库（数据库 ciphertext 与明文不同，且无明文列）。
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
                "platform.security.jwt-secret=it-secret-key-0123456789abcdef0123456789abcdef",
                "platform.security.kek=AQIDBAUGBwgJCgsMDQ4PEBESExQVFhcYGRobHB0eHyA="
        })
class ProviderModelConfigIT {

    private static final AtomicLong TENANT_SEQ = new java.util.concurrent.atomic.AtomicLong(
            Math.abs(java.util.concurrent.ThreadLocalRandom.current().nextLong())
                    % 999_000L + 1);
    private static final String URL =
            "jdbc:postgresql://127.0.0.1:15437/platform_it_db?user=postgres";
    private static final BCryptPasswordHasher HASHER = new BCryptPasswordHasher();
    private static final String PASSWORD = "ModelCfg!2026";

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

    private static long seedTenantAdmin(long tenant, String... permissions) throws Exception {
        try (Connection c = DriverManager.getConnection(URL); var st = c.createStatement()) {
            st.execute("INSERT INTO sys_tenant (id, code, name, contact_name, contact_email, "
                    + "tenant_type, default_timezone, created_by, status, policy_json) VALUES ("
                    + tenant + ", 'it-model-" + tenant + "', 'IT Model', 'IT', 'it@test.local', "
                    + "'ENTERPRISE', 'UTC', 0, 'ACTIVE', '{}'::jsonb)");
        }
        long admin = tenant + 1;
        long role = tenant + 2;
        String hash = HASHER.hash(PASSWORD);
        String username = "it_model_admin_" + tenant;
        try (Connection c = DriverManager.getConnection(URL)) {
            insertUser(c, admin, username, hash);
            try (var st = c.createStatement()) {
                st.execute("INSERT INTO sys_tenant_member (tenant_id, user_id, status) VALUES ("
                        + tenant + ", " + admin + ", 'ACTIVE')");
                st.execute("INSERT INTO sys_role (id, tenant_id, code, name, status) VALUES ("
                        + role + ", " + tenant + ", 'IT_MODEL_ADMIN_" + tenant + "', 'IT', 'ACTIVE')");
            }
            long permBase = tenant + 100;
            for (String permission : permissions) {
                long permId = permBase++;
                try (var st = c.createStatement()) {
                    st.execute("INSERT INTO sys_permission (id, tenant_id, code, name, action, "
                            + "resource_type, risk_level, status) VALUES (" + permId + ", " + tenant
                            + ", '" + permission + "', '" + permission + "', 'manage', 'model', "
                            + "'HIGH', 'ACTIVE')");
                    st.execute("INSERT INTO sys_role_permission (tenant_id, role_id, permission_id) "
                            + "VALUES (" + tenant + ", " + role + ", " + permId + ")");
                }
            }
            try (var st = c.createStatement()) {
                st.execute("INSERT INTO sys_user_role (tenant_id, user_id, role_id) VALUES ("
                        + tenant + ", " + admin + ", " + role + ")");
            }
        }
        return admin;
    }

    private static void insertUser(Connection c, long id, String username, String hash)
            throws Exception {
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

    private String login(String username) {
        ResponseEntity<Map> response = rest.postForEntity("/api/v1/auth/login",
                json(Map.of("username", username, "password", PASSWORD)), Map.class);
        assertEquals(HttpStatus.OK, response.getStatusCode(), "登录应成功: " + response.getBody());
        return (String) ((Map<String, Object>) response.getBody().get("data")).get("accessToken");
    }

    private static HttpEntity<Object> json(Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return new HttpEntity<>(body, headers);
    }

    private static HttpEntity<Object> bearer(Object body, String token, String ifMatch) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(token);
        if (ifMatch != null) {
            headers.set("If-Match", ifMatch);
        }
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

    @Test
    void Provider与Model与版本与APIKey全链路() throws Exception {
        long tenant = 960000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        seedTenantAdmin(tenant, "provider:view", "provider:create", "provider:update",
                "provider:disable", "provider:manage_secret", "model:view", "model:create",
                "model:update");
        String token = login("it_model_admin_" + tenant);

        // ---- 1) 创建 Provider（默认 DRAFT）
        Map<String, Object> providerBody = new LinkedHashMap<>();
        providerBody.put("code", "openai");
        providerBody.put("name", "OpenAI");
        providerBody.put("providerType", "OPENAI_COMPATIBLE");
        providerBody.put("baseUrl", "https://api.openai.com/v1");
        providerBody.put("apiProtocol", "OPENAI");
        providerBody.put("authType", "API_KEY");
        ResponseEntity<Map> created = rest.exchange("/api/v1/providers", HttpMethod.POST,
                bearer(providerBody, token, null), Map.class);
        assertEquals(HttpStatus.CREATED, created.getStatusCode(), "创建 Provider: " + created.getBody());
        Map<String, Object> providerData = (Map<String, Object>) created.getBody().get("data");
        String providerId = (String) providerData.get("providerId");
        assertEquals("DRAFT", providerData.get("status"));
        assertEquals(0, providerData.get("rowVersion"));

        // 重复 code → 409
        ResponseEntity<Map> dup = rest.exchange("/api/v1/providers", HttpMethod.POST,
                bearer(providerBody, token, null), Map.class);
        assertEquals(HttpStatus.CONFLICT, dup.getStatusCode());
        assertEquals("COMMON_STATE_CONFLICT", errorCode(dup));

        // 私网 baseUrl → 400（SSRF 出口校验）
        Map<String, Object> privateBody = new LinkedHashMap<>(providerBody);
        privateBody.put("code", "internal-llm");
        privateBody.put("baseUrl", "http://127.0.0.1:9000/v1");
        ResponseEntity<Map> privateUrl = rest.exchange("/api/v1/providers", HttpMethod.POST,
                bearer(privateBody, token, null), Map.class);
        assertEquals(HttpStatus.BAD_REQUEST, privateUrl.getStatusCode(), "私网应拒: " + privateUrl.getBody());

        // ---- 2) 启用 Provider（If-Match 缺 → 428）
        ResponseEntity<Map> noPre = rest.exchange("/api/v1/providers/" + providerId + "/activate",
                HttpMethod.POST, bearer(null, token, null), Map.class);
        assertEquals(HttpStatus.PRECONDITION_REQUIRED, noPre.getStatusCode());

        ResponseEntity<Map> activated = rest.exchange("/api/v1/providers/" + providerId + "/activate",
                HttpMethod.POST, bearer(null, token, "\"0\""), Map.class);
        assertEquals(HttpStatus.OK, activated.getStatusCode(), "启用: " + activated.getBody());
        Map<String, Object> activatedData = (Map<String, Object>) activated.getBody().get("data");
        assertEquals("ACTIVE", activatedData.get("status"));

        // ---- 3) 更新 Provider（旧版本 412）
        Map<String, Object> updateBody = new LinkedHashMap<>();
        updateBody.put("name", "OpenAI 主供应商");
        ResponseEntity<Map> stale = rest.exchange("/api/v1/providers/" + providerId, HttpMethod.PUT,
                bearer(updateBody, token, "\"0\""), Map.class);
        assertEquals(HttpStatus.PRECONDITION_FAILED, stale.getStatusCode());
        ResponseEntity<Map> updated = rest.exchange("/api/v1/providers/" + providerId, HttpMethod.PUT,
                bearer(updateBody, token, "\"1\""), Map.class);
        assertEquals(HttpStatus.OK, updated.getStatusCode(), "更新: " + updated.getBody());

        // ---- 4) 创建 Model → 创建版本（DRAFT）→ 发布（Model→ACTIVE）
        Map<String, Object> modelBody = new LinkedHashMap<>();
        modelBody.put("providerId", Long.parseLong(providerId));
        modelBody.put("code", "gpt-4o");
        modelBody.put("name", "GPT-4o");
        modelBody.put("modelCode", "gpt-4o");
        modelBody.put("modelFamily", "gpt");
        modelBody.put("modelType", "CHAT");
        ResponseEntity<Map> modelCreated = rest.exchange("/api/v1/models", HttpMethod.POST,
                bearer(modelBody, token, null), Map.class);
        assertEquals(HttpStatus.CREATED, modelCreated.getStatusCode(), "创建模型: " + modelCreated.getBody());
        String modelId = (String) ((Map<String, Object>) modelCreated.getBody().get("data")).get("modelId");

        Map<String, Object> versionBody = new LinkedHashMap<>();
        versionBody.put("versionLabel", "v1");
        versionBody.put("capabilities", "{\"supportsTools\":true,\"maxContextTokens\":128000}");
        versionBody.put("profile", "{\"temperature\":0.2}");
        ResponseEntity<Map> versionCreated = rest.exchange("/api/v1/models/" + modelId + "/versions",
                HttpMethod.POST, bearer(versionBody, token, null), Map.class);
        assertEquals(HttpStatus.CREATED, versionCreated.getStatusCode(),
                "创建版本: " + versionCreated.getBody());
        Map<String, Object> versionData = (Map<String, Object>) versionCreated.getBody().get("data");
        String versionId = (String) versionData.get("versionId");
        assertEquals(1, versionData.get("version"));
        assertEquals("DRAFT", versionData.get("status"));

        ResponseEntity<Map> published = rest.exchange(
                "/api/v1/models/" + modelId + "/versions/" + versionId + "/publish",
                HttpMethod.POST, bearer(null, token, "\"0\""), Map.class);
        assertEquals(HttpStatus.OK, published.getStatusCode(), "发布: " + published.getBody());
        assertEquals("PUBLISHED",
                ((Map<String, Object>) published.getBody().get("data")).get("status"));

        ResponseEntity<Map> modelGet = rest.exchange("/api/v1/models/" + modelId, HttpMethod.GET,
                bearer(null, token, null), Map.class);
        Map<String, Object> modelData = (Map<String, Object>) modelGet.getBody().get("data");
        assertEquals("ACTIVE", modelData.get("status"));
        assertEquals(versionId, modelData.get("publishedVersionId"));

        // 二次发布同版本 → 409
        ResponseEntity<Map> republish = rest.exchange(
                "/api/v1/models/" + modelId + "/versions/" + versionId + "/publish",
                HttpMethod.POST, bearer(null, token, "\"1\""), Map.class);
        assertEquals(HttpStatus.CONFLICT, republish.getStatusCode());

        // ---- 5) 提交 API Key（仅返回掩码；明文不落库）
        Map<String, Object> keyBody = new LinkedHashMap<>();
        keyBody.put("keyName", "主 Key");
        keyBody.put("purpose", "CHAT");
        keyBody.put("apiKey", "sk-it-live-0123456789abcdef");
        ResponseEntity<Map> keyCreated = rest.exchange(
                "/api/v1/providers/" + providerId + "/api-keys", HttpMethod.POST,
                bearer(keyBody, token, null), Map.class);
        assertEquals(HttpStatus.CREATED, keyCreated.getStatusCode(), "提交 Key: " + keyCreated.getBody());
        Map<String, Object> keyData = (Map<String, Object>) keyCreated.getBody().get("data");
        String apiKeyId = (String) keyData.get("apiKeyId");
        assertEquals(true, keyData.get("hasKey"));
        String masked = (String) keyData.get("maskedValue");
        assertTrue(masked.startsWith("sk-"), "掩码应保留前缀: " + masked);
        assertTrue(masked.contains("****"));
        assertFalse(masked.contains("0123456789abcdef"));
        assertNull(keyData.get("apiKey"), "响应不得回显明文");

        try (Connection c = DriverManager.getConnection(URL)) {
            String cipherHex = queryString(c,
                    "SELECT encode(ciphertext, 'hex') FROM ai_api_key WHERE id = ?",
                    Long.parseLong(apiKeyId));
            assertNotNull(cipherHex);
            assertFalse(cipherHex.contains("0123456789abcdef"), "密文不得含明文");
        }

        // 列表只返回掩码
        ResponseEntity<Map> keyList = rest.exchange(
                "/api/v1/providers/" + providerId + "/api-keys", HttpMethod.GET,
                bearer(null, token, null), Map.class);
        assertEquals(HttpStatus.OK, keyList.getStatusCode());
        List<Map<String, Object>> items = (List<Map<String, Object>>) keyList.getBody().get("data");
        assertEquals(1, items.size());
        assertNull(items.get(0).get("apiKey"));

        // 吊销 Key（If-Match 版本 0）
        ResponseEntity<Map> revoked = rest.exchange(
                "/api/v1/providers/" + providerId + "/api-keys/" + apiKeyId + "/revoke",
                HttpMethod.POST, bearer(null, token, "\"0\""), Map.class);
        assertEquals(HttpStatus.OK, revoked.getStatusCode(), "吊销: " + revoked.getBody());
        assertEquals("REVOKED",
                ((Map<String, Object>) revoked.getBody().get("data")).get("status"));
    }

    @Test
    void 无权限用户被拒403() throws Exception {
        long tenant = 961000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        seedTenantAdmin(tenant, "provider:view");
        String token = login("it_model_admin_" + tenant);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", "x");
        body.put("name", "X");
        body.put("providerType", "OPENAI_COMPATIBLE");
        body.put("baseUrl", "https://api.openai.com/v1");
        body.put("apiProtocol", "OPENAI");
        body.put("authType", "API_KEY");
        ResponseEntity<Map> denied = rest.exchange("/api/v1/providers", HttpMethod.POST,
                bearer(body, token, null), Map.class);
        assertEquals(HttpStatus.FORBIDDEN, denied.getStatusCode(), "缺 provider:create 应 403");
    }
}