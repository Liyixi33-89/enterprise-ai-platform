package com.example.platform.tool.api.approval;

import com.example.platform.common.api.ApiResponse;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.common.identity.AuthenticatedActor;
import com.example.platform.tool.application.approval.ApprovalPolicyService;
import com.example.platform.tool.domain.approval.ApprovalPolicy;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

/**
 * 审批策略管理 API（/api/v1/approval-policies；DB-008 §6；PRD-07 TOOL-REQ-053/092）。
 *
 * <p>⚠️ 这是本仓库补充的公共端点（public-v1.yaml 尚未登记，已登记到开发任务清单的范围限制）；
 * 方法级授权要求 {@code tool:publish} / {@code tool:view}（审批策略属 Tool 风险与策略管理，
 * AUTH-SPEC-001 §15.2）。
 *
 * <p>策略版本化：创建 = 同 policy_code 的 maxVersion+1（DRAFT）；发布 = DRAFT → PUBLISHED（CAS）。
 */
@RestController
@RequestMapping("/api/v1/approval-policies")
public class ApprovalPolicyController {

    private final ApprovalPolicyService service;

    public ApprovalPolicyController(ApprovalPolicyService service) {
        this.service = service;
    }

    @PostMapping
    @PreAuthorize("hasAuthority('tool:publish')")
    public ResponseEntity<ApiResponse<PolicyView>> create(
            @Valid @RequestBody CreatePolicyRequest request) {
        long tenantId = actor().tenantId();
        ApprovalPolicy policy = service.create(tenantId, new ApprovalPolicyService.CreatePolicyCommand(
                request.policyCode(), request.policyName(), request.riskLevel(),
                request.approvalMode(), request.approvalConfigJson(),
                request.effectiveAt(), request.expiredAt()));
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.of(PolicyView.from(policy)));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('tool:view')")
    public ApiResponse<PageResponse<PolicyView>> list(
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        long tenantId = actor().tenantId();
        List<PolicyView> items = service.list(tenantId, page, size).stream()
                .map(PolicyView::from).toList();
        return ApiResponse.of(new PageResponse<>(items, service.count(tenantId), page, size));
    }

    @GetMapping("/{policyId}")
    @PreAuthorize("hasAuthority('tool:view')")
    public ApiResponse<PolicyView> get(@PathVariable("policyId") long policyId) {
        return ApiResponse.of(PolicyView.from(service.get(actor().tenantId(), policyId)));
    }

    @PostMapping("/{policyId}/publish")
    @PreAuthorize("hasAuthority('tool:publish')")
    public ApiResponse<PolicyView> publish(@PathVariable("policyId") long policyId) {
        return ApiResponse.of(PolicyView.from(service.publish(actor().tenantId(), policyId)));
    }

    private static AuthenticatedActor actor() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null
                || !(authentication.getPrincipal() instanceof AuthenticatedActor actor)) {
            throw new PlatformException(ErrorCode.UNAUTHORIZED, 401, "Authentication required.");
        }
        return actor;
    }

    /** 创建策略请求。 */
    public record CreatePolicyRequest(
            @NotBlank @Size(max = 100) String policyCode,
            @NotBlank @Size(max = 200) String policyName,
            @NotBlank @Pattern(regexp = "^(LOW|MEDIUM|HIGH|CRITICAL)$") String riskLevel,
            @NotBlank @Pattern(regexp = "^(NONE|SINGLE|MULTI|QUORUM)$") String approvalMode,
            String approvalConfigJson,
            Instant effectiveAt,
            Instant expiredAt) {
    }

    /** 策略视图（id 为字符串；policyVersion 为整数）。 */
    public record PolicyView(
            String policyId,
            String policyCode,
            String policyName,
            int policyVersion,
            String riskLevel,
            String approvalMode,
            String approvalConfigJson,
            String status,
            String effectiveAt,
            String expiredAt,
            long rowVersion) {

        static PolicyView from(ApprovalPolicy p) {
            return new PolicyView(String.valueOf(p.id()), p.policyCode(), p.policyName(),
                    p.policyVersion(), p.riskLevel(), p.approvalMode(), p.approvalConfigJson(),
                    p.status(),
                    p.effectiveAt() == null ? null : p.effectiveAt().toString(),
                    p.expiredAt() == null ? null : p.expiredAt().toString(),
                    p.rowVersion());
        }
    }

    /** 分页响应。 */
    public record PageResponse<T>(List<T> items, long total, int page, int size) {
    }
}