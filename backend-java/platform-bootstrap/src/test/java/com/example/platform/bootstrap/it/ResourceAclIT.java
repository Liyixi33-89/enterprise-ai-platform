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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * 资源 ACL 管理端点端到端集成测试（GET/PUT /api/v1/resources/{type}/{id}/acl）。
 *
 * <p>真实 PostgreSQL + 真实 HTTP + 真实 JWT + 真实 MyBatis。
 * 覆盖：GET 初始空视图 + ETag、PUT 缺 If-Match 428、PUT 成功插入并返回 ETag、
 * GET 读回条目、PUT If-Match 不匹配 412、PUT 整体替换（删/改/增）、主体不存在 400、
 * 禁止自授 403、type 白名单外 400、ACL 变更递增租户 authorization_epoch 与用户 auth_epoch。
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
                "platform.security.jwt-secret=it-secret-key-0123456789abcdef0123456789abcdef"
        })
class ResourceAclIT {

    /** 租户 ID 序列（高位基准 + 进程内自增），避免多次运行/多次调用碰撞。 */
    private static final java.util.concurrent.atomic.AtomicLong TENANT_SEQ = new java.util.concurrent.atomic.AtomicLong(
            Math.abs(java.util.concurrent.ThreadLocalRandom.current().nextLong())
                    % 999_000L + 1);


    private static final String URL =
            "jdbc:postgresql://127.0.0.1:15437/platform_it_db?user=postgres";
    private static final BCryptPasswordHasher HASHER = new BCryptPasswordHasher();
    private static final String PASSWORD = "AclPass!2026";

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

    // ------------------------------------------------------------------ 夹具

    private static long seedTenant(long tenant) throws Exception {
        try (Connection c = DriverManager.getConnection(URL); var st = c.createStatement()) {
            st.execute("INSERT INTO sys_tenant (id, code, name, contact_name, contact_email, "
                    + "tenant_type, default_timezone, created_by, status, policy_json) VALUES ("
                    + tenant + ", 'it-acl-" + tenant + "', 'IT ACL', 'IT', 'it@test.local', "
                    + "'ENTERPRISE', 'UTC', 0, 'ACTIVE', '{}'::jsonb)");
        }
        // 管理员：role:view + role:update 权限
        long admin = tenant + 1;
        long role = tenant + 2;
        long permView = tenant + 3;
        long permUpdate = tenant + 4;
        String hash = HASHER.hash(PASSWORD);
        try (Connection c = DriverManager.getConnection(URL)) {
            insertUser(c, admin, "it_acl_admin_" + tenant, hash);
            try (var st = c.createStatement()) {
                st.execute("INSERT INTO sys_tenant_member (tenant_id, user_id, status) VALUES ("
                        + tenant + ", " + admin + ", 'ACTIVE')");
                st.execute("INSERT INTO sys_role (id, tenant_id, code, name, status) VALUES ("
                        + role + ", " + tenant + ", 'IT_ACL_ADMIN_" + tenant + "', 'IT', 'ACTIVE')");
                st.execute("INSERT INTO sys_permission (id, tenant_id, code, name, action, resource_type, "
                        + "risk_level, status) VALUES (" + permView + ", " + tenant + ", 'role:view', "
                        + "'查看角色', 'view', 'role', 'LOW', 'ACTIVE')");
                st.execute("INSERT INTO sys_permission (id, tenant_id, code, name, action, resource_type, "
                        + "risk_level, status) VALUES (" + permUpdate + ", " + tenant + ", 'role:update', "
                        + "'修改角色', 'update', 'role', 'HIGH', 'ACTIVE')");
                st.execute("INSERT INTO sys_role_permission (tenant_id, role_id, permission_id) VALUES ("
                        + tenant + ", " + role + ", " + permView + ")");
                st.execute("INSERT INTO sys_role_permission (tenant_id, role_id, permission_id) VALUES ("
                        + tenant + ", " + role + ", " + permUpdate + ")");
                st.execute("INSERT INTO sys_user_role (tenant_id, user_id, role_id) VALUES ("
                        + tenant + ", " + admin + ", " + role + ")");
                // 第二个用户（被授予 ACL 的主体）
                insertUser(c, tenant + 5, "it_acl_user_" + tenant, hash);
                st.execute("INSERT INTO sys_tenant_member (tenant_id, user_id, status) VALUES ("
                        + tenant + ", " + (tenant + 5) + ", 'ACTIVE')");
            }
        }
        return admin;
    }

