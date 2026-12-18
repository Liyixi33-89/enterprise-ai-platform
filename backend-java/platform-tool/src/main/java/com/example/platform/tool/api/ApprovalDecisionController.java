package com.example.platform.tool.api;

import com.example.platform.common.api.ApiResponse;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.common.identity.AuthenticatedActor;
import com.example.platform.tool.application.approval.ApprovalDecisionService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 审批决策公网 API（POST /api/v1/approvals/{approvalId}/decision）。
 *
 * <p>契约：contracts/openapi/java-platform/public-v1.yaml（operationId decideApproval）；
 * API契约 §2「审批人决策（APPROVE / REJECT），不接受模型自行批准；校验审批人权限，禁止重复决策」。
 *
 * <p>⚠️ 租户上下文与审批人来自已认证主体（JWT），不接收客户端自报；
 * 方法级授权要求 {@code tool:approve}（AUTH-SPEC-001 §14.6 建议动作）。
 */
@RestController
@RequestMapping("/api/v1/approvals")
public class ApprovalDecisionController {

    private final ApprovalDecisionService service;

    public ApprovalDecisionController(ApprovalDecisionService service) {
        this.service = service;
    }

    @PostMapping("/{approvalId}/decision")
    @PreAuthorize("hasAuthority('tool:approve')")
    public ApiResponse<DecisionResponse> decide(
            @PathVariable("approvalId") long approvalId,
            @Valid @RequestBody DecisionRequest request,
            Authentication authentication) {
        AuthenticatedActor actor = actor(authentication);
        ApprovalDecisionService.DecisionReceipt receipt = service.decide(
                actor.tenantId(), approvalId, actor.userId(),
                new ApprovalDecisionService.DecisionRequest(request.decision(), request.comment()));
        return ApiResponse.of(new DecisionResponse(
                String.valueOf(receipt.approvalId()),
                receipt.status(),
                String.valueOf(receipt.approverUserId()),
                receipt.decision(),
                receipt.decidedAt().toString()));
    }

    private static AuthenticatedActor actor(Authentication authentication) {
        if (authentication == null
                || !(authentication.getPrincipal() instanceof AuthenticatedActor actor)) {
            throw new PlatformException(ErrorCode.UNAUTHORIZED, 401, "Authentication required.");
        }
        return actor;
    }

    /** 决策请求体（APPROVE / REJECT + 可选备注）。 */
    public record DecisionRequest(
            @NotBlank @Pattern(regexp = "^(APPROVE|REJECT)$") String decision,
            @Size(max = 2000) String comment) {
    }

    /** 决策响应。 */
    public record DecisionResponse(
            String approvalId,
            String status,
            String approverUserId,
            String decision,
            String decidedAt) {
    }
}