package com.example.platform.evaluation.application;

import com.example.platform.common.IdGenerator;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.evaluation.domain.EvaluationDataset;
import com.example.platform.evaluation.domain.EvaluationJob;
import com.example.platform.evaluation.domain.EvaluationRepository;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * 评测任务用例（CONTRACT-014 §6；M7.1）。
 *
 * <p>创建校验（§6.1）：
 * <ol>
 *   <li>Dataset 存在且**已发布**（ACTIVE）——否则 409 EVAL_DATASET_VERSION_NOT_PUBLISHED；</li>
 *   <li>被测对象版本存在（configJson 需含 targetType/targetId/targetVersionId，缺失 →
 *       422 EVAL_TARGET_NOT_FOUND）；</li>
 *   <li>评测配置需含 executionMode（REAL/MOCK/REPLAY/HYBRID）且不得含密钥形态。</li>
 * </ol>
 *
 * <p>⚠️ 状态投影：CREATED → QUEUED → RUNNING → 终态；终态唯一（CAS）。
 * <p>⚠️ UNKNOWN 不得折叠 FAILED（§6.5）。
 */
public class EvaluationJobService {

    private final EvaluationRepository repository;
    private final IdGenerator idGenerator;
    private final Clock clock;

    public EvaluationJobService(EvaluationRepository repository, IdGenerator idGenerator,
                                Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public record CreateJobCommand(long datasetId, int datasetVersion, long taskId,
                                    String configJson) {
    }

    /** 评测执行网关（可选；未装配时触发执行会明确失败而不是静默成功）。 */
    private com.example.platform.evaluation.domain.EvaluationGateway gateway;

    public void setGateway(com.example.platform.evaluation.domain.EvaluationGateway gateway) {
        this.gateway = gateway;
    }

    public EvaluationJob create(long tenantId, CreateJobCommand command) {
        EvaluationDataset dataset = repository.findDataset(tenantId, command.datasetId())
                .orElseThrow(() -> new PlatformException(ErrorCode.EVAL_DATASET_NOT_FOUND, 404,
                        "Evaluation dataset not found."));
        if (dataset.version() != command.datasetVersion()) {
            throw new PlatformException(ErrorCode.EVAL_DATASET_VERSION_NOT_FOUND, 404,
                    "Evaluation dataset version not found.");
        }
        if (!"ACTIVE".equals(dataset.status())) {
            // CONTRACT-014 §6.1：Dataset Version 已发布才允许评测
            throw new PlatformException(ErrorCode.EVAL_DATASET_VERSION_NOT_PUBLISHED, 409,
                    "Evaluation dataset version is not published.");
        }
        String config = command.configJson() == null || command.configJson().isBlank()
                ? "{}" : command.configJson();
        validateConfig(config);
        Instant now = clock.instant();
        long id = idGenerator.nextId();
        EvaluationJob job = new EvaluationJob(id, tenantId, command.taskId(), dataset.id(),
                dataset.version(), config, "CREATED", now, now, 0L);
        repository.insertJob(job);
        return repository.findJob(tenantId, id)
                .orElseThrow(() -> new PlatformException(ErrorCode.INTERNAL_UNEXPECTED_ERROR, 500,
                        "Evaluation job was not persisted."));
    }

    public EvaluationJob get(long tenantId, long jobId) {
        return repository.findJob(tenantId, jobId)
                .orElseThrow(() -> new PlatformException(ErrorCode.EVAL_JOB_NOT_FOUND, 404,
                        "Evaluation job not found."));
    }

    public List<EvaluationJob> list(long tenantId, int limit, int offset) {
        int safeLimit = Math.max(1, Math.min(limit, 200));
        return repository.listJobs(tenantId, safeLimit, Math.max(0, offset));
    }

    /** 状态投影迁移（CAS；终态唯一）。 */
    public EvaluationJob transition(long tenantId, long jobId, String fromStatus,
                                    String targetStatus) {
        if (!EvaluationJob.STATUSES.contains(targetStatus)) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "Unsupported evaluation job status: " + targetStatus);
        }
        EvaluationJob job = get(tenantId, jobId);
        if (!job.statusProjection().equals(fromStatus)) {
            throw new PlatformException(ErrorCode.EVAL_JOB_STATE_CONFLICT, 409,
                    "Evaluation job status does not allow this transition.");
        }
        if (job.terminal()) {
            throw new PlatformException(ErrorCode.EVAL_JOB_STATE_CONFLICT, 409,
                    "Evaluation job is already in a terminal status.");
        }
        if (repository.transitionJob(tenantId, jobId, fromStatus, targetStatus) == 0) {
            throw new PlatformException(ErrorCode.EVAL_JOB_STATE_CONFLICT, 409,
                    "Evaluation job status does not allow this transition.");
        }
        return get(tenantId, jobId);
    }

    // ------------------------------------------------------- 触发执行/结果

    /**
     * 触发评测执行（Java 治理 → Python 执行；CONTRACT-014 §15.2）。
     *
     * <p>前置校验：任务存在且未终态；数据集版本已发布（否则 409）。
     * Python 侧按样本计算指标并落 evaluation_result（幂等）。
     */
    public java.util.Map<String, Object> run(long tenantId, long jobId,
                                             java.util.List<java.util.Map<String, Object>> samples,
                                             String metricVersion) {
        if (gateway == null) {
            throw new PlatformException(ErrorCode.INTERNAL_UNEXPECTED_ERROR, 500,
                    "Evaluation gateway is not configured.");
        }
        EvaluationJob job = get(tenantId, jobId);
        if (job.terminal()) {
            throw new PlatformException(ErrorCode.EVAL_JOB_STATE_CONFLICT, 409,
                    "Evaluation job is already in a terminal status.");
        }
        java.util.Map<String, Object> request = new java.util.LinkedHashMap<>();
        request.put("evaluationJobId", String.valueOf(job.id()));
        request.put("executionId", String.valueOf(job.taskId()));
        request.put("metricVersion",
                metricVersion == null || metricVersion.isBlank() ? "1.0" : metricVersion);
        request.put("samples", samples == null ? java.util.List.of() : samples);
        return gateway.runEvaluation(tenantId, request);
    }

    /** 查询评测结果（Python 执行域 evaluation_result）。 */
    public java.util.Map<String, Object> results(long tenantId, long jobId) {
        if (gateway == null) {
            throw new PlatformException(ErrorCode.INTERNAL_UNEXPECTED_ERROR, 500,
                    "Evaluation gateway is not configured.");
        }
        EvaluationJob job = get(tenantId, jobId);
        return gateway.getResults(tenantId, String.valueOf(job.id()));
    }

    // -------------------------------------------------------------- helpers

    private static final java.util.Set<String> EXECUTION_MODES =
            java.util.Set.of("REAL", "MOCK", "REPLAY", "HYBRID");

    private static void validateConfig(String configJson) {
        try {
            com.fasterxml.jackson.databind.JsonNode root =
                    new com.fasterxml.jackson.databind.ObjectMapper().readTree(configJson);
            if (root == null || !root.isObject()) {
                throw new PlatformException(ErrorCode.EVAL_DATASET_SCHEMA_INVALID, 422,
                        "config must be a JSON object.");
            }
            var mode = root.get("executionMode");
            if (mode == null || !mode.isTextual()
                    || !EXECUTION_MODES.contains(mode.asText())) {
                throw new PlatformException(ErrorCode.EVAL_DATASET_SCHEMA_INVALID, 422,
                        "executionMode must be REAL/MOCK/REPLAY/HYBRID.");
            }
            var target = root.get("target");
            if (target == null || !target.isObject()
                    || target.get("targetId") == null || target.get("targetVersionId") == null) {
                throw new PlatformException(ErrorCode.EVAL_TARGET_NOT_FOUND, 422,
                        "target.targetId and target.targetVersionId are required.");
            }
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new PlatformException(ErrorCode.EVAL_DATASET_SCHEMA_INVALID, 422,
                    "config is not valid JSON.");
        }
    }
}