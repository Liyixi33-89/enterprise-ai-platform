package com.example.platform.security.domain.delegation;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Delegation 动作 → 权限码映射（CONTRACT-003 §5.7 / AUTH-SPEC-001 §14 动作基线）。
 *
 * <p>⚠️ 本映射是**显式白名单登记**（非通配推导）：Delegation 动作（如 {@code rag.retrieve}）
 * 在 RBAC 权限目录中对应的权限码是 {@code retrieval:execute}；未登记动作 → 默认拒绝。
 *
 * <p>登记依据（逐项核对种子权限目录 {@code database/platform_db/seeds/01_dictionary.sql}
 * 实际已落地的 127 个权限码）：
 * <ul>
 *   <li>{@code rag.retrieve} → {@code retrieval:execute}（PRD-05「mode=execute 校验 retrieval:execute」）；</li>
 *   <li>{@code model.invoke} → {@code model:use}（种子权限目录 model:use）；</li>
 *   <li>{@code document.process} → {@code document:reprocess}（种子权限目录）；</li>
 *   <li>{@code evaluation.execute} → {@code evaluation:create}（种子权限目录）；</li>
 *   <li>{@code agent.execute} → {@code agent:execute}（AUTH-SPEC §15.1）；</li>
 *   <li>{@code workflow.execute} → {@code workflow:execute}（AUTH-SPEC §15.3）；</li>
 *   <li>{@code tool.invoke} → {@code tool:execute}（AUTH-SPEC §15.2「Tool 调用另外检查 tool:execute」）。</li>
 * </ul>
 *
 * <p>⚠️ **仍未登记（默认拒绝）的委派动作**——种子权限目录无对应权限码：
 * <ul>
 *   <li>{@code embedding.invoke} / {@code rerank.invoke} / {@code memory.read} / {@code memory.write}：
 *       权限目录无对应权限码（AUTH-SPEC §14/§15 未列）。</li>
 * </ul>
 * 因此这些动作的授权检查当前按 {@code ACTION_NOT_REGISTERED} 拒绝——不臆造权限码。
 */
public final class DelegationActionPermissions {

    private static final Map<String, String> ACTION_TO_PERMISSION = Map.ofEntries(
            Map.entry("rag.retrieve", "retrieval:execute"),
            Map.entry("model.invoke", "model:use"),
            Map.entry("document.process", "document:reprocess"),
            Map.entry("evaluation.execute", "evaluation:create"),
            // AUTH-SPEC §15 建议动作已补入种子权限目录（127 条）后的映射：
            Map.entry("agent.execute", "agent:execute"),
            Map.entry("workflow.execute", "workflow:execute"),
            Map.entry("tool.invoke", "tool:execute"));

    private DelegationActionPermissions() {
    }

    /** 动作为已知委派动作时返回权限码；未知 → empty（调用方按 ACTION_NOT_REGISTERED 拒绝）。 */
    public static Optional<String> permissionCodeFor(String delegationAction) {
        return Optional.ofNullable(ACTION_TO_PERMISSION.get(delegationAction));
    }

    /** 已登记的动作集合（供测试断言）。 */
    public static Set<String> registeredActions() {
        return ACTION_TO_PERMISSION.keySet();
    }
}