package com.example.platform.evaluation.api;

import com.example.platform.common.api.ApiResponse;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.common.identity.AuthenticatedActor;
import com.example.platform.evaluation.application.EvaluationDatasetService;
import com.example.platform.evaluation.application.EvaluationJobService;
import com.example.platform.evaluation.domain.EvaluationDataset;
import com.example.platform.evaluation.domain.EvaluationJob;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 评测治理 API（CONTRACT-014 §15.1；M7.1）。
 *
 * <p>权限：evaluation:view / evaluation:create / evaluation:manage_dataset。
 *
 * <p>⚠️ Java 是评测**治理**中心（数据集/任务/状态投影）；执行与指标计算在 Python。
 */
@RestController
@RequestMapping("/api/v1/evaluations")
public class EvaluationController {

    private final EvaluationDatasetService datasetService;
    private final EvaluationJobService jobService;

    public EvaluationController(EvaluationDatasetService datasetService,
                                EvaluationJobService jobService) {
        this.datasetService = datasetService;
        this.jobService = jobService;
    }

    // ------------------------------------------------------------- datasets

    @GetMapping("/datasets")
    @PreAuthorize("hasAuthority('evaluation:view')")
    public ApiResponse<List<Map<String, Object>>> listDatasets(
            @RequestParam(name = "limit", defaultValue = "50") int limit,
            @RequestParam(name = "offset", defaultValue = "0") int offset) {
        return ApiResponse.of(datasetService.list(actor().tenantId(), limit, offset).stream()
                .map(EvaluationController::datasetView).toList());
    }

