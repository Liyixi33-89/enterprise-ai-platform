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
 * 检索代理集成测试（M4.2；真实 PG + 真实 HTTP + 真实 JWT）。
 *
 * <p>检索执行在 Python（由 RetrievalGateway 外部调用）；本 IT 验证 Java 侧授权边界：
 * 无激活代次 → 409 KB_RETRIEVAL_GENERATION_UNAVAILABLE；
 * 空授权集合 → 403 KB_RETRIEVAL_EMPTY_AUTHORIZATION；
 * 无 retrieval:execute 权限 → 403。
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
class RetrievalSearchIT {

    private static final AtomicLong TENANT_SEQ = new java.util.concurrent.atomic.AtomicLong(
            Math.abs(java.util.concurrent.ThreadLocalRandom.current().nextLong())
                    % 999_000L + 1);
    private static final String URL =
            "jdbc:postgresql://127.0.0.1:15437/platform_it_db?user=postgres";
    private static final BCryptPasswordHasher HASHER = new BCryptPasswordHasher();
    private static final String PASSWORD = "RetrievalSearch!2026";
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
                    + tenant + ", 'it-rt-" + tenant + "', 'IT RT', 'IT', 'it@test.local', "
                    + "'ENTERPRISE', 'UTC', 0, 'ACTIVE', '{}'::jsonb)");
        }
        long admin = tenant + 1;
        long role = tenant + 2;
        String hash = HASHER.hash(PASSWORD);
        String username = "it_rt_admin_" + tenant;
        try (Connection c = DriverManager.getConnection(URL)) {
            insertUser(c, admin, username, hash);
            try (var st = c.createStatement()) {
                st.execute("INSERT INTO sys_tenant_member (tenant_id, user_id, status) VALUES ("
                        + tenant + ", " + admin + ", 'ACTIVE')");
                st.execute("INSERT INTO sys_role (id, tenant_id, code, name, status) VALUES ("
                        + role + ", " + tenant + ", 'IT_RT_ADMIN_" + tenant + "', 'IT', 'ACTIVE')");
            }
            long permBase = tenant + 100;
            for (String permission : permissions) {
                long permId = permBase++;
                try (var st = c.createStatement()) {
                    st.execute("INSERT INTO sys_permission (id, tenant_id, code, name, action, "
                            + "resource_type, risk_level, status) VALUES (" + permId + ", " + tenant
                            + ", '" + permission + "', '" + permission + "', 'manage', 'retrieval', "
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

    private static HttpEntity<Object> bearer(Object body, String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(token);
        return new HttpEntity<>(body, headers);
    }

    private static String errorCode(ResponseEntity<Map> response) {
        Map<String, Object> error = (Map<String, Object>) response.getBody().get("error");
        return (String) error.get("code");
    }

    private String createKb(long tenant, String token, Map<String, Object> kbBody) {
        ResponseEntity<Map> created = rest.exchange("/api/v1/knowledge-bases", HttpMethod.POST,
                bearer(kbBody, token), Map.class);
        assertEquals(HttpStatus.CREATED, created.getStatusCode(), "创建KB: " + created.getBody());
        return (String) ((Map<String, Object>) created.getBody().get("data")).get("kbId");
    }

    @Test
    void 无激活代次检索返回409() throws Exception {
        long tenant = 990000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        seedTenantAdmin(tenant, "knowledge_base:view", "knowledge_base:create",
                "retrieval:execute");
        String token = login("it_rt_admin_" + tenant);
        Map<String, Object> kbBody = new LinkedHashMap<>();
        kbBody.put("code", "rt-kb");
        kbBody.put("name", "检索KB");
        kbBody.put("profileVersion", "v1");
        kbBody.put("profileHash", SHA);
        String kbId = createKb(tenant, token, kbBody);

        ResponseEntity<Map> response = rest.exchange(
                "/api/v1/knowledge-bases/" + kbId + "/search", HttpMethod.POST,
                bearer(Map.of("query", "怎么报销", "mode", "execute"), token), Map.class);
        assertEquals(HttpStatus.CONFLICT, response.getStatusCode(),
                "无激活代次应 409: " + response.getBody());
        assertEquals("KB_RETRIEVAL_GENERATION_UNAVAILABLE", errorCode(response));
    }

    @Test
    void 空授权集合检索返回403() throws Exception {
        long tenant = 991000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        seedTenantAdmin(tenant, "knowledge_base:view", "knowledge_base:create",
                "knowledge_base:update", "retrieval:execute");
        String token = login("it_rt_admin_" + tenant);
        Map<String, Object> kbBody = new LinkedHashMap<>();
        kbBody.put("code", "rt-kb2");
        kbBody.put("name", "检索KB2");
        kbBody.put("profileVersion", "v1");
        kbBody.put("profileHash", SHA);
        String kbId = createKb(tenant, token, kbBody);

        // 激活代次（无文档 → 授权集合为空）
        Map<String, Object> genBody = new LinkedHashMap<>();
        genBody.put("generationId", "gen-1");
        genBody.put("expectedGenerationRevision", 0);
        ResponseEntity<Map> activated = rest.exchange(
                "/api/v1/knowledge-bases/" + kbId + "/active-generation", HttpMethod.POST,
                bearer(genBody, token), Map.class);
        assertEquals(HttpStatus.OK, activated.getStatusCode(), "激活: " + activated.getBody());

        ResponseEntity<Map> response = rest.exchange(
                "/api/v1/knowledge-bases/" + kbId + "/search", HttpMethod.POST,
                bearer(Map.of("query", "怎么报销"), token), Map.class);
        assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode(),
                "空授权集合应 403: " + response.getBody());
        assertEquals("KB_RETRIEVAL_EMPTY_AUTHORIZATION", errorCode(response));
    }

    @Test
    void 无检索权限被拒403() throws Exception {
        long tenant = 992000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        seedTenantAdmin(tenant, "knowledge_base:view");
        String token = login("it_rt_admin_" + tenant);
        ResponseEntity<Map> response = rest.exchange(
                "/api/v1/knowledge-bases/1/search", HttpMethod.POST,
                bearer(Map.of("query", "q"), token), Map.class);
        assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode(), "缺 retrieval:execute 应 403");
    }
}