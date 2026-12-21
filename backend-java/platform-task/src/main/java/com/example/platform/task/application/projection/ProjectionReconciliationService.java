package com.example.platform.task.application.projection;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.task.domain.projection.ProjectionReconciliationRepository;
import com.example.platform.task.domain.projection.ProjectionReconciliationRepository.ReconciliationCandidate;
import com.example.platform.task.domain.projection.ReconciliationFactSource;
import com.example.platform.task.domain.projection.ReconciliationFactSource.EventFact;
import com.example.platform.task.domain.projection.ReconciliationFactSource.ReconciliationFacts;
import com.example.platform.task.domain.runtime.ProcessOutcome;
import com.example.platform.task.domain.runtime.RunStatus;
import com.example.platform.task.domain.runtime.RuntimeEventEnvelope;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * 投影缺口对账（CONTRACT-008 §18；DB-007 §15.4；M1.3 遗留补齐）。
 *
 * <p>对 {@code reconciliation_required = TRUE} 的投影，向 Python 查询权威执行事实
 * （{@code GET /internal/v1/reconciliation}），将缺失事件按 eventSeq 重放投影：
 * <ul>
 *   <li>事件按权威引擎事实转换成 {@code RunStatusChanged} 形态，经 {@link RunStatusProjectionService}
 *       同一判定路径应用（序号单调/缺口/终态保护规则不变）；</li>
 *   <li>重放后若投影 {@code lastEventSequence} 达到执行事实的 {@code lastEventSequence} 且无缺口，
 *       清空核验标记；</li>
 *   <li>Python 无执行事实（execution 为空）：保持核验标记，等待 MQ 事件或人工介入；</li>
 *   <li>查询失败（UPSTREAM_*）：不吞错、不回退投影，保持核验标记（fail-closed）。</li>
 * </ul>
 *
 * <p>⚠️ 对账是修复机制，不伪造缺失的执行成功事实（DB-007 §15.4）。
 */
public class ProjectionReconciliationService {

    public static final String REASON_RECONCILED = "RECONCILED";
    public static final String REASON_NO_EXECUTION_FACT = "NO_EXECUTION_FACT";
    public static final String REASON_EVENT_VERSION_UNSUPPORTED = "EVENT_VERSION_UNSUPPORTED";

    private final ProjectionReconciliationRepository reconciliationRepository;
    private final ReconciliationFactSource factSource;
    private final RunStatusProjectionService projectionService;
    private final Clock clock;

