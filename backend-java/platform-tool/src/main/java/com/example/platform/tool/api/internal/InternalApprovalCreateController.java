package com.example.platform.tool.api.internal;

import com.example.platform.security.application.service.ServiceIdentityContext;
import com.example.platform.tool.application.approval.ApprovalRequestService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Java 内部 API：创建审批请求（供 Python AI Engine 调用；CONTRACT-010 §14.2）。
 *
 * <p>POST /internal/v1/approvals —— 创建 PENDING 审批申请（绑定 run/toolVersion/action/inputHash/policy）。
 * 租户来自已验证的服务身份（ServiceIdentityFilter），不取客户端自报。
 */
@RestController
@RequestMapping("/internal/v1/approvals")
public class InternalApprovalCreateController {

    private final ApprovalRequestService service;

    public InternalApprovalCreateController(ApprovalRequestService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<CreatedApprovalResponse> create(
            @Valid @RequestBody CreateApprovalBody request) {
        long tenantId = ServiceIdentityContext.require().tenantId();
        var created = service.create(tenantId, new ApprovalRequestService.CreateApprovalCommand(
                request.runId(), request.taskId(), request.requesterUserId(), request.toolId(),
                request.toolVersionId(), request.policyId(), request.actionCode(),
                request.inputHash(), request.resourceScopeJson(), request.requestSummaryJson(),
                request.ttlSeconds()));
        return ResponseEntity.status(HttpStatus.CREATED).body(new CreatedApprovalResponse(
                String.valueOf(created.id()), created.approvalCode(), created.status().name(),
                created.actionCode(), created.inputHash(),
                created.expiresAt() == null ? null : created.expiresAt().toString()));
    }

    /** 创建审批请求体（内部 API）。 */
    public record CreateApprovalBody(
            @NotBlank String runId,
            String taskId,
            @NotBlank String requesterUserId,
            @NotBlank String toolId,
            @NotBlank String toolVersionId,
            @NotBlank String policyId,
            @NotBlank String actionCode,
            @NotBlank @Pattern(regexp = "^[0-9a-f]{64}$") String inputHash,
            String resourceScopeJson,
            String requestSummaryJson,
            Long ttlSeconds) {
    }

    /** 创建审批响应。 */
    public record CreatedApprovalResponse(
            String approvalId,
            String approvalCode,
            String status,
            String actionCode,
            String inputHash,
            String expiresAt) {
    }
}