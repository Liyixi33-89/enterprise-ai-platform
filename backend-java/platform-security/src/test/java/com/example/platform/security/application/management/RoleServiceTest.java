package com.example.platform.security.application.management;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.security.domain.management.DuplicateRoleCodeException;
import com.example.platform.security.domain.management.RoleRepository;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * RoleService 单元测试（PRD-01 §4.2；AUTH-SPEC-001 §14 role:*）。
 */
class RoleServiceTest {

    private static final long TENANT = 100001L;

    private static final class FakeRepo implements RoleRepository {
        final Map<Long, RoleView> roles = new LinkedHashMap<>();
        final Map<Long, List<String>> perms = new LinkedHashMap<>();
        final List<String> catalog = new ArrayList<>(List.of("tenant:view", "agent:execute"));
        long seq = 1;
        boolean duplicateOnInsert;

        @Override
        public boolean existsByCode(long tenantId, String code) {
            return roles.values().stream().anyMatch(r -> r.code().equals(code));
        }

        @Override
        public Optional<RoleView> findById(long tenantId, long roleId) {
            return Optional.ofNullable(roles.get(roleId));
        }

        @Override
        public List<RoleView> list(long tenantId, int limit, int offset) {
            return roles.values().stream().skip(offset).limit(limit).toList();
        }

        @Override
        public long count(long tenantId) {
            return roles.size();
        }

        @Override
        public long insert(RoleInsert insertion) {
            if (duplicateOnInsert) {
                throw new DuplicateRoleCodeException("dup");
            }
            long id = seq++;
            roles.put(id, new RoleView(id, insertion.code(), insertion.name(),
                    insertion.description(), "ACTIVE", false));
            perms.put(id, new ArrayList<>());
            return id;
        }

        @Override
        public List<String> listPermissions(long tenantId, long roleId) {
            return List.copyOf(perms.getOrDefault(roleId, List.of()));
        }

        @Override
        public boolean permissionExists(long tenantId, String code) {
            return catalog.contains(code);
        }

        @Override
        public int grantPermission(long tenantId, long roleId, String permissionCode) {
            List<String> list = perms.computeIfAbsent(roleId, k -> new ArrayList<>());
            if (!list.contains(permissionCode)) {
                list.add(permissionCode);
            }
            return 1;
        }

        @Override
        public int revokePermission(long tenantId, long roleId, String permissionCode) {
            List<String> list = perms.get(roleId);
            return list != null && list.remove(permissionCode) ? 1 : 0;
        }
    }

    private static RoleService service(FakeRepo repo) {
        return new RoleService(repo);
    }

    @Test
    void 创建角色成功() {
        FakeRepo repo = new FakeRepo();
        RoleService.RoleView view = service(repo).create(TENANT,
                new RoleService.CreateRoleCommand("DATA_ANALYST", "数据分析员", "desc"));
        assertEquals("DATA_ANALYST", view.code());
        assertEquals("数据分析员", view.name());
        assertEquals("ACTIVE", view.status());
        assertTrue(view.permissions().isEmpty());
    }

    @Test
    void 重复角色编码返回409() {
        FakeRepo repo = new FakeRepo();
        service(repo).create(TENANT, new RoleService.CreateRoleCommand("DATA_ANALYST", "x", ""));
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service(repo).create(TENANT,
                        new RoleService.CreateRoleCommand("DATA_ANALYST", "y", "")));
        assertEquals(ErrorCode.COMMON_STATE_CONFLICT, ex.code());
        assertEquals(409, ex.httpStatus());
    }

    @Test
    void 非法编码或空名称返回400() {
        FakeRepo repo = new FakeRepo();
        assertThrows(PlatformException.class, () -> service(repo).create(TENANT,
                new RoleService.CreateRoleCommand("bad code!", "x", "")));
        assertThrows(PlatformException.class, () -> service(repo).create(TENANT,
                new RoleService.CreateRoleCommand("VALID_CODE", " ", "")));
    }

    @Test
    void 授予权限仅接受目录内权限码() {
        FakeRepo repo = new FakeRepo();
        RoleService.RoleView role = service(repo).create(TENANT,
                new RoleService.CreateRoleCommand("DATA_ANALYST", "x", ""));
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service(repo).grantPermissions(TENANT, Long.parseLong(role.roleId()),
                        List.of("not:a_permission")));
        assertEquals(ErrorCode.COMMON_SCHEMA_INVALID, ex.code());

        RoleService.RoleView granted = service(repo).grantPermissions(TENANT,
                Long.parseLong(role.roleId()), List.of("tenant:view", "agent:execute"));
        assertTrue(granted.permissions().containsAll(List.of("tenant:view", "agent:execute")));
    }

    @Test
    void 撤销权限() {
        FakeRepo repo = new FakeRepo();
        RoleService.RoleView role = service(repo).create(TENANT,
                new RoleService.CreateRoleCommand("DATA_ANALYST", "x", ""));
        long roleId = Long.parseLong(role.roleId());
        service(repo).grantPermissions(TENANT, roleId, List.of("tenant:view"));
        RoleService.RoleView after = service(repo).revokePermission(TENANT, roleId, "tenant:view");
        assertTrue(after.permissions().isEmpty());
    }

    @Test
    void 系统内置角色不可授予权限() {
        FakeRepo repo = new FakeRepo();
        long id = 99;
        repo.roles.put(id, new RoleRepository.RoleView(id, "TENANT_ADMIN", "企业管理员",
                "", "ACTIVE", true));
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service(repo).grantPermissions(TENANT, id, List.of("tenant:view")));
        assertEquals(ErrorCode.COMMON_STATE_CONFLICT, ex.code());
    }

    @Test
    void 角色不存在返回404() {
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service(new FakeRepo()).get(TENANT, 999L));
        assertEquals(ErrorCode.COMMON_RESOURCE_NOT_FOUND, ex.code());
    }
}