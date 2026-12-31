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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Prompt 配置管理端到端集成测试（M3.2）。
 *
 * <p>真实 PostgreSQL + 真实 HTTP + 真实 JWT + 真实 MyBatis。
 * 覆盖：创建 Prompt（DRAFT）→ 创建版本（模板+变量校验）→ 发布（Prompt→ACTIVE）
 * → 第二版 → 发布 → 回滚 → 停用；非法模板 422；未声明变量 422；重复 code 409；
 * 无权限 403；已发布版本不可原地修改（重复发布 409）。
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
class PromptConfigIT {

    private static final AtomicLong TENANT_SEQ = new java.util.concurrent.atomic.AtomicLong(
            Math.abs(java.util.concurrent.ThreadLocalRandom.current().nextLong())
                    % 999_000L + 1);
    private static final String URL =
            "jdbc:postgresql://127.0.0.1:15437/platform_it_db?user=postgres";
    private static final BCryptPasswordHasher HASHER = new BCryptPasswordHasher();
    private static final String PASSWORD = "PromptCfg!2026";

    private static final String TEMPLATE = "{\"schemaVersion\":1,\"messages\":["
            + "{\"role\":\"system\",\"content\":\"你是企业知识助手。\"},"
            + "{\"role\":\"user\",\"content\":\"问题：{{question}}\\n证据：{{evidence}}\"}]}";
    private static final String VARIABLES = "{\"type\":\"object\",\"additionalProperties\":false,"
            + "\"required\":[\"question\",\"evidence\"],\"properties\":{"
            + "\"question\":{\"type\":\"string\",\"minLength\":1,\"maxLength\":10000},"
            + "\"evidence\":{\"type\":\"string\",\"maxLength\":50000}}}";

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

