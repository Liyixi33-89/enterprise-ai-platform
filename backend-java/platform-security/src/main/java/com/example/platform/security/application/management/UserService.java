package com.example.platform.security.application.management;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.security.domain.PasswordHasher;
import com.example.platform.security.domain.management.DuplicateUserException;
import com.example.platform.security.domain.management.UserRepository;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 用户管理用例（PRD-01 §4.1；DEC-DB-003 全局身份 + 租户成员拆表；AUTH-SPEC-001 §14 user:* 动作）。
 *
 * <p>规则：
 * <ul>
 *   <li>创建用户：username/email 全局唯一（重复 → 409 COMMON_STATE_CONFLICT）；
 *       password 必填并以 BCrypt 哈希后落库（永不明文）；</li>
 *   <li>创建即建立租户成员关系（ACTIVE）；可选绑定角色（roleCodes 必须已在租户内存在 → 否则 422）；</li>
 *   <li>租户上下文来自已认证主体，不来自请求体自报。</li>
 * </ul>
 */
public class UserService {

    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9_.-]{2,63}$");
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private final UserRepository repository;
    private final PasswordHasher passwordHasher;

    public UserService(UserRepository repository, PasswordHasher passwordHasher) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.passwordHasher = Objects.requireNonNull(passwordHasher, "passwordHasher");
    }

    @Transactional
    public UserView create(long tenantId, CreateUserCommand command) {
        if (command.username() == null || !USERNAME_PATTERN.matcher(command.username()).matches()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "username must match [A-Za-z0-9][A-Za-z0-9_.-]{2,63}.");
        }
        if (command.displayName() == null || command.displayName().isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "displayName must not be blank.");
        }
        if (command.email() != null && !command.email().isBlank()
                && !EMAIL_PATTERN.matcher(command.email()).matches()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "email is invalid.");
        }
        if (command.password() == null || command.password().length() < 8) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "password must be at least 8 characters.");
        }
        if (repository.existsByUsername(command.username())) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Username already exists.");
        }
        if (repository.existsByEmail(command.email())) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Email already exists.");
        }

        List<String> roleCodes = command.roleCodes() == null ? List.of() : command.roleCodes();
        List<Long> roleIds = new ArrayList<>();
        for (String code : roleCodes) {
            long roleId = repository.findRoleIdByCode(tenantId, code)
                    .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_SCHEMA_INVALID, 422,
                            "Role not found in tenant: " + code));
            roleIds.add(roleId);
        }

        long userId;
        try {
            userId = repository.insertUser(new UserRepository.UserInsert(
                    command.username(), command.displayName(),
                    command.email() == null || command.email().isBlank() ? null : command.email(),
                    passwordHasher.hash(command.password())));
        } catch (DuplicateUserException duplicate) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Username or email already exists.");
        }
        repository.insertMember(tenantId, userId);
        for (Long roleId : roleIds) {
            repository.bindRole(tenantId, userId, roleId);
        }
        return toView(userId, command.username(), command.displayName(), command.email(),
                roleCodes);
    }

    public List<UserView> listMembers(long tenantId, int page, int size) {
        if (page < 1 || size < 1 || size > 100) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "page must be >= 1 and size in [1,100].");
        }
        int offset = (page - 1) * size;
        List<UserView> out = new ArrayList<>();
        for (UserRepository.MemberView member : repository.listMembers(tenantId, size, offset)) {
            out.add(toView(member.userId(), member.username(), member.displayName(), member.email(),
                    repository.listRoleCodes(tenantId, member.userId())));
        }
        return out;
    }

    public long countMembers(long tenantId) {
        return repository.countMembers(tenantId);
    }

    public UserView getMember(long tenantId, long userId) {
        UserRepository.MemberView member = repository.findMember(tenantId, userId)
                .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "User not found in tenant."));
        return toView(member.userId(), member.username(), member.displayName(), member.email(),
                repository.listRoleCodes(tenantId, userId));
    }

    /** 给租户成员绑定角色（roleCodes 必须存在）。 */
    @Transactional
    public UserView bindRoles(long tenantId, long userId, List<String> roleCodes) {
        UserRepository.MemberView member = repository.findMember(tenantId, userId)
                .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "User not found in tenant."));
        List<String> safe = roleCodes == null ? List.of() : roleCodes;
        List<Long> roleIds = new ArrayList<>();
        for (String code : safe) {
            long roleId = repository.findRoleIdByCode(tenantId, code)
                    .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_SCHEMA_INVALID, 422,
                            "Role not found in tenant: " + code));
            roleIds.add(roleId);
        }
        for (Long roleId : roleIds) {
            repository.bindRole(tenantId, userId, roleId);
        }
        return toView(member.userId(), member.username(), member.displayName(), member.email(),
                repository.listRoleCodes(tenantId, userId));
    }

    private static UserView toView(long userId, String username, String displayName, String email,
                                   List<String> roleCodes) {
        return new UserView(String.valueOf(userId), username, displayName, email,
                new ArrayList<>(new LinkedHashSet<>(roleCodes)));
    }

    /** 创建用户命令（roleCodes 可选）。 */
    public record CreateUserCommand(String username, String displayName, String email,
                                    String password, List<String> roleCodes) {
    }

    /** 用户视图（id 为字符串；含角色码集合）。 */
    public record UserView(String userId, String username, String displayName, String email,
                           List<String> roles) {
    }
}