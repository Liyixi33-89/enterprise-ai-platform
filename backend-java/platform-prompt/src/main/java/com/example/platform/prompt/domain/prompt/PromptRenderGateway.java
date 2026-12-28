package com.example.platform.prompt.domain.prompt;

import java.util.Map;

/**
 * Prompt 渲染网关端口（domain 定义；infrastructure/integration 实现，bootstrap 注入）。
 *
 * <p>依据：DB-004 §12（Java 负责管理与权限，Python 负责渲染）；M3.2。
 * ⚠️ 渲染发生在 Python（执行侧）；Java 只传递模板/变量与 Token 预算，并透传错误码。
 */
public interface PromptRenderGateway {

    /** 渲染指定版本内容（模板 + 变量 Schema + 变量值 + 可选预算）。 */
    RenderOutcome render(long tenantId, long versionId, String templateFormat,
                         String templateJson, String variablesJson,
                         Map<String, Object> values, Integer tokenBudget);

    /** 渲染结果。 */
    record RenderOutcome(String messagesJson, String renderedHash, int tokenEstimate,
                         boolean truncated) {
    }
}