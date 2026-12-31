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

/**
 * 评测治理端到端集成测试（M7.1；真实 PG + HTTP + JWT）。
 *
 * <p>覆盖：创建数据集（版本自增 DRAFT）→ 未发布不可建任务 409 →
 * 发布（DRAFT→ACTIVE）→ 创建评测任务（CREATED）→ 状态迁移（QUEUED→RUNNING→SUCCEEDED）→
 * 终态不可再迁移 409；缺权限 403。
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
class EvaluationIT {

    private static final AtomicLong TENANT_SEQ = new java.util.concurrent.atomic.AtomicLong(
            Math.abs(java.util.concurrent.ThreadLocalRandom.current().nextLong())
                    % 999_000L + 1);
    private static final String URL =
            "jdbc:postgresql://127.0.0.1:15437/platform_it_db?user=postgres";
    private static final BCryptPasswordHasher HASHER = new BCryptPasswordHasher();
    private static final String PASSWORD = "EvaluationIT!2026";
    private static final String HASH = "a".repeat(64);
    private static final String CONFIG =
            "{\"executionMode\":\"MOCK\",\"target\":{\"targetId\":\"agent-1\","
                    + "\"targetVersionId\":\"agent-v3\"}}";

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
                    + tenant + ", 'it-ev-" + tenant + "', 'IT EV', 'IT', 'it@test.local', "
                    + "'ENTERPRISE', 'UTC', 0, 'ACTIVE', '{}'::jsonb)");
        }
        long admin = tenant + 1;
        long role = tenant + 2;
        String hash = HASHER.hash(PASSWORD);
        String username = "it_ev_admin_" + tenant;
        try (Connection c = DriverManager.getConnection(URL)) {
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO sys_user (id, username, display_name, email, password_hash, status) "
                            + "VALUES (?, ?, 'IT', ?, ?, 'ACTIVE')")) {
                ps.setLong(1, admin);
                ps.setString(2, username);
                ps.setString(3, username + "@test.local");
                ps.setString(4, hash);
                ps.executeUpdate();
            }
            try (var st = c.createStatement()) {
                st.execute("INSERT INTO sys_tenant_member (tenant_id, user_id, status) VALUES ("
                        + tenant + ", " + admin + ", 'ACTIVE')");
                st.execute("INSERT INTO sys_role (id, tenant_id, code, name, status) VALUES ("
                        + role + ", " + tenant + ", 'IT_EV_ADMIN_" + tenant + "', 'IT', 'ACTIVE')");
            }
            long permBase = tenant + 100;
            for (String permission : permissions) {
                long permId = permBase++;
                try (var st = c.createStatement()) {
                    st.execute("INSERT INTO sys_permission (id, tenant_id, code, name, action, "
                            + "resource_type, risk_level, status) VALUES (" + permId + ", " + tenant
                            + ", '" + permission + "', '" + permission + "', 'manage', "
                            + "'evaluation', 'HIGH', 'ACTIVE')");
                    st.execute("INSERT INTO sys_role_permission (tenant_id, role_id, permission_id) "
                            + "VALUES (" + tenant + ", " + role + ", " + permId + ")");
                }
            }
            try (var st = c.createStatement()) {
                st.execute("INSERT INTO sys_user_role (tenant_id, user_id, role_id) VALUES ("
                        + tenant + ", " + admin + ", " + role + ")");
                // ai_evaluation_job.task_id 外键指向 platform_task，需先建任务行
                st.execute("INSERT INTO platform_task (id, tenant_id, task_code, owner_user_id, "
                        + "task_type, title, status) VALUES (" + (tenant + 3) + ", " + tenant
                        + ", 'task-it-" + tenant + "', " + admin + ", 'EVALUATION', 'IT 评测任务', "
                        + "'CREATED')");
            }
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
    void 数据集发布与评测任务状态投影全链路() throws Exception {
        long tenant = 980000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        seedTenantAdmin(tenant, "evaluation:view", "evaluation:create",
                "evaluation:manage_dataset");
        String token = login("it_ev_admin_" + tenant);

        // 1) 创建数据集（DRAFT，version=1）
        Map<String, Object> dsBody = new LinkedHashMap<>();
        dsBody.put("code", "ds-rag");
        dsBody.put("hash", HASH);
        ResponseEntity<Map> dsResp = rest.exchange("/api/v1/evaluations/datasets",
                HttpMethod.POST, bearer(dsBody, token, null), Map.class);
        assertEquals(HttpStatus.CREATED, dsResp.getStatusCode(), "创建数据集: " + dsResp.getBody());
        Map<String, Object> ds = (Map<String, Object>) dsResp.getBody().get("data");
        String datasetId = (String) ds.get("datasetId");
        assertEquals(1, ds.get("version"));
        assertEquals("DRAFT", ds.get("status"));

        // 同 code 再建 → version 2（版本自增）
        ResponseEntity<Map> ds2Resp = rest.exchange("/api/v1/evaluations/datasets",
                HttpMethod.POST, bearer(dsBody, token, null), Map.class);
        Map<String, Object> ds2 = (Map<String, Object>) ds2Resp.getBody().get("data");
        assertEquals(2, ds2.get("version"));

        // 2) 未发布 → 不可创建评测任务（409）
        Map<String, Object> jobBody = new LinkedHashMap<>();
        jobBody.put("datasetId", datasetId);
        jobBody.put("datasetVersion", 1);
        jobBody.put("taskId", String.valueOf(tenant + 3));
        jobBody.put("config", CONFIG);
        ResponseEntity<Map> unpublished = rest.exchange("/api/v1/evaluations", HttpMethod.POST,
                bearer(jobBody, token, null), Map.class);
        assertEquals(HttpStatus.CONFLICT, unpublished.getStatusCode());
        assertEquals("EVAL_DATASET_VERSION_NOT_PUBLISHED", errorCode(unpublished));

        // 3) 发布数据集（DRAFT → ACTIVE）
        ResponseEntity<Map> published = rest.exchange(
                "/api/v1/evaluations/datasets/" + datasetId + "/publish", HttpMethod.POST,
                bearer(null, token, "\"0\""), Map.class);
        assertEquals(HttpStatus.OK, published.getStatusCode(), "发布: " + published.getBody());
        assertEquals("ACTIVE",
                ((Map<String, Object>) published.getBody().get("data")).get("status"));

        // 4) 创建评测任务（CREATED）
        ResponseEntity<Map> jobCreated = rest.exchange("/api/v1/evaluations", HttpMethod.POST,
                bearer(jobBody, token, null), Map.class);
        assertEquals(HttpStatus.CREATED, jobCreated.getStatusCode(),
                "创建任务: " + jobCreated.getBody());
        Map<String, Object> job = (Map<String, Object>) jobCreated.getBody().get("data");
        String jobId = (String) job.get("jobId");
        assertEquals("CREATED", job.get("status"));
        assertEquals(1, job.get("datasetVersion"));

        // 5) 状态迁移：CREATED → QUEUED → RUNNING → SUCCEEDED
        assertEquals("QUEUED", transition(token, jobId, "CREATED", "QUEUED"));
        assertEquals("RUNNING", transition(token, jobId, "QUEUED", "RUNNING"));
        assertEquals("SUCCEEDED", transition(token, jobId, "RUNNING", "SUCCEEDED"));
        // 终态不可再迁移 → 409
        ResponseEntity<Map> terminal = rest.exchange(
                "/api/v1/evaluations/" + jobId + "/status", HttpMethod.POST,
                bearer(Map.of("fromStatus", "SUCCEEDED", "targetStatus", "RUNNING"), token, null),
                Map.class);
        assertEquals(HttpStatus.CONFLICT, terminal.getStatusCode());
        assertEquals("EVAL_JOB_STATE_CONFLICT", errorCode(terminal));

        // 6) 查询任务（投影状态）
        ResponseEntity<Map> jobDetail = rest.exchange("/api/v1/evaluations/" + jobId,
                HttpMethod.GET, bearer(null, token, null), Map.class);
        assertEquals(HttpStatus.OK, jobDetail.getStatusCode());
        assertEquals("SUCCEEDED",
                ((Map<String, Object>) jobDetail.getBody().get("data")).get("status"));
    }

    private String transition(String token, String jobId, String from, String target) {
        ResponseEntity<Map> response = rest.exchange(
                "/api/v1/evaluations/" + jobId + "/status", HttpMethod.POST,
                bearer(Map.of("fromStatus", from, "targetStatus", target), token, null), Map.class);
        assertEquals(HttpStatus.OK, response.getStatusCode(),
                "状态迁移 " + from + "→" + target + ": " + response.getBody());
        return (String) ((Map<String, Object>) response.getBody().get("data")).get("status");
    }

    @Test
    void 无权限用户被拒403() throws Exception {
        long tenant = 981000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        seedTenantAdmin(tenant, "evaluation:view");
        String token = login("it_ev_admin_" + tenant);
        Map<String, Object> dsBody = new LinkedHashMap<>();
        dsBody.put("code", "ds-x");
        dsBody.put("hash", HASH);
        ResponseEntity<Map> denied = rest.exchange("/api/v1/evaluations/datasets",
                HttpMethod.POST, bearer(dsBody, token, null), Map.class);
        assertEquals(HttpStatus.FORBIDDEN, denied.getStatusCode(),
                "缺 evaluation:manage_dataset 应 403");
    }
}