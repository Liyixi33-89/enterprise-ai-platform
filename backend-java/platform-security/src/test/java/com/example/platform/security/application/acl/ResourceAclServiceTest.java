package com.example.platform.security.application.acl;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.security.domain.acl.AclEntryCommand;
import com.example.platform.security.domain.acl.ResourceAclEntry;
import com.example.platform.security.domain.acl.ResourceAclRepository;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ResourceAclService 测试（API契约 §2/L46；DB-002 §6；ARCH-006 §7.1；if-match.yaml）。
 *
 * <p>覆盖：GET 视图与 ETag、type 白名单校验（400）、If-Match 缺失 428 / 不匹配 412、
 * 插入/更新/删除整体替换、主体不存在 400、禁止自授 403、绑定键重复 400、
 * 变更后 epoch 递增（租户 authorization_epoch + 用户 auth_epoch）。
 */
class ResourceAclServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-18T06:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final long TENANT = 100001L;
    private static final long ACTOR = 100002L;

    private static final class FakeRepo implements ResourceAclRepository {
        final Map<Long, ResourceAclEntry> rows = new LinkedHashMap<>();
        long seq = 1;
        boolean userExists = true;
        boolean roleExists = true;
        int tenantEpochBumps;
        int userEpochBumps;

        @Override
        public List<ResourceAclEntry> list(long tenantId, String resourceType, String resourceId) {
            return rows.values().stream()
                    .filter(e -> e.resourceType().equals(resourceType)
                            && e.resourceId().equals(resourceId))
                    .toList();
        }

        @Override
        public int deleteById(long tenantId, long id) {
            return rows.remove(id) == null ? 0 : 1;
        }

        @Override
        public long insert(ResourceAclInsert i) {
            long id = seq++;
            rows.put(id, new ResourceAclEntry(id, i.resourceType(), i.resourceId(),
                    i.subjectType(), i.subjectId(), i.permissionCode(), i.effect(), i.status(),
                    i.validFrom(), i.validUntil(), 0L));
            return id;
        }

        @Override
        public int update(long tenantId, long id, String effect, String status,
                          Instant validFrom, Instant validUntil) {
            ResourceAclEntry old = rows.get(id);
            if (old == null) {
                return 0;
            }
            rows.put(id, new ResourceAclEntry(id, old.resourceType(), old.resourceId(),
                    old.subjectType(), old.subjectId(), old.permissionCode(), effect, status,
                    validFrom, validUntil, old.rowVersion() + 1));
            return 1;
        }

        @Override
        public boolean isTenantMember(long tenantId, long userId) {
            return userExists;
        }

        @Override
        public boolean roleExists(long tenantId, long roleId) {
            return roleExists;
        }

        @Override
        public int bumpTenantAuthorizationEpoch(long tenantId) {
            tenantEpochBumps++;
            return 1;
        }

        @Override
        public int bumpUserAuthEpochForResource(long tenantId, String resourceType, String resourceId) {
            userEpochBumps++;
            return 1;
        }
    }

    private static ResourceAclService service(FakeRepo repo) {
        return new ResourceAclService(repo, CLOCK);
    }

    private static AclEntryCommand cmd(String subjectType, long subjectId, String effect) {
        return new AclEntryCommand(subjectType, subjectId, "retrieval:execute", effect,
                "ACTIVE", null, null);
    }

    @Test
    void 空ACL的GET返回空条目与ETag() {
        ResourceAclService.AclView view = service(new FakeRepo()).list(TENANT, "tools", "300001");
        assertTrue(view.entries().isEmpty());
        assertEquals("\"acl-0\"", view.etag());
        assertEquals("tools", view.type());
        assertEquals("300001", view.resourceId());
    }

    @Test
    void type不在白名单被拒为400() {
        for (String bad : new String[]{"orders", "users", "document", "", "TOOLS"}) {
            PlatformException ex = assertThrows(PlatformException.class,
                    () -> service(new FakeRepo()).list(TENANT, bad, "300001"), "type=" + bad);
            assertEquals(ErrorCode.COMMON_INVALID_ARGUMENT, ex.code());
        }
    }

    @Test
    void resourceId非正整数被拒为400() {
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service(new FakeRepo()).list(TENANT, "tools", "abc"));
        assertEquals(ErrorCode.COMMON_INVALID_ARGUMENT, ex.code());
    }

    @Test
    void 缺IfMatch被拒为428() {
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service(new FakeRepo()).replace(TENANT, "tools", "300001",
                        List.of(cmd("ROLE", 11L, "ALLOW")), null, ACTOR));
        assertEquals(ErrorCode.COMMON_PRECONDITION_REQUIRED, ex.code());
        assertEquals(428, ex.httpStatus());
    }

    @Test
    void IfMatch不匹配被拒为412() {
        FakeRepo repo = new FakeRepo();
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service(repo).replace(TENANT, "tools", "300001",
                        List.of(cmd("ROLE", 11L, "ALLOW")), "\"acl-99\"", ACTOR));
        assertEquals(ErrorCode.COMMON_VERSION_MISMATCH, ex.code());
        assertEquals(412, ex.httpStatus());
    }

    @Test
    void 整体替换插入并递增epoch() {
        FakeRepo repo = new FakeRepo();
        ResourceAclService.AclView view = service(repo).replace(TENANT, "tools", "300001",
                List.of(cmd("ROLE", 11L, "ALLOW")), "\"acl-0\"", ACTOR);

        assertEquals(1, view.entries().size());
        assertEquals("ROLE", view.entries().get(0).subjectType());
        assertEquals(11L, view.entries().get(0).subjectId());
        assertEquals(1, repo.tenantEpochBumps, "租户 authorization_epoch 应递增");
        assertEquals(1, repo.userEpochBumps, "受影响用户 auth_epoch 应递增");
    }

    @Test
    void 整体替换删除移除项与更新变更项() {
        FakeRepo repo = new FakeRepo();
        ResourceAclService svc = service(repo);
        ResourceAclService.AclView first = svc.replace(TENANT, "tools", "300001",
                List.of(cmd("ROLE", 11L, "ALLOW"), cmd("ROLE", 12L, "ALLOW")),
                "\"acl-0\"", ACTOR);
        long acl12 = first.entries().stream().filter(e -> e.subjectId() == 12L)
                .findFirst().orElseThrow().id();

        // 第二次：保留 ROLE 11 但改 DENY，删除 ROLE 12，新增 USER 13
        ResourceAclService.AclView second = svc.replace(TENANT, "tools", "300001",
                List.of(cmd("ROLE", 11L, "DENY"), cmd("USER", 13L, "ALLOW")),
                first.etag(), ACTOR);

        assertEquals(2, second.entries().size());
        assertTrue(second.entries().stream().anyMatch(e -> e.subjectId() == 11L
                && "DENY".equals(e.effect())));
        assertTrue(second.entries().stream().noneMatch(e -> e.subjectId() == 12L));
        assertTrue(second.entries().stream().anyMatch(e -> e.subjectId() == 13L));
        assertTrue(!repo.rows.containsKey(acl12), "被移除的条目应删除");
        assertEquals(2, repo.tenantEpochBumps);
    }

    @Test
    void 主体不存在被拒为400() {
        FakeRepo repo = new FakeRepo();
        repo.userExists = false;
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service(repo).replace(TENANT, "tools", "300001",
                        List.of(cmd("USER", 13L, "ALLOW")), "\"acl-0\"", ACTOR));
        assertEquals(ErrorCode.COMMON_INVALID_ARGUMENT, ex.code());

        FakeRepo repo2 = new FakeRepo();
        repo2.roleExists = false;
        PlatformException ex2 = assertThrows(PlatformException.class,
                () -> service(repo2).replace(TENANT, "tools", "300001",
                        List.of(cmd("ROLE", 11L, "ALLOW")), "\"acl-0\"", ACTOR));
        assertEquals(ErrorCode.COMMON_INVALID_ARGUMENT, ex2.code());
    }

    @Test
    void 禁止自授ALLOW() {
        FakeRepo repo = new FakeRepo();
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service(repo).replace(TENANT, "tools", "300001",
                        List.of(cmd("USER", ACTOR, "ALLOW")), "\"acl-0\"", ACTOR));
        assertEquals(ErrorCode.ACCESS_DENIED, ex.code());
        assertEquals(403, ex.httpStatus());
        assertTrue(repo.rows.isEmpty(), "被拒的请求不得写入任何条目");
    }

    @Test
    void 同请求重复绑定键被拒为400() {
        FakeRepo repo = new FakeRepo();
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service(repo).replace(TENANT, "tools", "300001",
                        List.of(cmd("ROLE", 11L, "ALLOW"), cmd("ROLE", 11L, "DENY")),
                        "\"acl-0\"", ACTOR));
        assertEquals(ErrorCode.COMMON_INVALID_ARGUMENT, ex.code());
    }

    @Test
    void 条目非法字段在构造时被拒() {
        assertThrows(IllegalArgumentException.class,
                () -> new AclEntryCommand("GROUP", 1L, "retrieval:execute", "ALLOW", null, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> new AclEntryCommand("ROLE", 0L, "retrieval:execute", "ALLOW", null, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> new AclEntryCommand("ROLE", 1L, "", "ALLOW", null, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> new AclEntryCommand("ROLE", 1L, "retrieval:execute", "MAYBE", null, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> new AclEntryCommand("ROLE", 1L, "retrieval:execute", "ALLOW", "ACTIVE",
                        NOW, NOW.minusSeconds(1)));
    }

    @Test
    void 空条目替换清空ACL() {
        FakeRepo repo = new FakeRepo();
        ResourceAclService svc = service(repo);
        ResourceAclService.AclView first = svc.replace(TENANT, "tools", "300001",
                List.of(cmd("ROLE", 11L, "ALLOW")), "\"acl-0\"", ACTOR);

        ResourceAclService.AclView cleared = svc.replace(TENANT, "tools", "300001",
                new ArrayList<>(), first.etag(), ACTOR);
        assertTrue(cleared.entries().isEmpty());
    }
}