    public ProjectionReconciliationService(
            ProjectionReconciliationRepository reconciliationRepository,
            ReconciliationFactSource factSource,
            RunStatusProjectionService projectionService,
            Clock clock) {
        this.reconciliationRepository = Objects.requireNonNull(reconciliationRepository,
                "reconciliationRepository");
        this.factSource = Objects.requireNonNull(factSource, "factSource");
        this.projectionService = Objects.requireNonNull(projectionService, "projectionService");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** 对账结果汇总。 */
    public record Report(int candidates, int reconciled, int stillPending, int failed) {
    }

    /**
     * 对租户下需要核验的投影执行一次对账。
     *
     * @param limit 每次最多处理的候选数（1..200）
     */
    @Transactional
    public Report reconcileTenant(long tenantId, int limit) {
        int bounded = Math.max(1, Math.min(limit, 200));
        List<ReconciliationCandidate> candidates =
                reconciliationRepository.listReconciliationRequired(tenantId, bounded);
        int reconciled = 0;
        int stillPending = 0;
        int failed = 0;
        for (ReconciliationCandidate candidate : candidates) {
            Outcome outcome = reconcileOne(tenantId, candidate);
            switch (outcome) {
                case RECONCILED -> reconciled++;
                case PENDING -> stillPending++;
                case FAILED -> failed++;
            }
        }
        return new Report(candidates.size(), reconciled, stillPending, failed);
    }

    private enum Outcome { RECONCILED, PENDING, FAILED }

    private Outcome reconcileOne(long tenantId, ReconciliationCandidate candidate) {
        ReconciliationFacts facts;
        try {
            facts = factSource.fetch(tenantId, candidate.runId(), candidate.lastEventSequence(), 200);
        } catch (PlatformException ex) {
            // 上游不可用/身份被拒：保持核验标记，交由调度重试（fail-closed）
            return Outcome.FAILED;
        }
        if (facts == null || facts.execution() == null) {
            reconciliationRepository.updateReconciliationState(tenantId, candidate.runId(), true,
                    REASON_NO_EXECUTION_FACT, candidate.pendingGapSequence());
            return Outcome.PENDING;
        }
        ReconciliationFactSource.ExecutionFact execution = facts.execution();
        String manifestHash = firstNonBlank(execution.manifestHash(), candidate.manifestHash());
        long appliedSeq = candidate.lastEventSequence() == null ? 0L : candidate.lastEventSequence();
        for (EventFact event : facts.events()) {
            if (event.eventSeq() <= appliedSeq) {
                continue;
            }
            if (!"1.0".equals(event.schemaVersion())) {
                reconciliationRepository.updateReconciliationState(tenantId, candidate.runId(), true,
                        REASON_EVENT_VERSION_UNSUPPORTED, event.eventSeq());
                return Outcome.PENDING;
            }
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("runId", String.valueOf(candidate.runId()));
            if (candidate.taskId() != null) {
                payload.put("taskId", String.valueOf(candidate.taskId()));
            }
            payload.put("executionId", String.valueOf(event.executionId()));
            payload.put("eventSeq", event.eventSeq());
            payload.put("status", projectStatus(event.payloadJson(), execution.status()));
            payload.put("waitingReason", waitingReason(event.payloadJson()));
            payload.put("reconciliationRequired", isUnknown(event.payloadJson(), execution.status()));
            payload.put("errorCode", execution.errorCode());
            payload.put("occurredAt", event.occurredAt() == null
                    ? clock.instant().toString() : event.occurredAt().toString());
            if (manifestHash != null) {
                payload.put("manifestHash", manifestHash);
            }
            RuntimeEventEnvelope envelope = new RuntimeEventEnvelope(
                    UUID.nameUUIDFromBytes(("reconciliation:" + tenantId + ":" + candidate.runId()
                            + ":" + event.eventSeq()).getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                    tenantId, RunStatusProjectionService.EVENT_TYPE, "1.0", "python-ai-engine",
                    payload, clock.instant());
            try {
                ProcessOutcome outcome = projectionService.process(envelope);
                if (outcome == ProcessOutcome.PROCESSED || outcome == ProcessOutcome.IGNORED) {
                    appliedSeq = Math.max(appliedSeq, event.eventSeq());
                }
            } catch (PlatformException ex) {
                reconciliationRepository.updateReconciliationState(tenantId, candidate.runId(), true,
                        ex.code(), event.eventSeq());
                return Outcome.PENDING;
            }
        }
        // 重放后仍落后于执行事实的 lastEventSequence → 继续等待（缺口未补齐）
        long targetSeq = execution.lastEventSequence();
        if (appliedSeq < targetSeq) {
            reconciliationRepository.updateReconciliationState(tenantId, candidate.runId(), true,
                    RunStatusProjectionService.EVENT_TYPE + "_GAP", targetSeq);
            return Outcome.PENDING;
        }
        reconciliationRepository.updateReconciliationState(tenantId, candidate.runId(), false,
                REASON_RECONCILED, null);
        return Outcome.RECONCILED;
    }

    /** 事件 payload 中的投影状态；缺省时按执行事实状态映射（UNKNOWN 不折叠 FAILED）。 */
    private static String projectStatus(String payloadJson, String executionStatus) {
        Map<String, Object> payload = parsePayload(payloadJson);
        String status = text(payload.get("status"));
        if (status != null && RunStatus.fromCode(status).isPresent()) {
            return status;
        }
        return switch (executionStatus == null ? "" : executionStatus) {
            case "SUCCESS" -> RunStatus.SUCCEEDED.name();
            case "UNKNOWN" -> RunStatus.WAITING.name();
            case "WAITING_APPROVAL", "WAITING" -> RunStatus.WAITING.name();
            case "CANCEL_REQUESTED" -> RunStatus.CANCEL_REQUESTED.name();
            default -> RunStatus.fromCode(executionStatus).map(Enum::name).orElse(null);
        };
    }

    private static String waitingReason(String payloadJson) {
        Map<String, Object> payload = parsePayload(payloadJson);
        return text(payload.get("waitingReason"));
    }

    private static boolean isUnknown(String payloadJson, String executionStatus) {
        Map<String, Object> payload = parsePayload(payloadJson);
        Object flag = payload.get("reconciliationRequired");
        if (flag instanceof Boolean b) {
            return b;
        }
        return "UNKNOWN".equals(executionStatus);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> parsePayload(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            Object tree = JSON.readValue(json, Object.class);
            return tree instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
        } catch (Exception ex) {
            return Map.of();
        }
    }

    private static String text(Object value) {
        if (value == null) {
            return null;
        }
        String s = String.valueOf(value).trim();
        return s.isEmpty() ? null : s;
    }

    private static String firstNonBlank(String a, String b) {
        return a != null && !a.isBlank() ? a : b;
    }

    private static final com.fasterxml.jackson.databind.ObjectMapper JSON =
            new com.fasterxml.jackson.databind.ObjectMapper();
}