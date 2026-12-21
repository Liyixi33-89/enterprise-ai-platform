package com.example.platform.task.application.projection;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.task.domain.projection.ExecutionEventSource;
import com.example.platform.task.domain.projection.ExecutionEventSource.EventBatch;
import com.example.platform.task.domain.projection.ExecutionEventSource.ExecutionEvent;
import com.example.platform.task.domain.projection.RunProjectionRepository;

import java.util.List;
import java.util.Objects;

/**
 * Java SSE 代理服务（CONTRACT-008 §16；API契约 §2；M2.2）。
 *
 * <p>规则落地：
 * <ul>
 *   <li><b>断线不取消</b>：GET 只读，不创建/不取消运行；</li>
 *   <li><b>不改语义</b>：透传 eventId/eventSeq/eventType/payload（不重新编号）；</li>
 *   <li><b>Last-Event-ID 游标</b>：过期 → 410、非法/未来 → 422（由事件源校验并映射）；</li>
 *   <li><b>撤权</b>：调用方在每次请求/每批重放前重新校验授权；
 *       若调用方声明撤权（{@code authorized=false}）→ 404（隐藏资源，不泄露存在性）；</li>
 *   <li>Run 不属于当前租户 → 404（不泄露存在性）。</li>
 * </ul>
 */
public class RunEventProxyService {

    private final RunProjectionRepository projectionRepository;
    private final ExecutionEventSource eventSource;

    public RunEventProxyService(RunProjectionRepository projectionRepository,
                                ExecutionEventSource eventSource) {
        this.projectionRepository = Objects.requireNonNull(projectionRepository, "projectionRepository");
        this.eventSource = Objects.requireNonNull(eventSource, "eventSource");
    }

    /** 单次重放结果（SSE 帧列表）。 */
    public record ReplayResult(long lastEventSequence, List<String> frames, boolean more,
                               boolean terminal) {
    }

    /**
     * 读取并校验 Run 后返回 SSE 帧（重放）。
     *
     * @param tenantId      已认证租户
     * @param runId         Run 标识
     * @param lastEventId   Last-Event-ID（eventSeq 游标；null = 从头）
     * @param authorized    当前用户对 Run 是否仍有查看权限（每次请求重新校验）
     */
    public ReplayResult replay(long tenantId, long runId, String lastEventId, boolean authorized) {
        if (!authorized) {
            // 撤权后不再输出：隐藏资源存在性（404）
            throw new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                    "Run not found.");
        }
        var run = projectionRepository.findRun(tenantId, runId)
                .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "Run not found."));
        Long cursor = parseCursor(lastEventId);
        EventBatch batch = eventSource.fetch(tenantId, run.id(), cursor, 200);
        List<String> frames = batch.events().stream().map(RunEventProxyService::toSseFrame).toList();
        boolean terminal = isTerminal(batch, projectionStatus(tenantId, run.id()));
        return new ReplayResult(batch.lastEventSequence(), frames, batch.more(), terminal);
    }

    private String projectionStatus(long tenantId, long runId) {
        return projectionRepository.lockProjection(tenantId, runId)
                .map(RunProjectionRepository.RunProjection::status)
                .orElse(null);
    }

    private static boolean isTerminal(EventBatch batch, String status) {
        if (status != null) {
            return "SUCCEEDED".equals(status) || "FAILED".equals(status)
                    || "CANCELED".equals(status) || "TIMED_OUT".equals(status)
                    || "REJECTED".equals(status);
        }
        if (batch.events().isEmpty()) {
            return false;
        }
        // 无投影：以最后事件类型判断（仅作流结束提示，不改变任何状态）
        String lastType = batch.events().get(batch.events().size() - 1).eventType();
        return lastType != null && (lastType.startsWith("ExecutionSucceeded")
                || lastType.startsWith("ExecutionFailed"));
    }

    /** Last-Event-ID 解析：空 → null；非法 → 422 COMMON_INVALID_ARGUMENT。 */
    static Long parseCursor(String lastEventId) {
        if (lastEventId == null || lastEventId.isBlank()) {
            return null;
        }
        try {
            long value = Long.parseLong(lastEventId.trim());
            if (value < 0) {
                throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 422,
                        "Last-Event-ID must be non-negative.");
            }
            return value;
        } catch (NumberFormatException ex) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 422,
                    "Last-Event-ID must be an integer eventSeq.");
        }
    }

    /** 透传事件为 SSE 帧（id=eventSeq，event=eventType，data=事件 JSON）。 */
    public static String toSseFrame(ExecutionEvent e) {
        String data = "{\"eventId\":\"" + e.eventId() + "\",\"eventSeq\":" + e.eventSeq()
                + ",\"eventType\":\"" + (e.eventType() == null ? "" : e.eventType())
                + "\",\"schemaVersion\":\"" + e.schemaVersion() + "\",\"payload\":"
                + (e.payloadJson() == null ? "{}" : e.payloadJson())
                + ",\"occurredAt\":\"" + (e.occurredAt() == null ? "" : e.occurredAt()) + "\"}";
        return "id: " + e.eventSeq() + "\nevent: "
                + (e.eventType() == null ? "message" : e.eventType())
                + "\ndata: " + data + "\n\n";
    }
}