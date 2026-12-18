package com.example.platform.security.application.management;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.security.domain.management.DuplicateRoleCodeException;
import com.example.platform.security.domain.management.RoleRepository;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 角色管理用例（PRD-01 §4.2；AUTH-SPEC-001 §14 role:* 动作）。
 *
 * <p>规则：
 * <ul>
 *   <li>创建角色：code 租户内唯一（重复 409 COMMON_STATE_CONFLICT）、name 必填、code 大写字母/数字/下划线；</li>
 *   <li>角色权限：仅授予租户权限目录中 ACTIVE 的权限码（不存在 → 422 COMMON_SCHEMA_INVALID）；</li>
 *   <li>系统内置角色（is_system）不可授予/撤销权限（保护默认角色）；</li>
 *   <li>租户上下文来自已认证主体，不来自请求体自报。</li>
 * </ul>
 */
public class RoleService {

    private static final Pattern CODE_PATTERN = Pattern.compile("^[A-Za-z][A-Za-z0-9_]{1,63}$");

    private final RoleRepository repository;

    public RoleService(RoleRepository repository) {
        this.repository = Objects.requireNonNull(repository, "repository");
    }

    @Transactional
    public RoleView create(long tenantId, CreateRoleCommand command) {
        if (command.code() == null || !CODE_PATTERN.matcher(command.code()).matches()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "code must match [A-Za-z][A-Za-z0-9_]{1,63}.");
        }
        if (command.name() == null || command.name().isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "name must not be blank.");
        }
        if (repository.existsByCode(tenantId, command.code())) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Role code already exists.");
        }
        long id;
        try {
            id = repository.insert(new RoleRepository.RoleInsert(
                    tenantId, command.code(), command.name(),
                    command.description() == null ? "" : command.description()));
        } catch (DuplicateRoleCodeException duplicate) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Role code already exists.");
        }
        RoleRepository.RoleView view = repository.findById(tenantId, id)
                .orElseThrow(() -> new IllegalStateException("inserted role not found: " + id));
        return toView(view, List.of());
    }

    public List<RoleView> list(long tenantId, int page, int size) {
        validatePage(page, size);
        int offset = (page - 1) * size;
        List<RoleView> out = new ArrayList<>();
        for (RoleRepository.RoleView role : repository.list(tenantId, size, offset)) {
            out.add(toView(role, repository.listPermissions(tenantId, role.id())));
        }
        return out;
    }

    public long count(long tenantId) {
        return repository.count(tenantId);
    }

    public RoleView get(long tenantId, long roleId) {
        RoleRepository.RoleView role = repository.findById(tenantId, roleId)
                .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "Role not found."));
        return toView(role, repository.listPermissions(tenantId, roleId));
    }

    @Transactional
    public RoleView grantPermissions(long tenantId, long roleId, List<String> permissionCodes) {
        RoleRepository.RoleView role = repository.findById(tenantId, roleId)
                .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "Role not found."));
        if (role.systemRole()) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "System role permissions cannot be modified.");
        }
        List<String> safe = permissionCodes == null ? List.of() : permissionCodes;
        for (String code : safe) {
            if (code == null || code.isBlank() || !repository.permissionExists(tenantId, code)) {
                throw new PlatformException(ErrorCode.COMMON_SCHEMA_INVALID, 422,
                        "Permission code not in catalog: " + code);
            }
        }
        for (String code : safe) {
            repository.grantPermission(tenantId, roleId, code);
        }
        return toView(role, repository.listPermissions(tenantId, roleId));
    }

    @Transactional
    public RoleView revokePermission(long tenantId, long roleId, String permissionCode) {
        RoleRepository.RoleView role = repository.findById(tenantId, roleId)
                .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "Role not found."));
        if (role.systemRole()) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "System role permissions cannot be modified.");
        }
        if (permissionCode == null || permissionCode.isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "permissionCode must not be blank.");
        }
        repository.revokePermission(tenantId, roleId, permissionCode);
        return toView(role, repository.listPermissions(tenantId, roleId));
    }

    private static void validatePage(int page, int size) {
        if (page < 1 || size < 1 || size > 100) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "page must be >= 1 and size in [1,100].");
        }
    }

    private static RoleView toView(RoleRepository.RoleView role, List<String> permissions) {
        return new RoleView(String.valueOf(role.id()), role.code(), role.name(),
                role.description(), role.status(), role.systemRole(), permissions);
    }

    /** 创建角色命令。 */
    public record CreateRoleCommand(String code, String name, String description) {
    }

    /** 角色视图（id 为字符串；含权限码集合）。 */
    public record RoleView(String roleId, String code, String name, String description,
                           String status, boolean systemRole, List<String> permissions) {
    }
}