    @PostMapping("/datasets")
    @PreAuthorize("hasAuthority('evaluation:manage_dataset')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> createDataset(
            @Valid @RequestBody CreateDatasetRequest request) {
        EvaluationDataset created = datasetService.create(actor().tenantId(),
                new EvaluationDatasetService.CreateDatasetCommand(request.code(),
                        request.sampleObjectRef(), request.sourcePolicy(),
                        request.aclPolicy(), request.hash()));
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.of(datasetView(created)));
    }

    @GetMapping("/datasets/{datasetId}")
    @PreAuthorize("hasAuthority('evaluation:view')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getDataset(
            @PathVariable("datasetId") long datasetId) {
        EvaluationDataset dataset = datasetService.get(actor().tenantId(), datasetId);
        return ResponseEntity.ok().header("ETag", "\"" + dataset.rowVersion() + "\"")
                .body(ApiResponse.of(datasetView(dataset)));
    }

    @PostMapping("/datasets/{datasetId}/publish")
    @PreAuthorize("hasAuthority('evaluation:manage_dataset')")
    public ApiResponse<Map<String, Object>> publishDataset(
            @PathVariable("datasetId") long datasetId,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        long expected = requireRowVersion(ifMatch);
        return ApiResponse.of(datasetView(
                datasetService.publish(actor().tenantId(), datasetId, expected)));
    }

    @PostMapping("/datasets/{datasetId}/archive")
    @PreAuthorize("hasAuthority('evaluation:manage_dataset')")
    public ApiResponse<Map<String, Object>> archiveDataset(
            @PathVariable("datasetId") long datasetId,
            @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        long expected = requireRowVersion(ifMatch);
        return ApiResponse.of(datasetView(
                datasetService.archive(actor().tenantId(), datasetId, expected)));
    }

    // ---------------------------------------------------------------- jobs

    @GetMapping
    @PreAuthorize("hasAuthority('evaluation:view')")
    public ApiResponse<List<Map<String, Object>>> listJobs(
            @RequestParam(name = "limit", defaultValue = "50") int limit,
            @RequestParam(name = "offset", defaultValue = "0") int offset) {
        return ApiResponse.of(jobService.list(actor().tenantId(), limit, offset).stream()
                .map(EvaluationController::jobView).toList());
    }

    @PostMapping
    @PreAuthorize("hasAuthority('evaluation:create')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> createJob(
            @Valid @RequestBody CreateJobRequest request) {
        EvaluationJob created = jobService.create(actor().tenantId(),
                new EvaluationJobService.CreateJobCommand(Long.parseLong(request.datasetId()),
                        request.datasetVersion(), Long.parseLong(request.taskId()),
                        request.config()));
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(jobView(created)));
    }

    @GetMapping("/{jobId}")
    @PreAuthorize("hasAuthority('evaluation:view')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getJob(
            @PathVariable("jobId") long jobId) {
        EvaluationJob job = jobService.get(actor().tenantId(), jobId);
        return ResponseEntity.ok().header("ETag", "\"" + job.rowVersion() + "\"")
                .body(ApiResponse.of(jobView(job)));
    }

    /**
     * 状态投影迁移（内部/受控；CONTRACT-014 §6.5）。
     * 终态唯一：终态后再迁移 → 409 EVAL_JOB_STATE_CONFLICT。
     */
    @PostMapping("/{jobId}/status")
    @PreAuthorize("hasAuthority('evaluation:create')")
    public ApiResponse<Map<String, Object>> transition(
            @PathVariable("jobId") long jobId,
            @RequestBody TransitionRequest request) {
        return ApiResponse.of(jobView(jobService.transition(actor().tenantId(), jobId,
                request.fromStatus(), request.targetStatus())));
    }

    // ------------------------------------------------- 触发执行 / 结果查询

    /**
     * 触发评测执行（CONTRACT-014 §15.2：Java 治理 → Python 执行）。
     *
     * <p>请求体：{@code samples[]}（样本 Envelope）+ 可选 {@code metricVersion}。
     * 返回 Python 计算出的指标结果与 summary（已幂等落 evaluation_result）。
     */
    @PostMapping("/{jobId}/run")
    @PreAuthorize("hasAuthority('evaluation:create')")
    public ApiResponse<Map<String, Object>> run(
            @PathVariable("jobId") long jobId,
            @RequestBody(required = false) RunRequest request) {
        RunRequest body = request == null ? new RunRequest(null, null) : request;
        return ApiResponse.of(jobService.run(actor().tenantId(), jobId, body.samples(),
                body.metricVersion()));
    }

    /** 查询评测结果（Python 执行域产出；同租户隔离）。 */
    @GetMapping("/{jobId}/results")
    @PreAuthorize("hasAuthority('evaluation:view')")
    public ApiResponse<Map<String, Object>> results(@PathVariable("jobId") long jobId) {
        return ApiResponse.of(jobService.results(actor().tenantId(), jobId));
    }

    // -------------------------------------------------------------- helpers

    private static long requireRowVersion(String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_PRECONDITION_REQUIRED, 428,
                    "If-Match header is required.");
        }
        String raw = ifMatch.trim();
        if (raw.startsWith("W/")) {
            raw = raw.substring(2);
        }
        if (raw.startsWith("\"") && raw.endsWith("\"") && raw.length() >= 2) {
            raw = raw.substring(1, raw.length() - 1);
        }
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException ex) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "If-Match must be a row version.");
        }
    }

    private static AuthenticatedActor actor() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null
                || !(authentication.getPrincipal() instanceof AuthenticatedActor actor)) {
            throw new PlatformException(ErrorCode.UNAUTHORIZED, 401, "Authentication required.");
        }
        return actor;
    }

    private static Map<String, Object> datasetView(EvaluationDataset d) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("datasetId", String.valueOf(d.id()));
        view.put("code", d.code());
        view.put("version", d.version());
        view.put("hash", d.hash());
        view.put("status", d.status());
        view.put("sampleObjectRef", d.sampleObjectRef());
        view.put("rowVersion", d.rowVersion());
        return view;
    }

    private static Map<String, Object> jobView(EvaluationJob j) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("jobId", String.valueOf(j.id()));
        view.put("taskId", String.valueOf(j.taskId()));
        view.put("datasetId", String.valueOf(j.datasetId()));
        view.put("datasetVersion", j.datasetVersion());
        view.put("status", j.statusProjection());
        view.put("rowVersion", j.rowVersion());
        return view;
    }

    /** 创建数据集请求。 */
    public record CreateDatasetRequest(
            @NotBlank String code,
            String sampleObjectRef,
            String sourcePolicy,
            String aclPolicy,
            @NotBlank String hash) {
    }

    /** 创建评测任务请求。 */
    public record CreateJobRequest(
            @NotBlank String datasetId,
            int datasetVersion,
            @NotBlank String taskId,
            String config) {
    }

    /** 状态迁移请求。 */
    public record TransitionRequest(@NotBlank String fromStatus,
                                    @NotBlank String targetStatus) {
    }

    /** 触发评测执行请求（samples 为样本 Envelope 列表）。 */
    public record RunRequest(java.util.List<java.util.Map<String, Object>> samples,
                             String metricVersion) {
    }
}