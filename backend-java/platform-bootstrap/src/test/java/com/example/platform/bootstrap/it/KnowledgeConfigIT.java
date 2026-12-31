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
 * 知识库与文档管理端到端集成测试（M4.1；真实 PG + 真实 HTTP + 真实 JWT）。
 *
 * <p>覆盖：创建知识库（code 唯一）→ 创建文档 → 版本创建（文件校验）→ scan-pending →
 * READY 回写（文档 ACTIVE）→ 删除 DELETING → ACK DELETED；非法文件 422；无权限 403；
 * 激活 Generation 的 revision CAS。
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
class KnowledgeConfigIT {

    private static final AtomicLong TENANT_SEQ = new java.util.concurrent.atomic.AtomicLong(
            Math.abs(java.util.concurrent.ThreadLocalRandom.current().nextLong())
                    % 999_000L + 1);
    private static final String URL =
            "jdbc:postgresql://127.0.0.1:15437/platform_it_db?user=postgres";
    private static final BCryptPasswordHasher HASHER = new BCryptPasswordHasher();
    private static final String PASSWORD = "KnowledgeCfg!2026";
    private static final String SHA = "a".repeat(64);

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
                    + tenant + ", 'it-kb-" + tenant + "', 'IT KB', 'IT', 'it@test.local', "
                    + "'ENTERPRISE', 'UTC', 0, 'ACTIVE', '{}'::jsonb)");
        }
        long admin = tenant + 1;
        long role = tenant + 2;
        String hash = HASHER.hash(PASSWORD);
        String username = "it_kb_admin_" + tenant;
        try (Connection c = DriverManager.getConnection(URL)) {
            insertUser(c, admin, username, hash);
            try (var st = c.createStatement()) {
                st.execute("INSERT INTO sys_tenant_member (tenant_id, user_id, status) VALUES ("
                        + tenant + ", " + admin + ", 'ACTIVE')");
                st.execute("INSERT INTO sys_role (id, tenant_id, code, name, status) VALUES ("
                        + role + ", " + tenant + ", 'IT_KB_ADMIN_" + tenant + "', 'IT', 'ACTIVE')");
            }
            long permBase = tenant + 100;
            for (String permission : permissions) {
                long permId = permBase++;
                try (var st = c.createStatement()) {
                    st.execute("INSERT INTO sys_permission (id, tenant_id, code, name, action, "
                            + "resource_type, risk_level, status) VALUES (" + permId + ", " + tenant
                            + ", '" + permission + "', '" + permission + "', 'manage', 'knowledge_base', "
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
    void 知识库文档版本全生命周期() throws Exception {
        long tenant = 980000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        seedTenantAdmin(tenant, "knowledge_base:view", "knowledge_base:create",
                "knowledge_base:update", "document:view", "document:upload",
                "document:update", "document:reprocess", "document:delete");
        String token = login("it_kb_admin_" + tenant);

        // 1) 创建知识库
        Map<String, Object> kbBody = new LinkedHashMap<>();
        kbBody.put("code", "hr-kb");
        kbBody.put("name", "人事知识库");
        kbBody.put("profileVersion", "profile-v1");
        kbBody.put("profileHash", SHA);
        ResponseEntity<Map> kbCreated = rest.exchange("/api/v1/knowledge-bases",
                HttpMethod.POST, bearer(kbBody, token, null), Map.class);
        assertEquals(HttpStatus.CREATED, kbCreated.getStatusCode(), "创建KB: " + kbCreated.getBody());
        Map<String, Object> kbData = (Map<String, Object>) kbCreated.getBody().get("data");
        String kbId = (String) kbData.get("kbId");
        assertEquals("ACTIVE", kbData.get("status"));
        assertNull(kbData.get("activeGenerationId"));

        // 重复 code → 409 KB_CODE_CONFLICT
        ResponseEntity<Map> dup = rest.exchange("/api/v1/knowledge-bases", HttpMethod.POST,
                bearer(kbBody, token, null), Map.class);
        assertEquals(HttpStatus.CONFLICT, dup.getStatusCode());
        assertEquals("KB_CODE_CONFLICT", errorCode(dup));

        // 2) 创建文档
        Map<String, Object> docBody = new LinkedHashMap<>();
        docBody.put("name", "员工手册.pdf");
        ResponseEntity<Map> docCreated = rest.exchange(
                "/api/v1/knowledge-bases/" + kbId + "/documents", HttpMethod.POST,
                bearer(docBody, token, null), Map.class);
        assertEquals(HttpStatus.CREATED, docCreated.getStatusCode(), "创建文档: " + docCreated.getBody());
        Map<String, Object> docData = (Map<String, Object>) docCreated.getBody().get("data");
        String documentId = (String) docData.get("documentId");
        assertEquals("PENDING", docData.get("status"));

        // 3) 文档版本（合法文件）
        Map<String, Object> verBody = new LinkedHashMap<>();
        verBody.put("objectKey", "obj://kb/" + documentId + "/v1.pdf");
        verBody.put("sha256", SHA);
        verBody.put("fileSize", 2048);
        verBody.put("mime", "application/pdf");
        verBody.put("originalFilename", "员工手册.pdf");
        ResponseEntity<Map> verCreated = rest.exchange(
                "/api/v1/documents/" + documentId + "/versions", HttpMethod.POST,
                bearer(verBody, token, null), Map.class);
        assertEquals(HttpStatus.CREATED, verCreated.getStatusCode(), "版本: " + verCreated.getBody());
        Map<String, Object> verData = (Map<String, Object>) verCreated.getBody().get("data");
        String versionId = (String) verData.get("versionId");
        assertEquals(1, verData.get("version"));
        assertEquals("UPLOADED", verData.get("status"));

        // 非法 MIME → 422 KB_DOCUMENT_FILE_INVALID
        Map<String, Object> badVer = new LinkedHashMap<>(verBody);
        badVer.put("mime", "application/zip");
        badVer.put("originalFilename", "x.zip");
        ResponseEntity<Map> badResp = rest.exchange(
                "/api/v1/documents/" + documentId + "/versions", HttpMethod.POST,
                bearer(badVer, token, null), Map.class);
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, badResp.getStatusCode(),
                "非法 MIME 应 422: " + badResp.getBody());
        assertEquals("KB_DOCUMENT_FILE_INVALID", errorCode(badResp));

        // 4) scan-pending → processed(READY) → 文档 ACTIVE
        ResponseEntity<Map> scan = rest.exchange(
                "/api/v1/documents/" + documentId + "/versions/" + versionId + "/scan-pending",
                HttpMethod.POST, bearer(null, token, "\"0\""), Map.class);
        assertEquals(HttpStatus.OK, scan.getStatusCode(), "scan-pending: " + scan.getBody());
        assertEquals("SCAN_PENDING",
                ((Map<String, Object>) scan.getBody().get("data")).get("status"));

        Map<String, Object> processedBody = new LinkedHashMap<>();
        processedBody.put("outcome", "READY");
        processedBody.put("processingManifestHash", SHA);
        ResponseEntity<Map> processed = rest.exchange(
                "/api/v1/documents/" + documentId + "/versions/" + versionId + "/processed",
                HttpMethod.POST, bearer(processedBody, token, null), Map.class);
        assertEquals(HttpStatus.OK, processed.getStatusCode(), "processed: " + processed.getBody());
        assertEquals("READY", ((Map<String, Object>) processed.getBody().get("data")).get("status"));

        ResponseEntity<Map> docAfter = rest.exchange("/api/v1/documents/" + documentId,
                HttpMethod.GET, bearer(null, token, null), Map.class);
        Map<String, Object> docAfterData = (Map<String, Object>) docAfter.getBody().get("data");
        assertEquals("ACTIVE", docAfterData.get("status"));
        assertEquals(versionId, docAfterData.get("activeVersionId"));

        // 5) 激活 Generation（revision CAS）
        Map<String, Object> genBody = new LinkedHashMap<>();
        genBody.put("generationId", "gen-100");
        genBody.put("expectedGenerationRevision", 0);
        ResponseEntity<Map> activated = rest.exchange(
                "/api/v1/knowledge-bases/" + kbId + "/active-generation", HttpMethod.POST,
                bearer(genBody, token, null), Map.class);
        assertEquals(HttpStatus.OK, activated.getStatusCode(), "激活: " + activated.getBody());
        Map<String, Object> kbAfter = (Map<String, Object>) activated.getBody().get("data");
        assertEquals("gen-100", kbAfter.get("activeGenerationId"));
        assertEquals(1, kbAfter.get("generationRevision"));

        // 旧 revision 再激活 → 412 KB_GENERATION_REVISION_MISMATCH
        ResponseEntity<Map> stale = rest.exchange(
                "/api/v1/knowledge-bases/" + kbId + "/active-generation", HttpMethod.POST,
                bearer(genBody, token, null), Map.class);
        assertEquals(HttpStatus.PRECONDITION_FAILED, stale.getStatusCode());
        assertEquals("KB_GENERATION_REVISION_MISMATCH", errorCode(stale));

        // 6) 删除：DELETING（立即撤权）→ ACK DELETED
        ResponseEntity<Map> docForDelete = rest.exchange("/api/v1/documents/" + documentId,
                HttpMethod.GET, bearer(null, token, null), Map.class);
        long docRowVersion = ((Number) ((Map<String, Object>) docForDelete.getBody().get("data"))
                .get("rowVersion")).longValue();
        ResponseEntity<Map> deleting = rest.exchange("/api/v1/documents/" + documentId + "/delete",
                HttpMethod.POST, bearer(null, token, "\"" + docRowVersion + "\""), Map.class);
        assertEquals(HttpStatus.OK, deleting.getStatusCode(), "delete: " + deleting.getBody());
        Map<String, Object> delData = (Map<String, Object>) deleting.getBody().get("data");
        assertEquals("DELETING", delData.get("status"));
        assertNotNull(delData.get("deletedAt"));
        assertNull(delData.get("activeVersionId"));

        long delRowVersion = ((Number) delData.get("rowVersion")).longValue();
        ResponseEntity<Map> acked = rest.exchange("/api/v1/documents/" + documentId + "/delete-ack",
                HttpMethod.POST, bearer(null, token, "\"" + delRowVersion + "\""), Map.class);
        assertEquals(HttpStatus.OK, acked.getStatusCode(), "ack: " + acked.getBody());
        assertEquals("DELETED", ((Map<String, Object>) acked.getBody().get("data")).get("status"));

        // 文档版本列表仍可查（不可变历史）
        ResponseEntity<Map> versions = rest.exchange("/api/v1/documents/" + documentId + "/versions",
                HttpMethod.GET, bearer(null, token, null), Map.class);
        List<Map<String, Object>> items = (List<Map<String, Object>>) versions.getBody().get("data");
        assertEquals(1, items.size());
    }

    @Test
    void 无权限用户被拒403() throws Exception {
        long tenant = 981000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        seedTenantAdmin(tenant, "knowledge_base:view");
        String token = login("it_kb_admin_" + tenant);
        Map<String, Object> kbBody = new LinkedHashMap<>();
        kbBody.put("code", "x");
        kbBody.put("name", "X");
        kbBody.put("profileVersion", "v1");
        kbBody.put("profileHash", SHA);
        ResponseEntity<Map> denied = rest.exchange("/api/v1/knowledge-bases", HttpMethod.POST,
                bearer(kbBody, token, null), Map.class);
        assertEquals(HttpStatus.FORBIDDEN, denied.getStatusCode(), "缺 knowledge_base:create 应 403");
    }
}