    private static void insertUser(Connection c, long id, String username, String hash) throws Exception {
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

    private static Map<String, Object> entry(String subjectType, long subjectId, String effect) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("subjectType", subjectType);
        e.put("subjectId", String.valueOf(subjectId));
        e.put("permissionCode", "retrieval:execute");
        e.put("effect", effect);
        e.put("status", "ACTIVE");
        return e;
    }

    // ------------------------------------------------------------------ 用例

    @Test
    void ACL查询与整体替换与IfMatch与epoch全链路() throws Exception {
        long tenant = 950000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        long admin = seedTenant(tenant);
        long targetUser = tenant + 5;
        String token = login("it_acl_admin_" + tenant);

        try (Connection c = DriverManager.getConnection(URL)) {
            long authEpochBefore = Long.parseLong(queryString(c,
                    "SELECT auth_epoch FROM sys_user WHERE id = ?", targetUser));
            long tenantEpochBefore = Long.parseLong(queryString(c,
                    "SELECT authorization_epoch FROM sys_tenant WHERE id = ?", tenant));

            // ---- GET 初始空视图
            ResponseEntity<Map> initial = rest.exchange(
                    "/api/v1/resources/tools/300001/acl", HttpMethod.GET,
                    bearer(null, token, null), Map.class);
            assertEquals(HttpStatus.OK, initial.getStatusCode(), "GET 应 200: " + initial.getBody());
            Map<String, Object> data = (Map<String, Object>) initial.getBody().get("data");
            assertEquals("tools", data.get("type"));
            assertEquals("300001", data.get("resourceId"));
            assertEquals(0, ((List<?>) data.get("entries")).size());
            String etag0 = initial.getHeaders().getETag();
            assertNotNull(etag0);
            assertEquals("\"acl-0\"", etag0);

            // ---- PUT 缺 If-Match → 428
            ResponseEntity<Map> noPre = rest.exchange(
                    "/api/v1/resources/tools/300001/acl", HttpMethod.PUT,
                    bearer(Map.of("entries", List.of(entry("USER", targetUser, "ALLOW"))), token, null),
                    Map.class);
            assertEquals(HttpStatus.PRECONDITION_REQUIRED, noPre.getStatusCode());
            assertEquals("COMMON_PRECONDITION_REQUIRED", errorCode(noPre));

            // ---- PUT If-Match 不匹配 → 412
            ResponseEntity<Map> mismatch = rest.exchange(
                    "/api/v1/resources/tools/300001/acl", HttpMethod.PUT,
                    bearer(Map.of("entries", List.of(entry("USER", targetUser, "ALLOW"))),
                            token, "\"acl-99\""),
                    Map.class);
            assertEquals(HttpStatus.PRECONDITION_FAILED, mismatch.getStatusCode());
            assertEquals("COMMON_VERSION_MISMATCH", errorCode(mismatch));

            // ---- PUT 成功插入（ROLE 主体不涉及自授）
            ResponseEntity<Map> put = rest.exchange(
                    "/api/v1/resources/tools/300001/acl", HttpMethod.PUT,
                    bearer(Map.of("entries", List.of(entry("USER", targetUser, "ALLOW"))),
                            token, etag0),
                    Map.class);
            assertEquals(HttpStatus.OK, put.getStatusCode(), "PUT 应 200: " + put.getBody());
            String etag1 = put.getHeaders().getETag();
            assertNotNull(etag1);
            Map<String, Object> putData = (Map<String, Object>) put.getBody().get("data");
            List<Map<String, Object>> entries = (List<Map<String, Object>>) putData.get("entries");
            assertEquals(1, entries.size());
            assertEquals("USER", entries.get(0).get("subjectType"));
            assertEquals(String.valueOf(targetUser), entries.get(0).get("subjectId"));
            assertEquals("ALLOW", entries.get(0).get("effect"));

            // ---- GET 读回
            ResponseEntity<Map> got = rest.exchange(
                    "/api/v1/resources/tools/300001/acl", HttpMethod.GET,
                    bearer(null, token, null), Map.class);
            assertEquals(HttpStatus.OK, got.getStatusCode());
            assertEquals(etag1, got.getHeaders().getETag());
            assertEquals(1, ((List<?>) ((Map<String, Object>) got.getBody().get("data"))
                    .get("entries")).size());

            // ---- epoch 递增：租户 authorization_epoch +1、受影响用户 auth_epoch +1
            long authEpochAfter = Long.parseLong(queryString(c,
                    "SELECT auth_epoch FROM sys_user WHERE id = ?", targetUser));
            long tenantEpochAfter = Long.parseLong(queryString(c,
                    "SELECT authorization_epoch FROM sys_tenant WHERE id = ?", tenant));
            assertEquals(authEpochBefore + 1, authEpochAfter, "受影响用户 auth_epoch 应递增");
            assertEquals(tenantEpochBefore + 1, tenantEpochAfter, "租户 authorization_epoch 应递增");

            // ---- PUT 整体替换：改为 DENY
            ResponseEntity<Map> replaced = rest.exchange(
                    "/api/v1/resources/tools/300001/acl", HttpMethod.PUT,
                    bearer(Map.of("entries", List.of(entry("USER", targetUser, "DENY"))),
                            token, etag1),
                    Map.class);
            assertEquals(HttpStatus.OK, replaced.getStatusCode());
            List<Map<String, Object>> after = (List<Map<String, Object>>)
                    ((Map<String, Object>) replaced.getBody().get("data")).get("entries");
            assertEquals("DENY", after.get(0).get("effect"));

            // ---- PUT 空条目清空 ACL
            String etag2 = replaced.getHeaders().getETag();
            ResponseEntity<Map> cleared = rest.exchange(
                    "/api/v1/resources/tools/300001/acl", HttpMethod.PUT,
                    bearer(Map.of("entries", List.of()), token, etag2), Map.class);
            // 空 entries 触发 @NotEmpty 校验 → 422 COMMON_SCHEMA_INVALID（整体替换不允许空数组）
            assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, cleared.getStatusCode());
            assertEquals("COMMON_SCHEMA_INVALID", errorCode(cleared));
        }
    }

    @Test
    void ACL负例_白名单外类型_主体不存在_禁止自授() throws Exception {
        long tenant = 960000L * 1000000L + TENANT_SEQ.incrementAndGet() * 1000L;
        long admin = seedTenant(tenant);
        String token = login("it_acl_admin_" + tenant);

        // ---- type 不在白名单 → 400
        ResponseEntity<Map> badType = rest.exchange(
                "/api/v1/resources/orders/300001/acl", HttpMethod.GET,
                bearer(null, token, null), Map.class);
        assertEquals(HttpStatus.BAD_REQUEST, badType.getStatusCode());
        assertEquals("COMMON_INVALID_ARGUMENT", errorCode(badType));

        // ---- 主体不存在（USER 非租户成员）→ 400
        ResponseEntity<Map> badSubject = rest.exchange(
                "/api/v1/resources/agents/300001/acl", HttpMethod.PUT,
                bearer(Map.of("entries", List.of(entry("USER", tenant + 9999, "ALLOW"))),
                        token, "\"acl-0\""),
                Map.class);
        assertEquals(HttpStatus.BAD_REQUEST, badSubject.getStatusCode());
        assertEquals("COMMON_INVALID_ARGUMENT", errorCode(badSubject));

        // ---- 禁止自授（管理员给自己授予 ALLOW）→ 403
        ResponseEntity<Map> selfGrant = rest.exchange(
                "/api/v1/resources/agents/300001/acl", HttpMethod.PUT,
                bearer(Map.of("entries", List.of(entry("USER", admin, "ALLOW"))),
                        token, "\"acl-0\""),
                Map.class);
        assertEquals(HttpStatus.FORBIDDEN, selfGrant.getStatusCode());
        assertEquals("ACCESS_DENIED", errorCode(selfGrant));

        // ---- 未认证 → 401
        ResponseEntity<Map> noAuth = rest.exchange(
                "/api/v1/resources/agents/300001/acl", HttpMethod.GET,
                json(null), Map.class);
        assertEquals(HttpStatus.UNAUTHORIZED, noAuth.getStatusCode());
    }
}