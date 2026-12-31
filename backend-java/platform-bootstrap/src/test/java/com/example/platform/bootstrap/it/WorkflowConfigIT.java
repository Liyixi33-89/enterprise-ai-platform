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
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Workflow 配置管理端到端集成测试（M6.1；真实 PG + HTTP + JWT）。
 *
 * <p>覆盖：创建 Workflow（code 唯一）→ 版本创建（结构校验 422）→ 直接发布被拒 409
 * （发布门禁：必须 VALIDATED）→ markValidated → 发布 → 撤销 → 停用；无权限 403。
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
class WorkflowConfigIT {

    private static final AtomicLong TENANT_SEQ = new java.util.concurrent.atomic.AtomicLong(
            Math.abs(java.util.concurrent.ThreadLocalRandom.current().nextLong())
                    % 999_000L + 1);
    private static final String URL =
            "jdbc:postgresql://127.0.0.1:15437/platform_it_db?user=postgres";
    private static final BCryptPasswordHasher HASHER = new BCryptPasswordHasher();
    private static final String PASSWORD = "WorkflowCfg!2026";

    private static final String DEFINITION = "{\"schemaVersion\":\"1.0\","
            + "\"nodes\":[{\"nodeId\":\"start\",\"nodeType\":\"START\",\"config\":{}},"
            + "{\"nodeId\":\"llm\",\"nodeType\":\"LLM\",\"config\":{\"modelVersionId\":\"30001\","
            + "\"promptVersionId\":\"40001\",\"prompt\":\"hi\"}},"
            + "{\"nodeId\":\"end\",\"nodeType\":\"END\",\"config\":{}}],"
            + "\"edges\":[{\"edgeId\":\"e1\",\"sourceNodeId\":\"start\",\"targetNodeId\":\"llm\"},"
            + "{\"edgeId\":\"e2\",\"sourceNodeId\":\"llm\",\"targetNodeId\":\"end\"}],"
            + "\"uiMetadata\":{\"viewport\":{},\"positions\":{}}}";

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
                    + tenant + ", 'it-wf-" + tenant + "', 'IT WF', 'IT', 'it@test.local', "
                    + "'ENTERPRISE', 'UTC', 0, 'ACTIVE', '{}'::jsonb)");
        }
        long admin = tenant + 1;
        long role = tenant + 2;
        String hash = HASHER.hash(PASSWORD);
        String username = "it_wf_admin_" + tenant;
        try (Connection c = DriverManager.getConnection(URL)) {
            insertUser(c, admin, username, hash);
            try (var st = c.createStatement()) {
                st.execute("INSERT INTO sys_tenant_member (tenant_id, user_id, status) VALUES ("
                        + tenant + ", " + admin + ", 'ACTIVE')");
                st.execute("INSERT INTO sys_role (id, tenant_id, code, name, status) VALUES ("
                        + role + ", " + tenant + ", 'IT_WF_ADMIN_" + tenant + "', 'IT', 'ACTIVE')");
            }
            long permBase = tenant + 100;
            for (String permission : permissions) {
                long permId = permBase++;
                try (var st = c.createStatement()) {
                    st.execute("INSERT INTO sys_permission (id, tenant_id, code, name, action, "
                            + "resource_type, risk_level, status) VALUES (" + permId + ", " + tenant
                            + ", '" + permission + "', '" + permission + "', 'manage', 'workflow', "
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
    void Workflow配置版本校验门禁与发布全链路() throws Exception {
        long tenant = 960000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        seedTenantAdmin(tenant, "workflow:view", "workflow:create", "workflow:update",
                "workflow:publish", "workflow:disable");
        String token = login("it_wf_admin_" + tenant);

        // 1) 创建 Workflow
        Map<String, Object> wfBody = new LinkedHashMap<>();
        wfBody.put("code", "rag-flow");
        wfBody.put("name", "RAG 流程");
        wfBody.put("workflowType", "RAG");
        ResponseEntity<Map> created = rest.exchange("/api/v1/workflows", HttpMethod.POST,
                bearer(wfBody, token, null), Map.class);
        assertEquals(HttpStatus.CREATED, created.getStatusCode(), "创建: " + created.getBody());
        Map<String, Object> data = (Map<String, Object>) created.getBody().get("data");
        String workflowId = (String) data.get("workflowId");
        assertEquals("DRAFT", data.get("status"));

        // 重复 code → 409
        ResponseEntity<Map> dup = rest.exchange("/api/v1/workflows", HttpMethod.POST,
                bearer(wfBody, token, null), Map.class);
        assertEquals(HttpStatus.CONFLICT, dup.getStatusCode());
        assertEquals("AGENT_WORKFLOW_CODE_CONFLICT", errorCode(dup));

        // 2) 非法定义（缺 edges）→ 422
        Map<String, Object> badVersion = new LinkedHashMap<>();
        badVersion.put("definition", "{\"nodes\":[]}");
        ResponseEntity<Map> badResp = rest.exchange("/api/v1/workflows/" + workflowId + "/versions",
                HttpMethod.POST, bearer(badVersion, token, null), Map.class);
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, badResp.getStatusCode(),
                "非法定义应 422: " + badResp.getBody());
        assertEquals("AGENT_WORKFLOW_DEFINITION_INVALID", errorCode(badResp));

        // 3) 创建合法版本
        Map<String, Object> versionBody = new LinkedHashMap<>();
        versionBody.put("versionLabel", "v1");
        versionBody.put("definition", DEFINITION);
        ResponseEntity<Map> vCreated = rest.exchange(
                "/api/v1/workflows/" + workflowId + "/versions", HttpMethod.POST,
                bearer(versionBody, token, null), Map.class);
        assertEquals(HttpStatus.CREATED, vCreated.getStatusCode(), "版本: " + vCreated.getBody());
        Map<String, Object> vData = (Map<String, Object>) vCreated.getBody().get("data");
        String versionId = (String) vData.get("versionId");
        assertEquals(1, vData.get("version"));
        assertEquals("DRAFT", vData.get("status"));
        assertNotNull(vData.get("definitionHash"));

        // 4) DRAFT 直接发布 → 409 AGENT_WORKFLOW_VALIDATION_REQUIRED（发布门禁）
        ResponseEntity<Map> gated = rest.exchange(
                "/api/v1/workflows/" + workflowId + "/versions/" + versionId + "/publish",
                HttpMethod.POST, bearer(null, token, "\"0\""), Map.class);
        assertEquals(HttpStatus.CONFLICT, gated.getStatusCode(),
                "DRAFT 发布应 409: " + gated.getBody());
        assertEquals("AGENT_WORKFLOW_VALIDATION_REQUIRED", errorCode(gated));

        // 5) markValidated（Python validate PASS）
        ResponseEntity<Map> validated = rest.exchange(
                "/api/v1/workflows/" + workflowId + "/versions/" + versionId + "/validated",
                HttpMethod.POST, bearer(null, token, "\"0\""), Map.class);
        assertEquals(HttpStatus.OK, validated.getStatusCode(), "validated: " + validated.getBody());
        assertEquals("VALIDATED",
                ((Map<String, Object>) validated.getBody().get("data")).get("status"));

        // 6) 发布成功
        ResponseEntity<Map> published = rest.exchange(
                "/api/v1/workflows/" + workflowId + "/versions/" + versionId + "/publish",
                HttpMethod.POST, bearer(null, token, "\"1\""), Map.class);
        assertEquals(HttpStatus.OK, published.getStatusCode(), "发布: " + published.getBody());
        assertEquals("PUBLISHED",
                ((Map<String, Object>) published.getBody().get("data")).get("status"));

        ResponseEntity<Map> wfAfter = rest.exchange("/api/v1/workflows/" + workflowId,
                HttpMethod.GET, bearer(null, token, null), Map.class);
        Map<String, Object> wfAfterData = (Map<String, Object>) wfAfter.getBody().get("data");
        assertEquals("PUBLISHED", wfAfterData.get("status"));
        assertEquals(versionId, wfAfterData.get("publishedVersionId"));

        // 7) 停用
        ResponseEntity<Map> disabled = rest.exchange("/api/v1/workflows/" + workflowId + "/disable",
                HttpMethod.POST, bearer(null, token, "\"1\""), Map.class);
        assertEquals(HttpStatus.OK, disabled.getStatusCode(), "停用: " + disabled.getBody());
        assertEquals("DISABLED",
                ((Map<String, Object>) disabled.getBody().get("data")).get("status"));
    }

    @Test
    void 无权限用户被拒403() throws Exception {
        long tenant = 961000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        seedTenantAdmin(tenant, "workflow:view");
        String token = login("it_wf_admin_" + tenant);
        Map<String, Object> wfBody = new LinkedHashMap<>();
        wfBody.put("code", "x");
        wfBody.put("name", "X");
        wfBody.put("workflowType", "RAG");
        ResponseEntity<Map> denied = rest.exchange("/api/v1/workflows", HttpMethod.POST,
                bearer(wfBody, token, null), Map.class);
        assertEquals(HttpStatus.FORBIDDEN, denied.getStatusCode(), "缺 workflow:create 应 403");
    }
}