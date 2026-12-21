package com.example.platform.billing.api;

import com.example.platform.billing.application.budget.BudgetService;
import com.example.platform.billing.domain.budget.BudgetAccount;
import com.example.platform.billing.domain.budget.BudgetReservation;
import com.example.platform.billing.domain.budget.BudgetSettlement;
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
 * 预算管理 API（PRD-16 FR-16-008/009；public-v1.yaml 补登）。
 *
 * <p>授权：查询 {@code budget:view}，创建/预留/结算/释放 {@code budget:manage}。
 * <p>⚠️ 预算预留与实际消费分列返回（不得把预留当作实际消费）。
 */
@RestController
@RequestMapping("/api/v1/budgets")
public class BudgetController {

    private final BudgetService service;

    public BudgetController(BudgetService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('budget:view')")
    public ApiResponse<PageResponse> list(
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        long tenantId = actor().tenantId();
        List<Map<String, Object>> items = service.listAccounts(tenantId, page, size).stream()
                .map(BudgetController::view).toList();
        return ApiResponse.of(new PageResponse(items, service.countAccounts(tenantId), page, size));
    }

    @GetMapping("/{accountId}")
    @PreAuthorize("hasAuthority('budget:view')")
    public ApiResponse<Map<String, Object>> get(@PathVariable("accountId") long accountId) {
        return ApiResponse.of(view(service.getAccount(actor().tenantId(), accountId)));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('budget:manage')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> create(
            @Valid @RequestBody CreateBudgetRequest request) {
        BudgetAccount account = service.createAccount(actor().tenantId(),
                new BudgetService.CreateAccountCommand(
                        request.accountCode(), request.accountName(), request.scopeType(),
                        request.scopeId(), request.currency(), request.periodType(),
                        request.budgetLimit()));
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(view(account)));
    }

    /** 预算预留（幂等：同 reservationKey 返回既有预留）；额度不足 → 429 RUN_BUDGET_EXCEEDED。 */
    @PostMapping("/reservations")
    @PreAuthorize("hasAuthority('budget:manage')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> reserve(
            @Valid @RequestBody ReserveRequest request) {
        AuthenticatedActor actor = actor();
        BudgetReservation r = service.reserve(actor.tenantId(),
                new BudgetService.ReserveCommand(
                        request.budgetAccountId(), request.runId(), actor.userId(),
                        request.reservationKey(), request.amount(), request.expiresAt()));
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(reservationView(r)));
    }

    @GetMapping("/reservations")
    @PreAuthorize("hasAuthority('budget:view')")
    public ApiResponse<List<Map<String, Object>>> listReservations(
            @RequestParam("accountId") long accountId,
            @RequestParam(name = "limit", defaultValue = "50") int limit) {
        return ApiResponse.of(service.listReservations(actor().tenantId(), accountId, limit).stream()
                .map(BudgetController::reservationView).toList());
    }

    /** 预算结算（按实际费用结算，保留差异；重复结算幂等）。 */
    @PostMapping("/reservations/{reservationId}/settle")
    @PreAuthorize("hasAuthority('budget:manage')")
    public ApiResponse<Map<String, Object>> settle(@PathVariable("reservationId") long reservationId,
                                                   @Valid @RequestBody SettleRequest request) {
        BudgetSettlement s = service.settle(actor().tenantId(), reservationId,
                request.actualAmount(), request.usageLedgerId());
        return ApiResponse.of(settlementView(s));
    }

    /** 释放预留（不消费）。 */
    @PostMapping("/reservations/{reservationId}/release")
    @PreAuthorize("hasAuthority('budget:manage')")
    public ApiResponse<Map<String, Object>> release(@PathVariable("reservationId") long reservationId) {
        return ApiResponse.of(reservationView(service.release(actor().tenantId(), reservationId)));
    }

    @GetMapping("/reservations/{reservationId}/settlement")
    @PreAuthorize("hasAuthority('budget:view')")
    public ApiResponse<Map<String, Object>> settlement(@PathVariable("reservationId") long reservationId) {
        BudgetSettlement s = service.findSettlement(actor().tenantId(), reservationId);
        if (s == null) {
            throw new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                    "Budget settlement not found.");
        }
        return ApiResponse.of(settlementView(s));
    }

    private static Map<String, Object> view(BudgetAccount a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("budgetId", String.valueOf(a.id()));
        m.put("accountCode", a.accountCode());
        m.put("accountName", a.accountName());
        m.put("scopeType", a.scopeType());
        m.put("scopeId", a.scopeId() == null ? null : String.valueOf(a.scopeId()));
        m.put("currency", a.currency());
        m.put("periodType", a.periodType());
        m.put("budgetLimit", a.budgetLimit().toPlainString());
        m.put("reservedAmount", a.reservedAmount().toPlainString());
        m.put("settledAmount", a.settledAmount().toPlainString());
        m.put("availableAmount", a.available().toPlainString());
        m.put("status", a.status());
        m.put("rowVersion", a.rowVersion());
        return m;
    }

    private static Map<String, Object> reservationView(BudgetReservation r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("reservationId", String.valueOf(r.id()));
        m.put("budgetAccountId", String.valueOf(r.budgetAccountId()));
        m.put("runId", String.valueOf(r.runId()));
        m.put("reservationKey", r.reservationKey());
        m.put("amount", r.amount().toPlainString());
        m.put("currency", r.currency());
        m.put("status", r.status());
        m.put("reservedAt", r.reservedAt() == null ? null : r.reservedAt().toString());
        return m;
    }

    private static Map<String, Object> settlementView(BudgetSettlement s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("settlementId", String.valueOf(s.id()));
        m.put("reservationId", String.valueOf(s.reservationId()));
        m.put("usageLedgerId", s.usageLedgerId() == null ? null : String.valueOf(s.usageLedgerId()));
        m.put("reservedAmount", s.reservedAmount().toPlainString());
        m.put("actualAmount", s.actualAmount().toPlainString());
        m.put("differenceAmount", s.differenceAmount().toPlainString());
        m.put("currency", s.currency());
        m.put("status", s.status());
        m.put("settledAt", s.settledAt() == null ? null : s.settledAt().toString());
        return m;
    }

    private static AuthenticatedActor actor() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null
                || !(authentication.getPrincipal() instanceof AuthenticatedActor actor)) {
            throw new PlatformException(ErrorCode.UNAUTHORIZED, 401, "Authentication required.");
        }
        return actor;
    }

    public record CreateBudgetRequest(
            @NotBlank String accountCode,
            @NotBlank String accountName,
            @NotBlank String scopeType,
            Long scopeId,
            @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String currency,
            String periodType,
            @NotNull BigDecimal budgetLimit) {
    }

    public record ReserveRequest(
            @NotNull Long budgetAccountId,
            @NotNull Long runId,
            @NotBlank String reservationKey,
            @NotNull BigDecimal amount,
            Instant expiresAt) {
    }

    public record SettleRequest(@NotNull BigDecimal actualAmount, Long usageLedgerId) {
    }

    public record PageResponse(List<Map<String, Object>> items, long total, int page, int size) {
    }
}