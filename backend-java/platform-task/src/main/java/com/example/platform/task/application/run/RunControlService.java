package com.example.platform.task.application.run;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.common.outbox.OutboxPort;
import com.example.platform.common.outbox.OutboxPort.OutboxMessage;
import com.example.platform.task.domain.projection.RunProjectionRepository;
import com.example.platform.task.domain.run.RunRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Run 控制命令用例：取消 / 恢复（CONTRACT-008 §7.6 / §16；API契约 §2；M2.1）。
 *
 * <p>规则落地：
 * <ul>
 *   <li><b>取消是控制意图不是终态</b>：只记录 cancel_requested_at + 追加 CancelRun 命令；
 *       只有 Python 确认停止并回报事件后，Java 才投影为 CANCELED（CONTRACT-008 §7.6）；</li>
 *   <li><b>UNKNOWN 必须先裁决</b>：投影为 WAITING + reconciliationRequired 的 Run 不得直接取消/恢复；</li>
 *   <li><b>重复取消幂等</b>：已请求取消时重复请求不再追加新命令，返回当前意图；</li>
 *   <li><b>恢复使用原 Manifest</b>：ResumeRun 携带原 manifestHash（不换用最新版本）；</li>
 *   <li>终态 Run（SUCCEEDED/FAILED/CANCELED/TIMED_OUT/REJECTED）拒绝取消/恢复（409）。</li>
 * </ul>
 */
public class RunControlService {

    private static final ObjectMapper JSON = new ObjectMapper()
            .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
    private static final String PRODUCER = "java-platform";
    private static final String CONSUMER = "python-ai-engine";

    private final RunRepository runRepository;
    private final RunProjectionRepository projectionRepository;
    private final OutboxPort outbox;
    private final Clock clock;

    public RunControlService(RunRepository runRepository,
                             RunProjectionRepository projectionRepository,
                             OutboxPort outbox, Clock clock) {
        this.runRepository = Objects.requireNonNull(runRepository, "runRepository");
        this.projectionRepository = Objects.requireNonNull(projectionRepository, "projectionRepository");
        this.outbox = Objects.requireNonNull(outbox, "outbox");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** 控制结果：status 为 Java 侧意图/现状（CANCEL_REQUESTED 或 RESUME_REQUESTED）。 */
    public record ControlResult(long runId, String status) {
    }

    /**
     * 请求取消 Run（幂等：已请求取消则不再追加命令）。
     */
    @Transactional
    public ControlResult cancel(long tenantId, long userId, long runId, String reason) {
        RunContext ctx = load(tenantId, runId);
        String projectionStatus = ctx.projectionStatus();
        if (isTerminal(projectionStatus)) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Run is already in a terminal state.");
        }
        if ("WAITING".equals(projectionStatus) && ctx.reconciliationRequired()) {
            // UNKNOWN 必须先裁决，不得直接取消/恢复（API契约 §2）
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Run requires reconciliation before cancel.");
        }
        if ("CANCEL_REQUESTED".equals(projectionStatus)) {
            return new ControlResult(runId, "CANCEL_REQUESTED");
        }
        Instant now = clock.instant();
        runRepository.markRunControlIntent(tenantId, runId, true, now);
        // Java 侧先投影取消意图（CANCEL_REQUESTED 不是终态；等 Python 确认才投影 CANCELED）
        if (ctx.projection() != null) {
            projectionRepository.updateProjection(withStatus(ctx.projection(), "CANCEL_REQUESTED", now));
        }
        UUID commandId = UUID.randomUUID();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("commandId", commandId.toString());
        payload.put("runId", String.valueOf(runId));
        payload.put("reason", reason == null || reason.isBlank() ? "USER_REQUEST" : reason);
        payload.put("requestedAt", now.toString());
        payload.put("requestedBy", String.valueOf(userId));
        payload.put("schemaVersion", "1.0");
        append(tenantId, commandId, runId, ctx.manifestHash(), now, "CancelRun", payload);
        return new ControlResult(runId, "CANCEL_REQUESTED");
    }

