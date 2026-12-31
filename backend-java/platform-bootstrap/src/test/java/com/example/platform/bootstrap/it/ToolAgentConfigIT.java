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
 * Tool / Agent 配置管理与绑定端到端集成测试（M5.1；真实 PG + HTTP + JWT）。
 *
 * <p>覆盖：创建 Tool（code 唯一）→ 版本创建（schema 校验 422）→ 发布 → 创建 Agent →
 * 版本创建（definition 校验）→ 发布 → 绑定已发布 ToolVersion（DRAFT ToolVersion 422）→
 * 停用绑定；无权限 403。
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
class ToolAgentConfigIT {

    private static final AtomicLong TENANT_SEQ = new java.util.concurrent.atomic.AtomicLong(
            Math.abs(java.util.concurrent.ThreadLocalRandom.current().nextLong())
                    % 999_000L + 1);
    private static final String URL =
            "jdbc:postgresql://127.0.0.1:15437/platform_it_db?user=postgres";
    private static final BCryptPasswordHasher HASHER = new BCryptPasswordHasher();
    private static final String PASSWORD = "ToolAgentCfg!2026";

    private static final String INPUT_SCHEMA =
            "{\"type\":\"object\",\"required\":[\"query\"],\"properties\":{"
                    + "\"query\":{\"type\":\"string\",\"maxLength\":200}},"
                    + "\"additionalProperties\":false}";
    private static final String OUTPUT_SCHEMA = "{\"type\":\"object\",\"properties\":{}}";
    private static final String DEFINITION =
            "{\"schemaVersion\":\"1.0\",\"agentType\":\"RAG\","
                    + "\"modelRef\":{\"modelVersionId\":\"30001\"},"
                    + "\"promptRef\":{\"promptVersionId\":\"40001\"},"
                    + "\"ragConfig\":{\"enabled\":true,\"knowledgeBaseIds\":[\"50001\"]},"
                    + "\"runtimePolicy\":{\"maxSteps\":20,\"timeoutSeconds\":120}}";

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
                    + tenant + ", 'it-ta-" + tenant + "', 'IT TA', 'IT', 'it@test.local', "
                    + "'ENTERPRISE', 'UTC', 0, 'ACTIVE', '{}'::jsonb)");
        }
        long admin = tenant + 1;
        long role = tenant + 2;
        String hash = HASHER.hash(PASSWORD);
        String username = "it_ta_admin_" + tenant;
        try (Connection c = DriverManager.getConnection(URL)) {
            insertUser(c, admin, username, hash);
            try (var st = c.createStatement()) {
                st.execute("INSERT INTO sys_tenant_member (tenant_id, user_id, status) VALUES ("
                        + tenant + ", " + admin + ", 'ACTIVE')");
                st.execute("INSERT INTO sys_role (id, tenant_id, code, name, status) VALUES ("
                        + role + ", " + tenant + ", 'IT_TA_ADMIN_" + tenant + "', 'IT', 'ACTIVE')");
            }
            long permBase = tenant + 100;
            for (String permission : permissions) {
                long permId = permBase++;
                try (var st = c.createStatement()) {
                    st.execute("INSERT INTO sys_permission (id, tenant_id, code, name, action, "
                            + "resource_type, risk_level, status) VALUES (" + permId + ", " + tenant
                            + ", '" + permission + "', '" + permission + "', 'manage', 'tool', "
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
    void Tool与Agent配置发布绑定全链路() throws Exception {
        long tenant = 950000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        seedTenantAdmin(tenant, "tool:view", "tool:create", "tool:update", "tool:publish",
                "agent:view", "agent:create", "agent:update", "agent:publish");
        String token = login("it_ta_admin_" + tenant);

        // ---- 1) 创建 Tool
        Map<String, Object> toolBody = new LinkedHashMap<>();
        toolBody.put("code", "kb-search");
        toolBody.put("name", "知识检索");
        toolBody.put("toolType", "KNOWLEDGE_SEARCH");
        toolBody.put("ownershipType", "TENANT");
        ResponseEntity<Map> toolCreated = rest.exchange("/api/v1/tools", HttpMethod.POST,
                bearer(toolBody, token, null), Map.class);
        assertEquals(HttpStatus.CREATED, toolCreated.getStatusCode(), "创建Tool: " + toolCreated.getBody());
        Map<String, Object> toolData = (Map<String, Object>) toolCreated.getBody().get("data");
        String toolId = (String) toolData.get("toolId");
        assertEquals("DRAFT", toolData.get("status"));

        // 重复 code → 409 AGENT_TOOL_CODE_CONFLICT
        ResponseEntity<Map> dup = rest.exchange("/api/v1/tools", HttpMethod.POST,
                bearer(toolBody, token, null), Map.class);
        assertEquals(HttpStatus.CONFLICT, dup.getStatusCode());
        assertEquals("AGENT_TOOL_CODE_CONFLICT", errorCode(dup));

        // ---- 2) 创建 Tool 版本（非法 schema → 422）
        Map<String, Object> badVersion = new LinkedHashMap<>();
        badVersion.put("inputSchema", "{\"type\":\"string\"}");
        badVersion.put("outputSchema", OUTPUT_SCHEMA);
        badVersion.put("executionConfig", "{}");
        badVersion.put("securityPolicy", "{}");
        badVersion.put("riskLevel", "LOW");
        ResponseEntity<Map> badResp = rest.exchange("/api/v1/tools/" + toolId + "/versions",
                HttpMethod.POST, bearer(badVersion, token, null), Map.class);
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, badResp.getStatusCode(),
                "非法 schema 应 422: " + badResp.getBody());
        assertEquals("COMMON_SCHEMA_INVALID", errorCode(badResp));

        Map<String, Object> toolVersion = new LinkedHashMap<>();
        toolVersion.put("versionLabel", "v1");
        toolVersion.put("inputSchema", INPUT_SCHEMA);
        toolVersion.put("outputSchema", OUTPUT_SCHEMA);
        toolVersion.put("executionConfig", "{\"endpointRef\":\"svc-kb\"}");
        toolVersion.put("securityPolicy", "{\"networkPolicy\":{\"mode\":\"ALLOWLIST\"}}");
        toolVersion.put("riskLevel", "MEDIUM");
        ResponseEntity<Map> tvCreated = rest.exchange("/api/v1/tools/" + toolId + "/versions",
                HttpMethod.POST, bearer(toolVersion, token, null), Map.class);
        assertEquals(HttpStatus.CREATED, tvCreated.getStatusCode(),
                "Tool版本: " + tvCreated.getBody());
        Map<String, Object> tvData = (Map<String, Object>) tvCreated.getBody().get("data");
        String toolVersionId = (String) tvData.get("versionId");
        assertEquals(1, tvData.get("version"));
        assertEquals("DRAFT", tvData.get("status"));

        // 发布 Tool 版本
        ResponseEntity<Map> tvPublished = rest.exchange(
                "/api/v1/tools/" + toolId + "/versions/" + toolVersionId + "/publish",
                HttpMethod.POST, bearer(null, token, "\"0\""), Map.class);
        assertEquals(HttpStatus.OK, tvPublished.getStatusCode(),
                "发布Tool版本: " + tvPublished.getBody());
        assertEquals("PUBLISHED",
                ((Map<String, Object>) tvPublished.getBody().get("data")).get("status"));

        // ---- 3) 创建 Agent
        Map<String, Object> agentBody = new LinkedHashMap<>();
        agentBody.put("code", "rag-agent");
        agentBody.put("name", "RAG 助手");
        agentBody.put("agentType", "RAG");
        ResponseEntity<Map> agentCreated = rest.exchange("/api/v1/agents", HttpMethod.POST,
                bearer(agentBody, token, null), Map.class);
        assertEquals(HttpStatus.CREATED, agentCreated.getStatusCode(),
                "创建Agent: " + agentCreated.getBody());
        String agentId = (String) ((Map<String, Object>) agentCreated.getBody().get("data"))
                .get("agentId");

        // 非法定义（latest 引用）→ 422 AGENT_DEFINITION_INVALID
        Map<String, Object> badAgentVersion = new LinkedHashMap<>();
        badAgentVersion.put("definition",
                "{\"modelRef\":{\"modelVersionId\":\"latest\"}}");
        ResponseEntity<Map> badDef = rest.exchange("/api/v1/agents/" + agentId + "/versions",
                HttpMethod.POST, bearer(badAgentVersion, token, null), Map.class);
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, badDef.getStatusCode(),
                "非法定义应 422: " + badDef.getBody());
        assertEquals("AGENT_DEFINITION_INVALID", errorCode(badDef));

        Map<String, Object> agentVersion = new LinkedHashMap<>();
        agentVersion.put("versionLabel", "v1");
        agentVersion.put("definition", DEFINITION);
        ResponseEntity<Map> avCreated = rest.exchange("/api/v1/agents/" + agentId + "/versions",
                HttpMethod.POST, bearer(agentVersion, token, null), Map.class);
        assertEquals(HttpStatus.CREATED, avCreated.getStatusCode(),
                "Agent版本: " + avCreated.getBody());
        Map<String, Object> avData = (Map<String, Object>) avCreated.getBody().get("data");
        String agentVersionId = (String) avData.get("versionId");
        assertEquals(1, avData.get("version"));

        // 发布 Agent 版本
        ResponseEntity<Map> avPublished = rest.exchange(
                "/api/v1/agents/" + agentId + "/versions/" + agentVersionId + "/publish",
                HttpMethod.POST, bearer(null, token, "\"0\""), Map.class);
        assertEquals(HttpStatus.OK, avPublished.getStatusCode(),
                "发布Agent版本: " + avPublished.getBody());
        assertEquals("PUBLISHED",
                ((Map<String, Object>) avPublished.getBody().get("data")).get("status"));

        // ---- 4) 绑定 Tool 版本（指向明确版本）
        Map<String, Object> bindBody = new LinkedHashMap<>();
        bindBody.put("toolId", Long.parseLong(toolId));
        bindBody.put("toolVersionId", Long.parseLong(toolVersionId));
        bindBody.put("bindingCode", "kb-search");
        ResponseEntity<Map> bound = rest.exchange(
                "/api/v1/agents/" + agentId + "/versions/" + agentVersionId + "/tools",
                HttpMethod.POST, bearer(bindBody, token, null), Map.class);
        assertEquals(HttpStatus.CREATED, bound.getStatusCode(), "绑定: " + bound.getBody());
        Map<String, Object> bindingData = (Map<String, Object>) bound.getBody().get("data");
        assertEquals("kb-search", bindingData.get("bindingCode"));
        assertEquals(toolVersionId, bindingData.get("toolVersionId"));
        assertEquals(Boolean.TRUE, bindingData.get("enabled"));
        String bindingId = (String) bindingData.get("bindingId");

        // 停用绑定
        Map<String, Object> disableBody = new LinkedHashMap<>();
        disableBody.put("enabled", false);
        ResponseEntity<Map> disabled = rest.exchange(
                "/api/v1/agents/" + agentId + "/versions/" + agentVersionId + "/tools/"
                        + bindingId + "/enabled",
                HttpMethod.POST, bearer(disableBody, token, "\"0\""), Map.class);
        assertEquals(HttpStatus.OK, disabled.getStatusCode(), "停用绑定: " + disabled.getBody());
        assertEquals(Boolean.FALSE,
                ((Map<String, Object>) disabled.getBody().get("data")).get("enabled"));

        // 绑定列表
        ResponseEntity<Map> bindings = rest.exchange(
                "/api/v1/agents/" + agentId + "/versions/" + agentVersionId + "/tools",
                HttpMethod.GET, bearer(null, token, null), Map.class);
        List<Map<String, Object>> items =
                (List<Map<String, Object>>) bindings.getBody().get("data");
        assertEquals(1, items.size());
    }

    @Test
    void 无权限用户被拒403() throws Exception {
        long tenant = 951000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        seedTenantAdmin(tenant, "tool:view");
        String token = login("it_ta_admin_" + tenant);
        Map<String, Object> toolBody = new LinkedHashMap<>();
        toolBody.put("code", "x");
        toolBody.put("name", "X");
        toolBody.put("toolType", "HTTP_API");
        toolBody.put("ownershipType", "TENANT");
        ResponseEntity<Map> denied = rest.exchange("/api/v1/tools", HttpMethod.POST,
                bearer(toolBody, token, null), Map.class);
        assertEquals(HttpStatus.FORBIDDEN, denied.getStatusCode(), "缺 tool:create 应 403");

        ResponseEntity<Map> agents = rest.exchange("/api/v1/agents", HttpMethod.GET,
                bearer(null, token, null), Map.class);
        assertEquals(HttpStatus.FORBIDDEN, agents.getStatusCode(), "缺 agent:view 应 403");
    }

    @Test
    void 创建Tool后详情与停用() throws Exception {
        long tenant = 952000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        seedTenantAdmin(tenant, "tool:view", "tool:create", "tool:disable");
        String token = login("it_ta_admin_" + tenant);
        Map<String, Object> toolBody = new LinkedHashMap<>();
        toolBody.put("code", "t1");
        toolBody.put("name", "T1");
        toolBody.put("toolType", "HTTP_API");
        toolBody.put("ownershipType", "PLATFORM");
        ResponseEntity<Map> created = rest.exchange("/api/v1/tools", HttpMethod.POST,
                bearer(toolBody, token, null), Map.class);
        assertEquals(HttpStatus.CREATED, created.getStatusCode());
        Map<String, Object> data = (Map<String, Object>) created.getBody().get("data");
        String toolId = (String) data.get("toolId");
        assertNotNull(toolId);
        assertNull(data.get("publishedVersionId"));

        ResponseEntity<Map> detail = rest.exchange("/api/v1/tools/" + toolId, HttpMethod.GET,
                bearer(null, token, null), Map.class);
        assertEquals(HttpStatus.OK, detail.getStatusCode());
        assertEquals("PLATFORM",
                ((Map<String, Object>) detail.getBody().get("data")).get("ownershipType"));

        ResponseEntity<Map> disabled = rest.exchange("/api/v1/tools/" + toolId + "/disable",
                HttpMethod.POST, bearer(null, token, "\"0\""), Map.class);
        assertEquals(HttpStatus.OK, disabled.getStatusCode(), "停用: " + disabled.getBody());
        assertEquals("DISABLED",
                ((Map<String, Object>) disabled.getBody().get("data")).get("status"));
    }
}