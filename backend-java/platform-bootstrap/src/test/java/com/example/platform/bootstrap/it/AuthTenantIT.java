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
import java.sql.Statement;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M1.2 / 租户 CRUD 端到端集成测试（真实 PostgreSQL）。
 *
 * <p>覆盖（真实 HTTP + 真实 PG + 真实 JWT + 真实 MyBatis）：
 * <ol>
 *   <li>POST /api/v1/auth/login（平台管理员，BCrypt 校验）→ accessToken + user；</li>
 *   <li>GET /api/v1/auth/me（Bearer）→ 当前用户与权限；无令牌 → 401；</li>
 *   <li>POST /api/v1/tenants → 201，初始状态 PENDING，租户行落库；</li>
 *   <li>GET /api/v1/tenants/{id} 与 GET /api/v1/tenants → 查询可见；</li>
 *   <li>重复 code → 409 TENANT_ALREADY_EXISTS；缺必填字段 → 422 COMMON_SCHEMA_INVALID；</li>
 *   <li>审计：ai_audit_log 存在 tenant:create SUCCESS 记录；</li>
 *   <li>默认管理配置：新租户 6 个系统角色 + 权限目录实例化（136 条）+ 角色权限绑定；</li>
 *   <li>越权：新租户的普通员工尝试创建租户 → 403 ACCESS_DENIED；</li>
 *   <li>错密码 → 401 UNAUTHORIZED。</li>
 * </ol>
 *
 * <p>⚠️ 类名以 IT 结尾，默认 surefire 不拾取；需显式运行（见 verify.py / 开发任务清单.md）。
 * 环境：本机 / WSL PostgreSQL（默认 127.0.0.1:15437/platform_it_db，trust 认证）。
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
class AuthTenantIT {

    private static final String URL =
            "jdbc:postgresql://127.0.0.1:15437/platform_it_db?user=postgres";
    private static final String ADMIN_USERNAME = "it_platform_admin";
    private static final String ADMIN_PASSWORD = "ItAdminPass!2026";

    private static final BCryptPasswordHasher HASHER = new BCryptPasswordHasher();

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

