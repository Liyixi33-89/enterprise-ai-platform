package com.example.platform.billing.api;

import com.example.platform.billing.application.bill.BillReconciliationService;
import com.example.platform.billing.application.bill.BillReconciliationService.ImportResult;
import com.example.platform.billing.domain.bill.BillImport;
import com.example.platform.billing.domain.bill.BillReconciliation;
import com.example.platform.common.api.ApiResponse;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.common.identity.AuthenticatedActor;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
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

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 供应商账单导入与核对 API（PRD-16 FR-16-012）。
 *
 * <p>授权：查询 {@code bill:view}；导入 {@code bill:import}；差异处理 {@code bill:reconcile}。
 * <p>⚠️ 差异处理只更新核对记录状态，不覆盖正式 Usage Ledger。
 */
@RestController
@RequestMapping("/api/v1/bills")
public class BillController {

    private final BillReconciliationService service;

    public BillController(BillReconciliationService service) {
        this.service = service;
    }

    @GetMapping("/imports")
    @PreAuthorize("hasAuthority('bill:view')")
    public ApiResponse<PageResponse> listImports(
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        long tenantId = actor().tenantId();
        List<Map<String, Object>> items = service.listImports(tenantId, page, size).stream()
                .map(BillController::importView).toList();
        return ApiResponse.of(new PageResponse(items, service.countImports(tenantId), page, size));
    }

    @GetMapping("/imports/{importId}")
    @PreAuthorize("hasAuthority('bill:view')")
    public ApiResponse<Map<String, Object>> getImport(@PathVariable("importId") long importId) {
        return ApiResponse.of(importView(service.getImport(actor().tenantId(), importId)));
    }

    @GetMapping("/imports/{importId}/reconciliations")
    @PreAuthorize("hasAuthority('bill:view')")
    public ApiResponse<List<Map<String, Object>>> listReconciliations(
            @PathVariable("importId") long importId) {
        return ApiResponse.of(service.listReconciliations(actor().tenantId(), importId).stream()
                .map(BillController::reconciliationView).toList());
    }

    /** 导入供应商账单并立即核对（同 sourceHash 幂等）。 */
    @PostMapping("/imports")
    @PreAuthorize("hasAuthority('bill:import')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> importBill(
            @Valid @RequestBody ImportRequest request) {
        AuthenticatedActor actor = actor();
        ImportResult result = service.importAndReconcile(actor.tenantId(), actor.userId(),
                new BillReconciliationService.ImportCommand(
                        request.importCode(), request.providerId(), request.billPeriodStart(),
                        request.billPeriodEnd(), request.sourceRef(), request.sourceHash(),
                        request.currency(),
                        request.records() == null ? List.of() : request.records().stream()
                                .map(r -> new BillReconciliationService.BillRecordInput(
                                        r.providerRecordId(), r.modelId(), r.usageQuantity(),
                                        r.amount(), r.occurredAt(), r.rawJson()))
                                .toList()));
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("billImport", importView(result.billImport()));
        data.put("created", result.created());
        data.put("reconciliations", result.reconciliations().stream()
                .map(BillController::reconciliationView).toList());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(ApiResponse.of(data));
    }

    /** 处理账单差异（OPEN → RESOLVED/IGNORED/ESCALATED）。 */
    @PostMapping("/reconciliations/{reconciliationId}/resolve")
    @PreAuthorize("hasAuthority('bill:reconcile')")
    public ApiResponse<Map<String, Object>> resolve(
            @PathVariable("reconciliationId") long reconciliationId,
            @Valid @RequestBody ResolveRequest request) {
        AuthenticatedActor actor = actor();
        BillReconciliation r = service.resolve(actor.tenantId(), actor.userId(), reconciliationId,
                request.resolutionStatus(), request.note());
        return ApiResponse.of(reconciliationView(r));
    }

    private static Map<String, Object> importView(BillImport b) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("importId", String.valueOf(b.id()));
        m.put("importCode", b.importCode());
        m.put("providerId", String.valueOf(b.providerId()));
        m.put("billPeriodStart", b.billPeriodStart() == null ? null : b.billPeriodStart().toString());
        m.put("billPeriodEnd", b.billPeriodEnd() == null ? null : b.billPeriodEnd().toString());
        m.put("sourceRef", b.sourceRef());
        m.put("sourceHash", b.sourceHash());
        m.put("currency", b.currency());
        m.put("recordCount", b.recordCount());
        m.put("matchedCount", b.matchedCount());
        m.put("diffCount", b.diffCount());
        m.put("status", b.status());
        m.put("importedAt", b.importedAt() == null ? null : b.importedAt().toString());
        return m;
    }

    private static Map<String, Object> reconciliationView(BillReconciliation r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("reconciliationId", String.valueOf(r.id()));
        m.put("billImportId", String.valueOf(r.billImportId()));
        m.put("billRecordId", r.billRecordId() == null ? null : String.valueOf(r.billRecordId()));
        m.put("usageLedgerId", r.usageLedgerId() == null ? null : String.valueOf(r.usageLedgerId()));
        m.put("usageChargeId", r.usageChargeId() == null ? null : String.valueOf(r.usageChargeId()));
        m.put("providerId", String.valueOf(r.providerId()));
        m.put("modelId", r.modelId() == null ? null : String.valueOf(r.modelId()));
        m.put("resultCode", r.resultCode());
        m.put("platformAmount", decimal(r.platformAmount()));
        m.put("providerAmount", decimal(r.providerAmount()));
        m.put("amountDifference", decimal(r.amountDifference()));
        m.put("platformQuantity", decimal(r.platformQuantity()));
        m.put("providerQuantity", decimal(r.providerQuantity()));
        m.put("currency", r.currency());
        m.put("resolutionStatus", r.resolutionStatus());
        m.put("resolutionNote", r.resolutionNote());
        m.put("resolvedAt", r.resolvedAt() == null ? null : r.resolvedAt().toString());
        return m;
    }

    private static String decimal(BigDecimal v) {
        return v == null ? null : v.toPlainString();
    }

    private static AuthenticatedActor actor() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null
                || !(authentication.getPrincipal() instanceof AuthenticatedActor actor)) {
            throw new PlatformException(ErrorCode.UNAUTHORIZED, 401, "Authentication required.");
        }
        return actor;
    }

    public record ImportRequest(
            @NotBlank String importCode,
            @NotNull Long providerId,
            @NotNull Instant billPeriodStart,
            @NotNull Instant billPeriodEnd,
            @NotBlank String sourceRef,
            @NotBlank @Pattern(regexp = "^[0-9a-f]{64}$") String sourceHash,
            @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String currency,
            List<RecordRequest> records) {
    }

    public record RecordRequest(
            @NotBlank String providerRecordId,
            Long modelId,
            BigDecimal usageQuantity,
            @NotNull BigDecimal amount,
            @NotNull Instant occurredAt,
            String rawJson) {
    }

    public record ResolveRequest(@NotBlank String resolutionStatus, @NotBlank String note) {
    }

    public record PageResponse(List<Map<String, Object>> items, long total, int page, int size) {
    }
}