    private static void seedTenantAdmin(long tenant, String... permissions) throws Exception {
        try (Connection c = DriverManager.getConnection(URL); var st = c.createStatement()) {
            st.execute("INSERT INTO sys_tenant (id, code, name, contact_name, contact_email, "
                    + "tenant_type, default_timezone, created_by, status, policy_json) VALUES ("
                    + tenant + ", 'it-prompt-" + tenant + "', 'IT Prompt', 'IT', 'it@test.local', "
                    + "'ENTERPRISE', 'UTC', 0, 'ACTIVE', '{}'::jsonb)");
        }
        long admin = tenant + 1;
        long role = tenant + 2;
        String hash = HASHER.hash(PASSWORD);
        String username = "it_prompt_admin_" + tenant;
        try (Connection c = DriverManager.getConnection(URL)) {
            insertUser(c, admin, username, hash);
            try (var st = c.createStatement()) {
                st.execute("INSERT INTO sys_tenant_member (tenant_id, user_id, status) VALUES ("
                        + tenant + ", " + admin + ", 'ACTIVE')");
                st.execute("INSERT INTO sys_role (id, tenant_id, code, name, status) VALUES ("
                        + role + ", " + tenant + ", 'IT_PROMPT_ADMIN_" + tenant + "', 'IT', 'ACTIVE')");
            }
            long permBase = tenant + 100;
            for (String permission : permissions) {
                long permId = permBase++;
                try (var st = c.createStatement()) {
                    st.execute("INSERT INTO sys_permission (id, tenant_id, code, name, action, "
                            + "resource_type, risk_level, status) VALUES (" + permId + ", " + tenant
                            + ", '" + permission + "', '" + permission + "', 'manage', 'prompt', "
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

    @Test
    void Prompt创建版本发布回滚停用全链路() throws Exception {
        long tenant = 970000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        seedTenantAdmin(tenant, "prompt:view", "prompt:create", "prompt:update",
                "prompt:publish", "prompt:rollback", "prompt:disable");
        String token = login("it_prompt_admin_" + tenant);

        // ---- 1) 创建 Prompt（DRAFT）
        Map<String, Object> createBody = new LinkedHashMap<>();
        createBody.put("code", "rag-qa");
        createBody.put("name", "RAG 问答模板");
        createBody.put("promptType", "RAG");
        createBody.put("description", "证据问答");
        ResponseEntity<Map> created = rest.exchange("/api/v1/prompts", HttpMethod.POST,
                bearer(createBody, token, null), Map.class);
        assertEquals(HttpStatus.CREATED, created.getStatusCode(), "创建 Prompt: " + created.getBody());
        Map<String, Object> promptData = (Map<String, Object>) created.getBody().get("data");
        String promptId = (String) promptData.get("promptId");
        assertEquals("DRAFT", promptData.get("status"));
        assertEquals(0, promptData.get("rowVersion"));
        assertNull(promptData.get("publishedVersionId"));

        // 重复 code → 409
        ResponseEntity<Map> dup = rest.exchange("/api/v1/prompts", HttpMethod.POST,
                bearer(createBody, token, null), Map.class);
        assertEquals(HttpStatus.CONFLICT, dup.getStatusCode());
        assertEquals("COMMON_STATE_CONFLICT", errorCode(dup));

        // ---- 2) 创建版本（模板 + 变量 Schema 校验）
        Map<String, Object> versionBody = new LinkedHashMap<>();
        versionBody.put("templateFormat", "CHAT_MESSAGES_JSON");
        versionBody.put("template", TEMPLATE);
        versionBody.put("variables", VARIABLES);
        versionBody.put("versionLabel", "v1");
        ResponseEntity<Map> v1Created = rest.exchange("/api/v1/prompts/" + promptId + "/versions",
                HttpMethod.POST, bearer(versionBody, token, null), Map.class);
        assertEquals(HttpStatus.CREATED, v1Created.getStatusCode(),
                "创建版本: " + v1Created.getBody());
        Map<String, Object> v1Data = (Map<String, Object>) v1Created.getBody().get("data");
        String v1Id = (String) v1Data.get("versionId");
        assertEquals(1, v1Data.get("version"));
        assertEquals("DRAFT", v1Data.get("status"));
        assertEquals(64, ((String) v1Data.get("definitionHash")).length());

        // 非法模板（消息为空）→ 422
        Map<String, Object> badVersion = new LinkedHashMap<>();
        badVersion.put("templateFormat", "CHAT_MESSAGES_JSON");
        badVersion.put("template", "{\"schemaVersion\":1,\"messages\":[]}");
        badVersion.put("variables", VARIABLES);
        ResponseEntity<Map> badResp = rest.exchange("/api/v1/prompts/" + promptId + "/versions",
                HttpMethod.POST, bearer(badVersion, token, null), Map.class);
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, badResp.getStatusCode(),
                "空消息应 422: " + badResp.getBody());
        assertEquals("COMMON_SCHEMA_INVALID", errorCode(badResp));

        // 未声明变量 → 422
        Map<String, Object> undeclaredBody = new LinkedHashMap<>();
        undeclaredBody.put("templateFormat", "CHAT_MESSAGES_JSON");
        undeclaredBody.put("template", "{\"schemaVersion\":1,\"messages\":["
                + "{\"role\":\"user\",\"content\":\"{{ghost}}\"}]}");
        undeclaredBody.put("variables", VARIABLES);
        ResponseEntity<Map> undeclaredResp = rest.exchange(
                "/api/v1/prompts/" + promptId + "/versions", HttpMethod.POST,
                bearer(undeclaredBody, token, null), Map.class);
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, undeclaredResp.getStatusCode());
        assertEquals("COMMON_SCHEMA_INVALID", errorCode(undeclaredResp));

        // 模板含密钥形态 → 422
        Map<String, Object> secretBody = new LinkedHashMap<>();
        secretBody.put("templateFormat", "CHAT_MESSAGES_JSON");
        secretBody.put("template", "{\"schemaVersion\":1,\"messages\":["
                + "{\"role\":\"user\",\"content\":\"sk-live-1234567890abcdef\"}]}");
        secretBody.put("variables", VARIABLES);
        ResponseEntity<Map> secretResp = rest.exchange(
                "/api/v1/prompts/" + promptId + "/versions", HttpMethod.POST,
                bearer(secretBody, token, null), Map.class);
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, secretResp.getStatusCode(),
                "含密钥应 422: " + secretResp.getBody());

        // ---- 3) 发布（缺 If-Match 428；成功 → Prompt ACTIVE + publishedVersionId）
        ResponseEntity<Map> noPre = rest.exchange(
                "/api/v1/prompts/" + promptId + "/versions/" + v1Id + "/publish",
                HttpMethod.POST, bearer(null, token, null), Map.class);
        assertEquals(HttpStatus.PRECONDITION_REQUIRED, noPre.getStatusCode());

        ResponseEntity<Map> published = rest.exchange(
                "/api/v1/prompts/" + promptId + "/versions/" + v1Id + "/publish",
                HttpMethod.POST, bearer(null, token, "\"0\""), Map.class);
        assertEquals(HttpStatus.OK, published.getStatusCode(), "发布: " + published.getBody());
        assertEquals("PUBLISHED",
                ((Map<String, Object>) published.getBody().get("data")).get("status"));

        ResponseEntity<Map> promptGet = rest.exchange("/api/v1/prompts/" + promptId,
                HttpMethod.GET, bearer(null, token, null), Map.class);
        Map<String, Object> promptAfter = (Map<String, Object>) promptGet.getBody().get("data");
        assertEquals("ACTIVE", promptAfter.get("status"));
        assertEquals(v1Id, promptAfter.get("publishedVersionId"));

        // 二次发布同版本 → 409
        ResponseEntity<Map> republish = rest.exchange(
                "/api/v1/prompts/" + promptId + "/versions/" + v1Id + "/publish",
                HttpMethod.POST, bearer(null, token, "\"1\""), Map.class);
        assertEquals(HttpStatus.CONFLICT, republish.getStatusCode());

        // ---- 4) 第二版（内容变化）→ 发布 → 回滚到 v1
        Map<String, Object> v2Body = new LinkedHashMap<>();
        v2Body.put("templateFormat", "CHAT_MESSAGES_JSON");
        v2Body.put("template", TEMPLATE.replace("你是企业知识助手", "你是资深知识助手"));
        v2Body.put("variables", VARIABLES);
        ResponseEntity<Map> v2Created = rest.exchange("/api/v1/prompts/" + promptId + "/versions",
                HttpMethod.POST, bearer(v2Body, token, null), Map.class);
        assertEquals(HttpStatus.CREATED, v2Created.getStatusCode(), "v2: " + v2Created.getBody());
        String v2Id = (String) ((Map<String, Object>) v2Created.getBody().get("data"))
                .get("versionId");
        ResponseEntity<Map> v2Published = rest.exchange(
                "/api/v1/prompts/" + promptId + "/versions/" + v2Id + "/publish",
                HttpMethod.POST, bearer(null, token, "\"0\""), Map.class);
        assertEquals(HttpStatus.OK, v2Published.getStatusCode(), "v2 发布: " + v2Published.getBody());

        ResponseEntity<Map> currentPrompt = rest.exchange("/api/v1/prompts/" + promptId,
                HttpMethod.GET, bearer(null, token, null), Map.class);
        long promptRowVersion = ((Number) ((Map<String, Object>) currentPrompt.getBody()
                .get("data")).get("rowVersion")).longValue();
        ResponseEntity<Map> rolledBack = rest.exchange(
                "/api/v1/prompts/" + promptId + "/rollback/" + v1Id, HttpMethod.POST,
                bearer(null, token, "\"" + promptRowVersion + "\""), Map.class);
        assertEquals(HttpStatus.OK, rolledBack.getStatusCode(), "回滚: " + rolledBack.getBody());
        assertEquals(v1Id, ((Map<String, Object>) rolledBack.getBody().get("data"))
                .get("publishedVersionId"));

        // ---- 5) 停用
        ResponseEntity<Map> currentPrompt2 = rest.exchange("/api/v1/prompts/" + promptId,
                HttpMethod.GET, bearer(null, token, null), Map.class);
        long rowVersion2 = ((Number) ((Map<String, Object>) currentPrompt2.getBody()
                .get("data")).get("rowVersion")).longValue();
        ResponseEntity<Map> disabled = rest.exchange("/api/v1/prompts/" + promptId + "/disable",
                HttpMethod.POST, bearer(null, token, "\"" + rowVersion2 + "\""), Map.class);
        assertEquals(HttpStatus.OK, disabled.getStatusCode(), "停用: " + disabled.getBody());
        assertEquals("DISABLED", ((Map<String, Object>) disabled.getBody().get("data"))
                .get("status"));

        // 版本列表：2 个版本（不可变、历史保留）
        ResponseEntity<Map> versions = rest.exchange("/api/v1/prompts/" + promptId + "/versions",
                HttpMethod.GET, bearer(null, token, null), Map.class);
        List<Map<String, Object>> items = (List<Map<String, Object>>) versions.getBody().get("data");
        assertEquals(2, items.size());
        assertNotNull(items.get(0).get("definitionHash"));
    }

    @Test
    void 无权限用户被拒403() throws Exception {
        long tenant = 971000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        seedTenantAdmin(tenant, "prompt:view");
        String token = login("it_prompt_admin_" + tenant);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", "x");
        body.put("name", "X");
        body.put("promptType", "RAG");
        ResponseEntity<Map> denied = rest.exchange("/api/v1/prompts", HttpMethod.POST,
                bearer(body, token, null), Map.class);
        assertEquals(HttpStatus.FORBIDDEN, denied.getStatusCode(), "缺 prompt:create 应 403");
    }
}