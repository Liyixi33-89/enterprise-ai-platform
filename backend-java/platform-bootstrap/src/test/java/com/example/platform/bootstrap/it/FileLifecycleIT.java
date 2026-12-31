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
 * 文件保留与删除政策端到端集成测试（M6.2；真实 PG + HTTP + JWT）。
 *
 * <p>覆盖：创建存储策略（code 唯一 409）→ 登记文件（计算 retentionUntil）→
 * 保留期内删除 409 FILE_RETENTION_BLOCKED → 法律保留 409 → storage ACK 后最终删除 DELETED →
 * 仅一侧 ACK 不能最终删除 409 FILE_DELETION_NOT_ACKNOWLEDGED。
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
class FileLifecycleIT {

    private static final AtomicLong TENANT_SEQ = new java.util.concurrent.atomic.AtomicLong(
            Math.abs(java.util.concurrent.ThreadLocalRandom.current().nextLong())
                    % 999_000L + 1);
    private static final String URL =
            "jdbc:postgresql://127.0.0.1:15437/platform_it_db?user=postgres";
    private static final BCryptPasswordHasher HASHER = new BCryptPasswordHasher();
    private static final String PASSWORD = "FileLifecycle!2026";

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
                    + tenant + ", 'it-fl-" + tenant + "', 'IT FL', 'IT', 'it@test.local', "
                    + "'ENTERPRISE', 'UTC', 0, 'ACTIVE', '{}'::jsonb)");
        }
        long admin = tenant + 1;
        long role = tenant + 2;
        String hash = HASHER.hash(PASSWORD);
        String username = "it_fl_admin_" + tenant;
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
                        + role + ", " + tenant + ", 'IT_FL_ADMIN_" + tenant + "', 'IT', 'ACTIVE')");
            }
            long permBase = tenant + 100;
            for (String permission : permissions) {
                long permId = permBase++;
                try (var st = c.createStatement()) {
                    st.execute("INSERT INTO sys_permission (id, tenant_id, code, name, action, "
                            + "resource_type, risk_level, status) VALUES (" + permId + ", " + tenant
                            + ", '" + permission + "', '" + permission + "', 'manage', 'retention', "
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
    void 保留期阻断删除与两侧清理ACK完整链路() throws Exception {
        long tenant = 970000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        seedTenantAdmin(tenant, "retention:view", "retention:manage");
        String token = login("it_fl_admin_" + tenant);

        // 1) 创建存储策略（30 天保留）
        Map<String, Object> policyBody = new LinkedHashMap<>();
        policyBody.put("policyCode", "ret30");
        policyBody.put("policyName", "30 天保留");
        policyBody.put("fileCategory", "doc");
        policyBody.put("retentionDays", 30);
        ResponseEntity<Map> policyResp = rest.exchange("/api/v1/storage-policies",
                HttpMethod.POST, bearer(policyBody, token, null), Map.class);
        assertEquals(HttpStatus.CREATED, policyResp.getStatusCode(),
                "创建策略: " + policyResp.getBody());
        String policyId = (String) ((Map<String, Object>) policyResp.getBody().get("data"))
                .get("policyId");

        // 重复 code → 409
        ResponseEntity<Map> dupResp = rest.exchange("/api/v1/storage-policies",
                HttpMethod.POST, bearer(policyBody, token, null), Map.class);
        assertEquals(HttpStatus.CONFLICT, dupResp.getStatusCode());
        assertEquals("FILE_STORAGE_POLICY_CONFLICT", errorCode(dupResp));

        // 2) 登记文件（30 天保留期）
        Map<String, Object> fileBody = new LinkedHashMap<>();
        fileBody.put("fileCode", "f-1");
        fileBody.put("fileName", "report.pdf");
        fileBody.put("fileCategory", "doc");
        fileBody.put("ownerUserId", 1);
        fileBody.put("storagePolicyId", policyId);
        ResponseEntity<Map> fileResp = rest.exchange("/api/v1/files", HttpMethod.POST,
                bearer(fileBody, token, null), Map.class);
        assertEquals(HttpStatus.CREATED, fileResp.getStatusCode(), "登记文件: " + fileResp.getBody());
        Map<String, Object> fileData = (Map<String, Object>) fileResp.getBody().get("data");
        String fileId = (String) fileData.get("fileId");
        assertEquals("AVAILABLE", fileData.get("status"));

        // 3) 保留期内删除 → 409 FILE_RETENTION_BLOCKED
        ResponseEntity<Map> blocked = rest.exchange("/api/v1/files/" + fileId + "/delete",
                HttpMethod.POST, bearer(Map.of("reason", "test"), token, "\"0\""), Map.class);
        assertEquals(HttpStatus.CONFLICT, blocked.getStatusCode(),
                "保留期应阻断: " + blocked.getBody());
        assertEquals("FILE_RETENTION_BLOCKED", errorCode(blocked));

        // 4) 法律保留阻止删除（另建设无保留策略文件）
        Map<String, Object> policy2 = new LinkedHashMap<>();
        policy2.put("policyCode", "ret0");
        policy2.put("policyName", "无保留");
        policy2.put("fileCategory", "doc");
        policy2.put("retentionDays", 0);
        ResponseEntity<Map> p2 = rest.exchange("/api/v1/storage-policies", HttpMethod.POST,
                bearer(policy2, token, null), Map.class);
        String policy2Id = (String) ((Map<String, Object>) p2.getBody().get("data")).get("policyId");
        Map<String, Object> file2Body = new LinkedHashMap<>();
        file2Body.put("fileCode", "f-2");
        file2Body.put("fileName", "b.pdf");
        file2Body.put("fileCategory", "doc");
        file2Body.put("storagePolicyId", policy2Id);
        ResponseEntity<Map> f2 = rest.exchange("/api/v1/files", HttpMethod.POST,
                bearer(file2Body, token, null), Map.class);
        String file2Id = (String) ((Map<String, Object>) f2.getBody().get("data")).get("fileId");

        ResponseEntity<Map> hold = rest.exchange("/api/v1/files/" + file2Id + "/legal-hold",
                HttpMethod.POST, bearer(Map.of("legalHold", true), token, "\"0\""), Map.class);
        assertEquals(HttpStatus.OK, hold.getStatusCode(), "法律保留: " + hold.getBody());
        ResponseEntity<Map> holdDelete = rest.exchange("/api/v1/files/" + file2Id + "/delete",
                HttpMethod.POST, bearer(Map.of("reason", "x"), token, "\"1\""), Map.class);
        assertEquals(HttpStatus.CONFLICT, holdDelete.getStatusCode());
        assertEquals("FILE_RETENTION_BLOCKED", errorCode(holdDelete));
        // 解除法律保留后可发起删除
        ResponseEntity<Map> release = rest.exchange("/api/v1/files/" + file2Id + "/legal-hold",
                HttpMethod.POST, bearer(Map.of("legalHold", false), token, "\"1\""), Map.class);
        assertEquals(HttpStatus.OK, release.getStatusCode());
        ResponseEntity<Map> del = rest.exchange("/api/v1/files/" + file2Id + "/delete",
                HttpMethod.POST, bearer(Map.of("reason", "x"), token, "\"2\""), Map.class);
        assertEquals(HttpStatus.ACCEPTED, del.getStatusCode(), "发起删除: " + del.getBody());
        Map<String, Object> jobData = (Map<String, Object>) del.getBody().get("data");
        String jobId = (String) jobData.get("jobId");
        assertEquals("WAITING_ENGINE", jobData.get("status"));

        // 5) 仅 Python 清理 ACK：不能最终删除 → 409
        ResponseEntity<Map> engineAck = rest.exchange(
                "/api/v1/files/" + file2Id + "/deletion-jobs/" + jobId + "/engine-ack",
                HttpMethod.POST, bearer(Map.of("outcome", "COMPLETED"), token, null), Map.class);
        assertEquals(HttpStatus.OK, engineAck.getStatusCode(), "engine ack: " + engineAck.getBody());
        ResponseEntity<Map> notReady = rest.exchange(
                "/api/v1/files/" + file2Id + "/deletion-jobs/" + jobId + "/complete",
                HttpMethod.POST, bearer(null, token, null), Map.class);
        assertEquals(HttpStatus.CONFLICT, notReady.getStatusCode());
        assertEquals("FILE_DELETION_NOT_ACKNOWLEDGED", errorCode(notReady));
        // 文件仍 DELETING（访问权限不恢复）
        ResponseEntity<Map> during = rest.exchange("/api/v1/files/" + file2Id,
                HttpMethod.GET, bearer(null, token, null), Map.class);
        assertEquals("DELETING",
                ((Map<String, Object>) during.getBody().get("data")).get("status"));

        // 6) 对象存储清理确认后再最终删除 → 200 DELETED
        ResponseEntity<Map> storageAck = rest.exchange(
                "/api/v1/files/" + file2Id + "/deletion-jobs/" + jobId + "/storage-ack",
                HttpMethod.POST, bearer(Map.of("outcome", "COMPLETED"), token, null), Map.class);
        assertEquals(HttpStatus.OK, storageAck.getStatusCode());
        ResponseEntity<Map> complete = rest.exchange(
                "/api/v1/files/" + file2Id + "/deletion-jobs/" + jobId + "/complete",
                HttpMethod.POST, bearer(null, token, null), Map.class);
        assertEquals(HttpStatus.OK, complete.getStatusCode(), "最终删除: " + complete.getBody());
        assertEquals("DELETED",
                ((Map<String, Object>) complete.getBody().get("data")).get("status"));
    }

    @Test
    void 无权限用户被拒403() throws Exception {
        long tenant = 971000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        seedTenantAdmin(tenant, "retention:view");
        String token = login("it_fl_admin_" + tenant);
        Map<String, Object> policyBody = new LinkedHashMap<>();
        policyBody.put("policyCode", "p");
        policyBody.put("policyName", "P");
        policyBody.put("fileCategory", "doc");
        ResponseEntity<Map> denied = rest.exchange("/api/v1/storage-policies", HttpMethod.POST,
                bearer(policyBody, token, null), Map.class);
        assertEquals(HttpStatus.FORBIDDEN, denied.getStatusCode(), "缺 retention:manage 应 403");
    }
}