package com.example.platform.security.application.management;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.security.domain.PasswordHasher;
import com.example.platform.security.domain.management.DuplicateUserException;
import com.example.platform.security.domain.management.UserRepository;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * UserService 单元测试（PRD-01 §4.1；DEC-DB-003；AUTH-SPEC-001 §14 user:*）。
 */
class UserServiceTest {

    private static final long TENANT = 100001L;
    private static final PasswordHasher HASHER = new PasswordHasher() {
        @Override
        public boolean matches(String rawPassword, String passwordHash) {
            return ("h:" + rawPassword).equals(passwordHash);
        }

        @Override
        public String hash(String rawPassword) {
            return "h:" + rawPassword;
        }
    };

    private static final class FakeRepo implements UserRepository {
        final Map<Long, UserView> users = new LinkedHashMap<>();
        final Map<Long, MemberView> members = new LinkedHashMap<>();
        final Map<Long, List<String>> userRoles = new LinkedHashMap<>();
        final Map<String, Long> roleCodes = new LinkedHashMap<>();
        long seq = 1;
        boolean duplicateOnInsert;
        String lastPasswordHash;

        @Override
        public boolean existsByUsername(String username) {
            return users.values().stream().anyMatch(u -> u.username().equalsIgnoreCase(username));
        }

        @Override
        public boolean existsByEmail(String email) {
            return users.values().stream().anyMatch(u -> u.email() != null
                    && u.email().equalsIgnoreCase(email));
        }

        @Override
        public Optional<UserView> findById(long userId) {
            return Optional.ofNullable(users.get(userId));
        }

        @Override
        public Optional<MemberView> findMember(long tenantId, long userId) {
            return Optional.ofNullable(members.get(userId));
        }

        @Override
        public long insertUser(UserInsert insertion) {
            if (duplicateOnInsert) {
                throw new DuplicateUserException("dup");
            }
            lastPasswordHash = insertion.passwordHash();
            long id = seq++;
            users.put(id, new UserView(id, insertion.username(), insertion.displayName(),
                    insertion.email(), "ACTIVE"));
            return id;
        }

        @Override
        public void insertMember(long tenantId, long userId) {
            UserView u = users.get(userId);
            members.put(userId, new MemberView(u.userId(), u.username(), u.displayName(),
                    u.email(), "ACTIVE"));
        }

        @Override
        public List<MemberView> listMembers(long tenantId, int limit, int offset) {
            return members.values().stream().skip(offset).limit(limit).toList();
        }

        @Override
        public long countMembers(long tenantId) {
            return members.size();
        }

        @Override
        public List<String> listRoleCodes(long tenantId, long userId) {
            return List.copyOf(userRoles.getOrDefault(userId, List.of()));
        }

        @Override
        public Optional<Long> findRoleIdByCode(long tenantId, String code) {
            return Optional.ofNullable(roleCodes.get(code));
        }

        @Override
        public int bindRole(long tenantId, long userId, long roleId) {
            List<String> codes = userRoles.computeIfAbsent(userId, k -> new ArrayList<>());
            roleCodes.forEach((code, id) -> {
                if (id == roleId && !codes.contains(code)) {
                    codes.add(code);
                }
            });
            return 1;
        }
    }

    private static UserService service(FakeRepo repo) {
        return new UserService(repo, HASHER);
    }

    @Test
    void 创建用户哈希密码并建立成员关系() {
        FakeRepo repo = new FakeRepo();
        repo.roleCodes.put("EMPLOYEE", 11L);
        UserService.UserView view = service(repo).create(TENANT,
                new UserService.CreateUserCommand("alice", "Alice", "alice@acme.example.com",
                        "Passw0rd!", List.of("EMPLOYEE")));

        assertEquals("alice", view.username());
        assertEquals("h:Passw0rd!", repo.lastPasswordHash, "密码必须哈希后落库");
        assertTrue(repo.members.containsKey(Long.parseLong(view.userId())), "应建立成员关系");
        assertEquals(List.of("EMPLOYEE"), view.roles());
    }

    @Test
    void 重复用户名或邮箱返回409() {
        FakeRepo repo = new FakeRepo();
        service(repo).create(TENANT, new UserService.CreateUserCommand("alice", "Alice",
                "alice@acme.example.com", "Passw0rd!", List.of()));
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service(repo).create(TENANT, new UserService.CreateUserCommand("alice", "A2",
                        "other@acme.example.com", "Passw0rd!", List.of())));
        assertEquals(ErrorCode.COMMON_STATE_CONFLICT, ex.code());

        PlatformException ex2 = assertThrows(PlatformException.class,
                () -> service(repo).create(TENANT, new UserService.CreateUserCommand("bob", "B",
                        "alice@acme.example.com", "Passw0rd!", List.of())));
        assertEquals(ErrorCode.COMMON_STATE_CONFLICT, ex2.code());
    }

    @Test
    void 非法参数返回400() {
        FakeRepo repo = new FakeRepo();
        assertThrows(PlatformException.class, () -> service(repo).create(TENANT,
                new UserService.CreateUserCommand("ab", "x", null, "Passw0rd!", List.of())));
        assertThrows(PlatformException.class, () -> service(repo).create(TENANT,
                new UserService.CreateUserCommand("alice", " ", null, "Passw0rd!", List.of())));
        assertThrows(PlatformException.class, () -> service(repo).create(TENANT,
                new UserService.CreateUserCommand("alice", "A", "not-an-email", "Passw0rd!", List.of())));
        assertThrows(PlatformException.class, () -> service(repo).create(TENANT,
                new UserService.CreateUserCommand("alice", "A", null, "short", List.of())));
    }

    @Test
    void 绑定不存在的角色返回422() {
        FakeRepo repo = new FakeRepo();
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service(repo).create(TENANT, new UserService.CreateUserCommand("alice", "A",
                        null, "Passw0rd!", List.of("NO_SUCH_ROLE"))));
        assertEquals(ErrorCode.COMMON_SCHEMA_INVALID, ex.code());
    }

    @Test
    void 成员查询与角色绑定() {
        FakeRepo repo = new FakeRepo();
        repo.roleCodes.put("EMPLOYEE", 11L);
        repo.roleCodes.put("TENANT_ADMIN", 12L);
        UserService.UserView created = service(repo).create(TENANT,
                new UserService.CreateUserCommand("alice", "A", null, "Passw0rd!", List.of()));
        long userId = Long.parseLong(created.userId());

        UserService.UserView bound = service(repo).bindRoles(TENANT, userId, List.of("EMPLOYEE"));
        assertEquals(List.of("EMPLOYEE"), bound.roles());
        assertFalse(bound.roles().contains("TENANT_ADMIN"));

        assertEquals(1, service(repo).listMembers(TENANT, 1, 20).size());
    }

    @Test
    void 成员不存在返回404() {
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service(new FakeRepo()).getMember(TENANT, 999L));
        assertEquals(ErrorCode.COMMON_RESOURCE_NOT_FOUND, ex.code());
    }
}