    private static long seedPlatformAdminUser() throws Exception {
        String hash = HASHER.hash(ADMIN_PASSWORD);
        try (Connection c = DriverManager.getConnection(URL)) {
            c.setAutoCommit(true);
            Long existing = queryLong(c,
                    "SELECT id FROM sys_user WHERE LOWER(username) = LOWER(?)", ADMIN_USERNAME);
            long userId;
            if (existing != null) {
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE sys_user SET password_hash = ?, status = 'ACTIVE' WHERE id = ?")) {
                    ps.setString(1, hash);
                    ps.setLong(2, existing);
                    ps.executeUpdate();
                }
                userId = existing;
            } else {
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO sys_user (username, display_name, email, password_hash, status) "
                                + "VALUES (?, 'IT Platform Admin', 'it-platform-admin@test.local', ?, 'ACTIVE') "
                                + "RETURNING id")) {
                    ps.setString(1, ADMIN_USERNAME);
                    ps.setString(2, hash);
                    try (ResultSet rs = ps.executeQuery()) {
                        rs.next();
                        userId = rs.getLong(1);
                    }
                }
            }
            // 平台管理员的成员关系挂在系统租户 id=0（承载 PLATFORM_ADMIN 平台角色）
            ensureMember(c, 0L, userId);
            Long roleId = ensureAssignPlatformAdminRole(c, userId);
            ensureRolePermissions(c, roleId);
            return userId;
        }
    }

    private static void ensureMember(Connection c, long tenantId, long userId) throws Exception {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO sys_tenant_member (tenant_id, user_id, status) "
                        + "VALUES (?, ?, 'ACTIVE') ON CONFLICT (tenant_id, user_id) DO UPDATE SET status = 'ACTIVE'")) {
            ps.setLong(1, tenantId);
            ps.setLong(2, userId);
            ps.executeUpdate();
        }
    }

    private static long ensureAssignPlatformAdminRole(Connection c, long userId) throws Exception {
        Long roleId = queryLong(c,
                "SELECT id FROM sys_role WHERE tenant_id = 0 AND code = 'PLATFORM_ADMIN'");
        if (roleId == null) {
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO sys_role (tenant_id, code, name, status, is_system) "
                            + "VALUES (0, 'PLATFORM_ADMIN', '平台管理员', 'ACTIVE', TRUE) RETURNING id")) {
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    roleId = rs.getLong(1);
                }
            }
        }
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO sys_user_role (tenant_id, user_id, role_id) VALUES (0, ?, ?) "
                        + "ON CONFLICT (tenant_id, user_id, role_id) DO NOTHING")) {
            ps.setLong(1, userId);
            ps.setLong(2, roleId);
            ps.executeUpdate();
        }
        return roleId;
    }

    private static void ensureRolePermissions(Connection c, long roleId) throws Exception {
        for (String code : List.of("tenant:create", "tenant:view", "tenant:update")) {
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO sys_role_permission (tenant_id, role_id, permission_id) "
                            + "SELECT p.tenant_id, ?, p.id FROM sys_permission p "
                            + "WHERE p.tenant_id = 0 AND p.code = ? "
                            + "ON CONFLICT (tenant_id, role_id, permission_id) DO NOTHING")) {
                ps.setLong(1, roleId);
                ps.setString(2, code);
                ps.executeUpdate();
            }
        }
    }

    private static Long queryLong(Connection c, String sql, Object... args) throws Exception {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) {
                ps.setObject(i + 1, args[i]);
            }
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : null;
            }
        }
    }

    private static long queryLong(Connection c, String sql) throws Exception {
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private String login(String username, String password) {
        ResponseEntity<Map> response = rest.postForEntity(
                "/api/v1/auth/login",
                json(Map.of("username", username, "password", password)),
                Map.class);
        assertEquals(HttpStatus.OK, response.getStatusCode(), "登录应成功: " + response.getBody());
        Map<String, Object> data = (Map<String, Object>) response.getBody().get("data");
        assertNotNull(data);
        return (String) data.get("accessToken");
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

    private static Map<String, Object> tenantPayload(String code) {
        return Map.of(
                "code", code,
                "name", "新租户示例",
                "contact", "张三",
                "contactEmail", "admin@" + code + ".example.com",
                "tenantType", "ENTERPRISE",
                "timezone", "Asia/Shanghai");
    }

    // ------------------------------------------------------------------ 用例

    @Test
    void 登录_当前用户_创建租户_查询_审计_默认配置_全链路() throws Exception {
        long adminUserId = seedPlatformAdminUser();
        String token = login(ADMIN_USERNAME, ADMIN_PASSWORD);

        // ---- /auth/me
        ResponseEntity<Map> me = rest.exchange("/api/v1/auth/me", HttpMethod.GET,
                bearer(null, token), Map.class);
        assertEquals(HttpStatus.OK, me.getStatusCode());
        Map<String, Object> meData = (Map<String, Object>) me.getBody().get("data");
        assertEquals(String.valueOf(adminUserId), meData.get("userId"));
        assertEquals("0", meData.get("tenantId"));
        assertTrue(((List<?>) meData.get("roles")).contains("PLATFORM_ADMIN"));
        assertTrue(((List<?>) meData.get("permissions")).contains("tenant:create"));

        // ---- /auth/me 无令牌 → 401
        ResponseEntity<Map> noAuth = rest.getForEntity("/api/v1/auth/me", Map.class);
        assertEquals(HttpStatus.UNAUTHORIZED, noAuth.getStatusCode());

        // ---- 错密码 → 401 UNAUTHORIZED
        ResponseEntity<Map> badLogin = rest.postForEntity(
                "/api/v1/auth/login",
                json(Map.of("username", ADMIN_USERNAME, "password", "wrong-password")),
                Map.class);
        assertEquals(HttpStatus.UNAUTHORIZED, badLogin.getStatusCode());
        assertEquals("UNAUTHORIZED", errorCode(badLogin));

        // ---- POST /api/v1/tenants
        String code = "acme-it-" + System.nanoTime() % 100000000L;
        ResponseEntity<Map> created = rest.exchange("/api/v1/tenants", HttpMethod.POST,
                bearer(tenantPayload(code), token), Map.class);
        assertEquals(HttpStatus.CREATED, created.getStatusCode(), "创建租户应 201: " + created.getBody());
        Map<String, Object> tenant = (Map<String, Object>) created.getBody().get("data");
        String tenantId = (String) tenant.get("tenantId");
        assertNotNull(tenantId);
        assertEquals(code, tenant.get("code"));
        assertEquals("PENDING", tenant.get("status"), "新租户初始状态必须为 PENDING");

        // ---- GET /api/v1/tenants/{id}
        ResponseEntity<Map> got = rest.exchange("/api/v1/tenants/" + tenantId, HttpMethod.GET,
                bearer(null, token), Map.class);
        assertEquals(HttpStatus.OK, got.getStatusCode());
        Map<String, Object> gotData = (Map<String, Object>) got.getBody().get("data");
        assertEquals(code, gotData.get("code"));
        assertEquals("PENDING", gotData.get("status"));

        // ---- GET /api/v1/tenants（分页）
        ResponseEntity<Map> page = rest.exchange("/api/v1/tenants?page=1&size=100", HttpMethod.GET,
                bearer(null, token), Map.class);
        assertEquals(HttpStatus.OK, page.getStatusCode(), "分页查询应 200: " + page.getBody());
        Map<String, Object> pageData = (Map<String, Object>) page.getBody().get("data");
        assertTrue(((List<?>) pageData.get("items")).stream()
                        .anyMatch(i -> code.equals(((Map<?, ?>) i).get("code"))),
                "列表应包含新建租户");

        // ---- 重复 code → 409 TENANT_ALREADY_EXISTS
        ResponseEntity<Map> duplicate = rest.exchange("/api/v1/tenants", HttpMethod.POST,
                bearer(tenantPayload(code), token), Map.class);
        assertEquals(HttpStatus.CONFLICT, duplicate.getStatusCode());
        assertEquals("TENANT_ALREADY_EXISTS", errorCode(duplicate));

        // ---- 缺必填字段 → 422 COMMON_SCHEMA_INVALID + details.errors
        ResponseEntity<Map> invalid = rest.exchange("/api/v1/tenants", HttpMethod.POST,
                bearer(Map.of("name", "缺 code"), token), Map.class);
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, invalid.getStatusCode());
        assertEquals("COMMON_SCHEMA_INVALID", errorCode(invalid));
        Map<String, Object> errBody = (Map<String, Object>) invalid.getBody().get("error");
        Map<String, Object> details = (Map<String, Object>) errBody.get("details");
        assertTrue(((List<?>) details.get("errors")).size() >= 1, "422 应含字段级错误");

        try (Connection c = DriverManager.getConnection(URL)) {
            // ---- 落库断言
            assertEquals("PENDING", queryString(c,
                    "SELECT status FROM sys_tenant WHERE code = ?", code));
            assertEquals(adminUserId, queryLong(c,
                    "SELECT created_by FROM sys_tenant WHERE code = ?", code));
            assertNotNull(queryString(c,
                    "SELECT policy_json::text FROM sys_tenant WHERE code = ?", code));

            // ---- 审计：ai_audit_log 存在 tenant:create SUCCESS 记录
            long auditCount = queryLong(c,
                    "SELECT count(*) FROM ai_audit_log WHERE tenant_id = ? AND action_code = 'tenant:create' "
                            + "AND resource_type = 'TENANT' AND resource_id = ? AND result = 'SUCCESS' "
                            + "AND actor_id = ? AND trace_id IS NOT NULL",
                    Long.parseLong(tenantId), tenantId, adminUserId);
            assertEquals(1, auditCount, "租户创建必须有审计记录");

            // ---- 默认管理配置：6 个系统角色 + 权限目录实例化 + 角色权限绑定
            long roles = queryLong(c,
                    "SELECT count(*) FROM sys_role WHERE tenant_id = ? AND is_system = TRUE",
                    Long.parseLong(tenantId));
            assertEquals(6, roles, "新租户应有 6 个默认系统角色");
            long permissions = queryLong(c,
                    "SELECT count(*) FROM sys_permission WHERE tenant_id = ?",
                    Long.parseLong(tenantId));
            assertEquals(136, permissions, "新租户应实例化 136 条权限目录");
            long grants = queryLong(c,
                    "SELECT count(*) FROM sys_role_permission WHERE tenant_id = ?",
                    Long.parseLong(tenantId));
            assertTrue(grants >= 20, "默认角色应有权限绑定，实际=" + grants);

            // ---- 越权：新租户的普通员工创建租户 → 403 ACCESS_DENIED
            long employeeUser = createEmployee(c, Long.parseLong(tenantId), "it_employee_" + code);
            ensureMember(c, Long.parseLong(tenantId), employeeUser);
            Long employeeRole = queryLong(c,
                    "SELECT id FROM sys_role WHERE tenant_id = ? AND code = 'EMPLOYEE'",
                    Long.parseLong(tenantId));
            assertNotNull(employeeRole, "新租户应有默认 EMPLOYEE 角色");
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO sys_user_role (tenant_id, user_id, role_id) VALUES (?, ?, ?) "
                            + "ON CONFLICT (tenant_id, user_id, role_id) DO NOTHING")) {
                ps.setLong(1, Long.parseLong(tenantId));
                ps.setLong(2, employeeUser);
                ps.setLong(3, employeeRole);
                ps.executeUpdate();
            }
            String employeePassword = "EmployeePass!2026";
            try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE sys_user SET password_hash = ? WHERE id = ?")) {
                ps.setString(1, HASHER.hash(employeePassword));
                ps.setLong(2, employeeUser);
                ps.executeUpdate();
            }
            // PENDING 租户不可用：员工登录被拒（PRD01-004 规则 4：未启用前不能使用 AI 业务）
            ResponseEntity<Map> pendingLogin = rest.postForEntity(
                    "/api/v1/auth/login",
                    json(Map.of("username", "it_employee_" + code, "password", employeePassword)),
                    Map.class);
            assertEquals(HttpStatus.FORBIDDEN, pendingLogin.getStatusCode(),
                    "PENDING 租户成员不得登录: " + pendingLogin.getBody());
            assertEquals("ACCESS_DENIED", errorCode(pendingLogin));

            // 模拟初始化完成：租户 PENDING → ACTIVE（初始化流程本身属后续任务卡）
            try (PreparedStatement ps = c.prepareStatement(
                    "UPDATE sys_tenant SET status = 'ACTIVE' WHERE id = ?")) {
                ps.setLong(1, Long.parseLong(tenantId));
                ps.executeUpdate();
            }

            ResponseEntity<Map> employeeLogin = rest.postForEntity(
                    "/api/v1/auth/login",
                    json(Map.of("username", "it_employee_" + code, "password", employeePassword)),
                    Map.class);
            assertEquals(HttpStatus.OK, employeeLogin.getStatusCode(),
                    "员工登录应成功: " + employeeLogin.getBody());
            String employeeToken = (String) ((Map<String, Object>) employeeLogin.getBody().get("data"))
                    .get("accessToken");

            ResponseEntity<Map> forbidden = rest.exchange("/api/v1/tenants", HttpMethod.POST,
                    bearer(tenantPayload(code + "-x"), employeeToken), Map.class);
            assertEquals(HttpStatus.FORBIDDEN, forbidden.getStatusCode(), "无 tenant:create 权限应 403");
            assertEquals("ACCESS_DENIED", errorCode(forbidden));
        }
    }

    private static long createEmployee(Connection c, long tenantId, String username) throws Exception {
        String hash = HASHER.hash("EmployeePass!2026");
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO sys_user (username, display_name, email, password_hash, status) "
                        + "VALUES (?, 'IT Employee', ?, ?, 'ACTIVE') RETURNING id")) {
            ps.setString(1, username);
            ps.setString(2, username + "@test.local");
            ps.setString(3, hash);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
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

    private static String errorCode(ResponseEntity<Map> response) {
        Map<String, Object> error = (Map<String, Object>) response.getBody().get("error");
        return (String) error.get("code");
    }
}