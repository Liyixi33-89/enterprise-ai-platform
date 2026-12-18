package com.example.platform.security.application.acl;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.security.domain.acl.AclEntryCommand;
import com.example.platform.security.domain.acl.ResourceAclEntry;
import com.example.platform.security.domain.acl.ResourceAclRepository;
import com.example.platform.security.domain.acl.ResourceAclRepository.ResourceAclInsert;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 资源 ACL 管理用例（GET/PUT /api/v1/resources/{type}/{id}/acl）。
 *
 * <p>设计依据：API契约 §2「GET / PUT /api/v1/resources/{type}/{id}/acl —— 管理者可操作，
 * 同tenant，不能自授越权」；API契约 L46「resource 只允许白名单 prompts/agents/tools/workflows/models」；
 * DB-002 §6（sys_resource_acl 语义）；ARCH-006 §7.1（ACL 变更递增 epoch）；if-match.yaml（428/412）。
 *
 * <p>规则：
 * <ul>
 *   <li>type 必须是白名单之一（prompts/agents/tools/workflows/models）→ 否则 400；</li>
 *   <li>PUT 必须携带 If-Match（缺失 428；与当前版本不匹配 412）；</li>
 *   <li>PUT 为**整体替换**（diff 后删除/插入/更新），保持唯一绑定键（subjectType+subjectId+permissionCode）；</li>
 *   <li>主体必须同租户存在（USER → 租户 ACTIVE 成员；ROLE → 租户 ACTIVE 角色）→ 否则 422/400；</li>
 *   <li>**不能自授越权**：操作者不能给自己授予 ALLOW；</li>
 *   <li>ACL 变更后递增租户 authorization_epoch 与受影响用户 auth_epoch（旧 Delegation 立即失效）。</li>
 * </ul>
 */
public class ResourceAclService {

    /** API契约 L46 白名单（动态路径不允许任意表名）。 */
    public static final Set<String> ALLOWED_RESOURCE_TYPES =
            Set.of("prompts", "agents", "tools", "workflows", "models");

    private final ResourceAclRepository repository;
    private final Clock clock;

    public ResourceAclService(ResourceAclRepository repository, Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** 当前 ACL 视图（含 ETag 版本）。 */
    public AclView list(long tenantId, String type, String resourceId) {
        validateType(type);
        validateResourceId(resourceId);
        List<ResourceAclEntry> entries = repository.list(tenantId, type, resourceId);
        long version = entries.stream().mapToLong(ResourceAclEntry::rowVersion).sum()
                + entries.size();
        return new AclView(type, resourceId, etag(version), entries);
    }

    /**
     * 整体替换资源 ACL（If-Match 校验）。
     *
     * @param ifMatch 客户端期望的当前 ETag（null/blank → 428）
     */
    public AclView replace(long tenantId, String type, String resourceId,
                           List<AclEntryCommand> commands, String ifMatch, long actorUserId) {
        validateType(type);
        validateResourceId(resourceId);
        if (ifMatch == null || ifMatch.isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_PRECONDITION_REQUIRED, 428,
                    "If-Match header is required.");
        }
        AclView current = list(tenantId, type, resourceId);
        if (!current.etag().equals(trim(ifMatch))) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Resource version does not match.");
        }
        List<AclEntryCommand> safeCommands = commands == null ? List.of() : commands;
        // 去重键必须唯一
        Map<String, AclEntryCommand> byKey = new LinkedHashMap<>();
        for (AclEntryCommand command : safeCommands) {
            if (byKey.put(command.bindingKey(), command) != null) {
                throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                        "Duplicate ACL binding: " + command.bindingKey());
            }
        }
        // 主体存在性（同租户） + 禁止自授
        for (AclEntryCommand command : byKey.values()) {
            boolean exists = "USER".equals(command.subjectType())
                    ? repository.isTenantMember(tenantId, command.subjectId())
                    : repository.roleExists(tenantId, command.subjectId());
            if (!exists) {
                throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                        "ACL subject not found in tenant: " + command.subjectType() + ":"
                                + command.subjectId());
            }
            if ("USER".equals(command.subjectType()) && command.subjectId() == actorUserId
                    && "ALLOW".equals(command.effect())) {
                throw new PlatformException(ErrorCode.ACCESS_DENIED, 403,
                        "Cannot grant permissions to yourself.");
            }
        }

        // diff：按绑定键匹配 → 删除 / 更新 / 插入
        Map<String, ResourceAclEntry> existingByKey = new LinkedHashMap<>();
        for (ResourceAclEntry entry : current.entries()) {
            existingByKey.put(entry.subjectType() + ":" + entry.subjectId() + ":"
                    + entry.permissionCode(), entry);
        }
        Instant now = clock.instant();
        for (Map.Entry<String, ResourceAclEntry> entry : existingByKey.entrySet()) {
            if (!byKey.containsKey(entry.getKey())) {
                repository.deleteById(tenantId, entry.getValue().id());
            }
        }
        for (Map.Entry<String, AclEntryCommand> item : byKey.entrySet()) {
            AclEntryCommand command = item.getValue();
            ResourceAclEntry existing = existingByKey.get(item.getKey());
            if (existing == null) {
                repository.insert(new ResourceAclInsert(
                        tenantId, type, resourceId, command.subjectType(), command.subjectId(),
                        command.permissionCode(), command.effect(), command.normalizedStatus(),
                        command.validFrom(), command.validUntil(), actorUserId));
            } else if (changed(existing, command)) {
                repository.update(tenantId, existing.id(), command.effect(),
                        command.normalizedStatus(), command.validFrom(), command.validUntil());
            }
        }

        // Epoch：ACL 变更 → 租户 authorization_epoch 递增 + 受影响用户 auth_epoch 递增
        repository.bumpTenantAuthorizationEpoch(tenantId);
        repository.bumpUserAuthEpochForResource(tenantId, type, resourceId);

        return list(tenantId, type, resourceId);
    }

    private static boolean changed(ResourceAclEntry existing, AclEntryCommand command) {
        return !Objects.equals(existing.effect(), command.effect())
                || !Objects.equals(existing.status(), command.normalizedStatus())
                || !Objects.equals(existing.validFrom(), command.validFrom())
                || !Objects.equals(existing.validUntil(), command.validUntil());
    }

    private static void validateType(String type) {
        if (type == null || !ALLOWED_RESOURCE_TYPES.contains(type)) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "Unsupported resource type.");
        }
    }

    private static void validateResourceId(String resourceId) {
        if (resourceId == null || !resourceId.matches("^[1-9][0-9]*$")) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "resourceId must be a positive integer string.");
        }
    }

    /** 生成 ETag：`"acl-<version>"`（引号包裹，符合 HTTP ETag 语法）。 */
    public static String etag(long version) {
        return "\"acl-" + version + "\"";
    }

    private static String trim(String ifMatch) {
        String value = ifMatch.trim();
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            return value;
        }
        return value;
    }

    /** ACL 视图。 */
    public record AclView(
            String type,
            String resourceId,
            String etag,
            List<ResourceAclEntry> entries) {
    }
}