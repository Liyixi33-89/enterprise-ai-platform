package com.example.platform.tool.api.internal;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.security.application.service.ServiceIdentityContext;
import com.example.platform.tool.application.approval.ApprovalRequestService;
import com.example.platform.tool.domain.approval.ApprovalRecord;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Java 内部 API：审批状态查询（CONTRACT-010 §8.3 / §11.1；M6.2）。
 *
 * <p>Python 恢复执行前必须查询 Java 权威审批状态，**不能只读本地 checkpoint**
 * （CONTRACT-010 §8.3：「Checkpoint 是恢复执行的依据，不是审批事实的权威来源」）。
 *
 * <p>⚠️ 租户来自已验证的服务身份断言（不接受客户端自报）；审批状态为只读、禁止缓存。
 */
@RestController
@RequestMapping("/internal/v1/approvals")
public class InternalApprovalQueryController {

    private final ApprovalRequestService service;

    public InternalApprovalQueryController(ApprovalRequestService service) {
        this.service = service;
    }

    @GetMapping("/{approvalId}")
    public ResponseEntity<ApprovalStateResponse> get(@PathVariable("approvalId") long approvalId) {
        long tenantId = ServiceIdentityContext.require().tenantId();
        ApprovalRecord record = service.get(tenantId, approvalId)
                .orElseThrow(() -> new PlatformException(ErrorCode.APPROVAL_NOT_FOUND, 404,
                        "Approval not found."));
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new ApprovalStateResponse(
                        String.valueOf(record.id()),
                        record.status().name(),
                        String.valueOf(record.runId()),
                        String.valueOf(record.toolVersionId()),
                        String.valueOf(record.requesterUserId()),
                        record.actionCode(),
                        record.inputHash(),
                        record.expiresAt() == null ? null : record.expiresAt().toString()));
    }

    @GetMapping("/by-run/{runId}")
    public ResponseEntity<Map<String, Object>> listByRun(@PathVariable("runId") long runId) {
        long tenantId = ServiceIdentityContext.require().tenantId();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("runId", String.valueOf(runId));
        data.put("approvals", service.listByRun(tenantId, runId).stream()
                .map(r -> {
                    Map<String, Object> view = new LinkedHashMap<>();
                    view.put("approvalId", String.valueOf(r.id()));
                    view.put("status", r.status().name());
                    view.put("actionCode", r.actionCode());
                    view.put("inputHash", r.inputHash());
                    view.put("toolVersionId", String.valueOf(r.toolVersionId()));
                    view.put("requesterUserId", String.valueOf(r.requesterUserId()));
                    view.put("expiresAt", r.expiresAt() == null ? null : r.expiresAt().toString());
                    return view;
                }).toList());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(data);
    }

    /** 审批权威状态视图（Python 恢复前查询）。 */
    public record ApprovalStateResponse(
            String approvalId,
            String status,
            String runId,
            String toolVersionId,
            String requesterUserId,
            String actionCode,
            String inputHash,
            String expiresAt) {
    }
}
