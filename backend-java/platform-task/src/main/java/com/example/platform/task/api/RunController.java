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
import org.springframework.web.bind.annotation.GetMapping;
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
    private final com.example.platform.task.application.projection.RunEventProxyService eventProxyService;
    private final com.example.platform.task.domain.projection.RunProjectionRepository projectionRepository;

    public RunController(RunCreateService createService, RunControlService controlService,
                         com.example.platform.task.application.projection.RunEventProxyService eventProxyService,
                         com.example.platform.task.domain.projection.RunProjectionRepository projectionRepository) {
        this.createService = createService;
        this.controlService = controlService;
        this.eventProxyService = eventProxyService;
        this.projectionRepository = projectionRepository;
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

    /**
     * SSE 观察 Run（断线续传；CONTRACT-008 §16；API契约 §2；M2.2）。
     *
     * <p>⚠️ GET 只读：不创建、不取消运行（断线 ≠ 取消）。
     * Last-Event-ID 为 eventSeq 游标；过期 410、未来/非法 422、撤权 404。
     * 每次请求重新校验权限（@PreAuthorize run:view + 归属校验），不信任令牌内快照。
     * <p>本端点返回已持久化事件的 SSE 帧（text/event-stream）；实时增量由后续事件消费驱动或
     * 代理层轮询（当前实现：单次请求内重放 + 终态提示）。
     */
    @GetMapping("/{runId}/events")
    @PreAuthorize("hasAuthority('run:view')")
    public ResponseEntity<String> streamEvents(
            @PathVariable("runId") long runId,
            @RequestHeader(name = "Last-Event-ID", required = false) String lastEventId) {
        AuthenticatedActor actor = actor();
        // 每次请求重新校验查看权限：run 归属 + 当前权限码（Authentication 已由过滤器按 DB epoch 重建）
        boolean authorized = hasViewPermission(actor);
        // 先同步校验（410/422/404 必须在响应头发出前返回）
        var result = eventProxyService.replay(actor.tenantId(), runId, lastEventId, authorized);
        String body = String.join("", result.frames());
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("X-Accel-Buffering", "no")
                .header("X-Stream-End", result.terminal() ? "true" : "false")
                .contentType(org.springframework.http.MediaType.TEXT_EVENT_STREAM)
                .body(body);
    }

    private static boolean hasViewPermission(AuthenticatedActor actor) {
        if (actor == null) {
            return false;
        }
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null) {
            return false;
        }
        return authentication.getAuthorities().stream()
                .anyMatch(a -> "run:view".equals(a.getAuthority()));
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