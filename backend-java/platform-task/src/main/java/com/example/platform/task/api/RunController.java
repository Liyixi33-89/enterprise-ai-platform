package com.example.platform.task.api;

import com.example.platform.common.api.ApiResponse;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.common.identity.AuthenticatedActor;
import com.example.platform.task.application.run.RunControlService;
import com.example.platform.task.application.run.RunCreateService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Run 创建与控制 API（API契约 §2；public-v1.yaml {@code /ai/runs*}；M2.1）。
 *
 * <p>端点：
 * <ul>
 *   <li>{@code POST /api/v1/ai/runs} — 创建 Run（agentVersionId / workflowVersionId 二选一；
 *       必带 Idempotency-Key；202 返回 runId/taskId/eventsUrl）；</li>
 *   <li>{@code POST /api/v1/ai/runs/{runId}/cancel} — 请求取消（CANCEL_REQUESTED 意图，不是终态）；</li>
 *   <li>{@code POST /api/v1/ai/runs/{runId}/resume} — 请求恢复（原 Manifest）。</li>
 * </ul>
 *
 * <p>⚠️ tenantId / userId 取自 JWT 主体，不接收客户端自报（AI-RULE-SEC-004）。
 */
@RestController
@RequestMapping("/api/v1/ai/runs")
public class RunController {

    private final RunCreateService createService;
    private final RunControlService controlService;

    public RunController(RunCreateService createService, RunControlService controlService) {
        this.createService = createService;
        this.controlService = controlService;
    }

    @PostMapping
    @PreAuthorize("hasAuthority('run:create')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> create(
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateRunRequest request) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "Idempotency-Key is required.");
        }
        AuthenticatedActor actor = actor();
        RunCreateService.CreateResult result = createService.create(actor.tenantId(), actor.userId(),
                idempotencyKey, new RunCreateService.CreateRunCommand(
                        request.agentVersionId(), request.workflowVersionId(), request.targetId(),
                        request.inputRef(), request.deadlineAt()));
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("runId", String.valueOf(result.runId()));
        data.put("taskId", String.valueOf(result.taskId()));
        data.put("eventsUrl", result.eventsUrl());
        data.put("idempotentHit", result.idempotentHit());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(ApiResponse.of(data));
    }

    @PostMapping("/{runId}/cancel")
    @PreAuthorize("hasAuthority('run:cancel')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> cancel(
            @PathVariable("runId") long runId,
            @RequestBody(required = false) CancelRequest request) {
        AuthenticatedActor actor = actor();
        RunControlService.ControlResult result = controlService.cancel(
                actor.tenantId(), actor.userId(), runId, request == null ? null : request.reason());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("runId", String.valueOf(result.runId()));
        data.put("status", result.status());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(ApiResponse.of(data));
    }

    @PostMapping("/{runId}/resume")
    @PreAuthorize("hasAuthority('run:resume')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> resume(
            @PathVariable("runId") long runId,
            @RequestBody(required = false) ResumeRequest request) {
        AuthenticatedActor actor = actor();
        RunControlService.ControlResult result = controlService.resume(
                actor.tenantId(), actor.userId(), runId,
                request == null ? null : request.checkpointRef());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("runId", String.valueOf(result.runId()));
        data.put("status", result.status());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(ApiResponse.of(data));
    }

    private static AuthenticatedActor actor() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null
                || !(authentication.getPrincipal() instanceof AuthenticatedActor actor)) {
            throw new PlatformException(ErrorCode.UNAUTHORIZED, 401, "Authentication required.");
        }
        return actor;
    }

    /** 创建 Run 请求体（agentVersionId / workflowVersionId 二选一）。 */
    public record CreateRunRequest(
            Long agentVersionId,
            Long workflowVersionId,
            Long targetId,
            String inputRef,
            Instant deadlineAt) {
    }

    /** 取消请求体。 */
    public record CancelRequest(String reason) {
    }

    /** 恢复请求体。 */
    public record ResumeRequest(String checkpointRef) {
    }
}