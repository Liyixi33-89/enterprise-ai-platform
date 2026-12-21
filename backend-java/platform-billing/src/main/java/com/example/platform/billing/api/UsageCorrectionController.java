package com.example.platform.billing.api;

import com.example.platform.billing.application.correction.UsageCorrectionService;
import com.example.platform.billing.domain.correction.UsageCorrection;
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
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 账本更正 API（PRD-16 FR-16-013；CONTRACT-009 §11.5）。
 *
 * <p>授权：更正 {@code usage:correct}（CRITICAL）；查询 {@code usage:view}。
 * <p>⚠️ 更正为 append-only：不改写历史账本行；必须记录操作人/时间/原因；全部写审计。
 */
@RestController
@RequestMapping("/api/v1/usage")
public class UsageCorrectionController {

    private final UsageCorrectionService service;

    public UsageCorrectionController(UsageCorrectionService service) {
        this.service = service;
    }

    @PostMapping("/corrections")
    @PreAuthorize("hasAuthority('usage:correct')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> correct(
            @Valid @RequestBody CorrectRequest request) {
        AuthenticatedActor actor = actor();
        UsageCorrection c = service.correct(actor.tenantId(), actor.userId(),
                new UsageCorrectionService.CorrectCommand(
                        request.correctionCode(), request.usageLedgerId(),
                        request.correctedUsageLedgerId(), request.correctionType(),
                        request.reasonCode(), request.reasonDescription(),
                        request.quantityDelta(), request.amountDelta(), request.currency(),
                        request.afterStatus()));
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(view(c)));
    }

    @GetMapping("/records/{usageId}/corrections")
    @PreAuthorize("hasAuthority('usage:view')")
    public ApiResponse<List<Map<String, Object>>> list(@PathVariable("usageId") long usageId) {
        return ApiResponse.of(service.listByUsage(actor().tenantId(), usageId).stream()
                .map(UsageCorrectionController::view).toList());
    }

    private static Map<String, Object> view(UsageCorrection c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("correctionId", String.valueOf(c.id()));
        m.put("correctionCode", c.correctionCode());
        m.put("usageLedgerId", String.valueOf(c.usageLedgerId()));
        m.put("correctedUsageLedgerId",
                c.correctedUsageLedgerId() == null ? null : String.valueOf(c.correctedUsageLedgerId()));
        m.put("correctionType", c.correctionType());
        m.put("reasonCode", c.reasonCode());
        m.put("reasonDescription", c.reasonDescription());
        m.put("quantityDelta", c.quantityDelta() == null ? null : c.quantityDelta().toPlainString());
        m.put("amountDelta", c.amountDelta() == null ? null : c.amountDelta().toPlainString());
        m.put("currency", c.currency());
        m.put("beforeStatus", c.beforeStatus());
        m.put("afterStatus", c.afterStatus());
        m.put("correctedBy", c.correctedBy() == null ? null : String.valueOf(c.correctedBy()));
        m.put("correctedAt", c.correctedAt() == null ? null : c.correctedAt().toString());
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

    public record CorrectRequest(
            @NotBlank String correctionCode,
            @NotNull Long usageLedgerId,
            Long correctedUsageLedgerId,
            @NotBlank String correctionType,
            @NotBlank String reasonCode,
            String reasonDescription,
            BigDecimal quantityDelta,
            BigDecimal amountDelta,
            @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String currency,
            String afterStatus) {
    }
}