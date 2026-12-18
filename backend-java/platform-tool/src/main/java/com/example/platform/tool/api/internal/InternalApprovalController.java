package com.example.platform.tool.api.internal;

import com.example.platform.security.application.service.ServiceIdentityContext;
import com.example.platform.tool.application.approval.ApprovalConsumeService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Java 内部 API：审批票据一次性 CAS 消费（供 Python AI Engine 调用）。
 *
 * <p>契约：contracts/openapi/java-platform/internal-v1.yaml
 * POST /internal/v1/approvals/{approvalId}/consume。
 *
 * <p>⚠️ 必须经服务身份验证（{@code ServiceIdentityFilter}）——不接收浏览器 Bearer；
 * 不接收客户端自报 tenant（租户来自服务身份绑定上下文）。
 */
@RestController
@RequestMapping("/internal/v1/approvals")
public class InternalApprovalController {

    private final ApprovalConsumeService service;

    public InternalApprovalController(ApprovalConsumeService service) {
        this.service = service;
    }

    @PostMapping("/{approvalId}/consume")
    public ResponseEntity<ConsumeResponse> consume(
            @PathVariable("approvalId") long approvalId,
            @RequestBody ConsumeApprovalRequest request,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey) {
        // 租户上下文来自已验证的服务身份断言（不取客户端自报头，AI-RULE-SEC-004）
        long tenantId = ServiceIdentityContext.require().tenantId();
        ApprovalConsumeService.ConsumeRequest consumeRequest = new ApprovalConsumeService.ConsumeRequest(
                Long.parseLong(request.runId()),
                Long.parseLong(request.toolVersionId()),
                Long.parseLong(request.userId()),
                request.action(),
                request.argsHash(),
                request.nonce());
        ApprovalConsumeService.ConsumeReceipt receipt =
                service.consume(tenantId, approvalId, consumeRequest, idempotencyKey);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new ConsumeResponse(
                        String.valueOf(receipt.approvalId()),
                        receipt.status(),
                        receipt.consumptionId(),
                        receipt.consumedAt() == null ? null : receipt.consumedAt().toString(),
                        receipt.idempotentReplay()));
    }

    private static long parseTenant(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("tenant context is required");
        }
        return Long.parseLong(raw.trim());
    }

    /** 消费回执（no-store）。 */
    public record ConsumeResponse(
            String approvalId,
            String status,
            String consumptionId,
            String consumedAt,
            boolean idempotentReplay) {
    }
}