    /**
     * 请求恢复 Run（原 Manifest；UNKNOWN 必须先裁决；终态拒绝）。
     */
    @Transactional
    public ControlResult resume(long tenantId, long userId, long runId, String checkpointRef) {
        RunContext ctx = load(tenantId, runId);
        String projectionStatus = ctx.projectionStatus();
        if (isTerminal(projectionStatus)) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Run is already in a terminal state.");
        }
        if ("WAITING".equals(projectionStatus) && ctx.reconciliationRequired()) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Run requires reconciliation before resume.");
        }
        if ("CANCEL_REQUESTED".equals(projectionStatus)) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Run is being canceled.");
        }
        Instant now = clock.instant();
        runRepository.markRunControlIntent(tenantId, runId, false, now);
        UUID commandId = UUID.randomUUID();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("commandId", commandId.toString());
        payload.put("runId", String.valueOf(runId));
        payload.put("executionId", ctx.currentExecutionId() == null
                ? "0" : String.valueOf(ctx.currentExecutionId()));
        payload.put("checkpointRef", checkpointRef == null || checkpointRef.isBlank()
                ? "checkpoint://run/" + runId : checkpointRef);
        payload.put("manifestHash", ctx.manifestHash());
        payload.put("delegationRef", "delegation-ref://run/" + runId + "/resume");
        payload.put("deadlineAt", null);
        payload.put("schemaVersion", "1.0");
        append(tenantId, commandId, runId, ctx.manifestHash(), now, "ResumeRun", payload);
        return new ControlResult(runId, "RESUME_REQUESTED");
    }

    private RunContext load(long tenantId, long runId) {
        var run = projectionRepository.findRun(tenantId, runId)
                .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "Run not found."));
        var projection = projectionRepository.lockProjection(tenantId, runId).orElse(null);
        // RunRef 只含 id/taskId/manifestHash；状态取投影（无投影视为 ACCEPTED）
        return new RunContext(runId, run.manifestHash(),
                projection == null ? "ACCEPTED" : projection.status(),
                projection != null && projection.reconciliationRequired(),
                projection == null ? null : projection.currentExecutionId(),
                projection);
    }

    /** 复制投影并替换状态（控制意图投影；row_version + 1）。 */
    private static RunProjectionRepository.RunProjection withStatus(
            RunProjectionRepository.RunProjection p, String status, Instant now) {
        return new RunProjectionRepository.RunProjection(
                p.id(), p.tenantId(), p.runId(), status, p.progressPercent(), p.currentStage(),
                p.statusMessage(), p.lastEventId(), p.lastEventSequence(), p.waitingReason(),
                p.errorCode(), p.reconciliationRequired(), p.reconciliationReason(),
                p.pendingGapSequence(), p.currentExecutionId(), p.sourceUpdatedAt(), now,
                p.rowVersion() + 1);
    }

    private static boolean isTerminal(String status) {
        return "SUCCEEDED".equals(status) || "FAILED".equals(status)
                || "CANCELED".equals(status) || "TIMED_OUT".equals(status)
                || "REJECTED".equals(status);
    }

    private void append(long tenantId, UUID commandId, long runId, String manifestHash,
                        Instant now, String type, Map<String, Object> payload) {
        String payloadJson;
        try {
            payloadJson = JSON.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("cannot serialize command payload", ex);
        }
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("schemaVersion", "1.0");
        envelope.put("eventId", commandId.toString());
        envelope.put("commandId", commandId.toString());
        envelope.put("producer", PRODUCER);
        envelope.put("type", type);
        envelope.put("tenantId", String.valueOf(tenantId));
        envelope.put("runId", String.valueOf(runId));
        envelope.put("aggregateType", "RUN");
        envelope.put("aggregateId", "run:" + runId);
        envelope.put("aggregateVersion", 0);
        envelope.put("manifestHash", manifestHash);
        envelope.put("occurredAt", now.toString());
        envelope.put("payloadHash", sha256(payloadJson));
        envelope.put("payload", payload);
        String envelopeJson;
        try {
            envelopeJson = JSON.writeValueAsString(envelope);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("cannot serialize envelope", ex);
        }
        outbox.append(new OutboxMessage(
                commandId, tenantId, type, "COMMAND", "1.0", PRODUCER, CONSUMER,
                "RUN", "run:" + runId, null, commandId, commandId, null,
                envelopeJson, sha256(envelopeJson), OutboxPort.TOPIC_COMMANDS,
                String.valueOf(runId), 5, "PENDING", 0, 20, null, null, null, 0L,
                null, null, now, null));
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    /** Run 当前上下文（投影状态 + 绑定）。 */
    private record RunContext(long runId, String manifestHash, String projectionStatus,
                              boolean reconciliationRequired, Long currentExecutionId,
                              RunProjectionRepository.RunProjection projection) {
    }
}