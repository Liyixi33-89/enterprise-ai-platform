package com.example.platform.task.domain.runtime;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * 已登记的运行期事件（受控解析后的信封视图；internal-v1.yaml /runtime-events）。
 *
 * <p>纯 JDK 类型（domain 不依赖 Jackson）；payload 以不可变 Map 载体传递。
 *
 * @param messageId   事件 ID（platform_inbox.message_id，幂等键）
 * @param tenantId    租户（来自已认证服务身份）
 * @param eventType   事件类型（如 RunStatusChanged / UsageMeasured；未知类型可为 null/原值）
 * @param schemaVersion 事件 Schema 版本
 * @param producer    生产方
 * @param payload     事件 payload
 */
public record RuntimeEventEnvelope(
        UUID messageId,
        long tenantId,
        String eventType,
        String schemaVersion,
        String producer,
        Map<String, Object> payload,
        Instant occurredAt) {
}