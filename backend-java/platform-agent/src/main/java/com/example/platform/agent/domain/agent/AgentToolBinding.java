package com.example.platform.agent.domain.agent;

import java.time.Instant;

/**
 * Agent 版本对 Tool 版本的绑定（DB-006 §10；表 {@code ai_agent_tool}；M5.1）。
 *
 * <p>⚠️ 绑定必须指向明确的 AgentVersion 与 ToolVersion——禁止只存 Tool ID
 * 或运行期自动选最新版本（DB-006 §10.1）。
 * <p>⚠️ 绑定不等于调用权限（CONTRACT-005 §10.3）：实际权限须同时满足当前用户授权、
 * AgentVersion 绑定、Tool 策略、Delegation 允许动作/资源范围。
 */
public record AgentToolBinding(
        long id,
        long tenantId,
        long agentId,
        long agentVersionId,
        long toolId,
        long toolVersionId,
        String bindingCode,
        String bindingConfigJson,
        boolean enabled,
        Instant createdAt,
        Instant updatedAt,
        long rowVersion) {
}