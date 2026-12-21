package com.example.platform.billing.api;

import com.example.platform.billing.application.usage.PriceVersionService;
import com.example.platform.billing.domain.usage.PriceVersion;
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
 * 价格版本管理 API（PRD-16 FR-16-004；DB-008 §13；public-v1.yaml 补登于本实现）。
 *
 * <p>授权：查询 {@code price:view}，创建/发布 {@code price:manage}（CRITICAL）。
 * 价格版本发布后不可原地修改；新价格 = 新版本。
 */
@RestController
@RequestMapping("/api/v1/usage/prices")
public class PriceVersionController {

    private final PriceVersionService service;

    public PriceVersionController(PriceVersionService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('price:view')")
    public ApiResponse<PageResponse> list(
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        long tenantId = actor().tenantId();
        List<Map<String, Object>> items = service.list(tenantId, page, size).stream()
                .map(PriceVersionController::view).toList();
        return ApiResponse.of(new PageResponse(items, service.count(tenantId), page, size));
    }

    @GetMapping("/{priceId}")
    @PreAuthorize("hasAuthority('price:view')")
    public ApiResponse<Map<String, Object>> get(@PathVariable("priceId") long priceId) {
        return ApiResponse.of(view(service.get(actor().tenantId(), priceId)));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('price:manage')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> create(
            @Valid @RequestBody CreatePriceRequest request) {
        PriceVersion created = service.create(actor().tenantId(),
                new PriceVersionService.CreatePriceCommand(
                        request.priceCode(), request.providerId(), request.modelId(),
                        request.modelVersionId(), request.usageType(), request.unit(),
                        request.currency(), request.unitPrice(), request.pricingMode(),
                        request.effectiveAt(), request.expiredAt()));
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(view(created)));
    }

    @PostMapping("/{priceId}/publish")
    @PreAuthorize("hasAuthority('price:manage')")
    public ApiResponse<Map<String, Object>> publish(@PathVariable("priceId") long priceId) {
        return ApiResponse.of(view(service.publish(actor().tenantId(), priceId)));
    }

    private static Map<String, Object> view(PriceVersion p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("priceId", String.valueOf(p.id()));
        m.put("priceCode", p.priceCode());
        m.put("providerId", String.valueOf(p.providerId()));
        m.put("modelId", p.modelId() == null ? null : String.valueOf(p.modelId()));
        m.put("modelVersionId", p.modelVersionId() == null ? null : String.valueOf(p.modelVersionId()));
        m.put("usageType", p.usageType());
        m.put("unit", p.unit());
        m.put("currency", p.currency());
        m.put("unitPrice", p.unitPrice() == null ? null : p.unitPrice().toPlainString());
        m.put("pricingMode", p.pricingMode());
        m.put("version", p.version());
        m.put("effectiveAt", p.effectiveAt() == null ? null : p.effectiveAt().toString());
        m.put("expiredAt", p.expiredAt() == null ? null : p.expiredAt().toString());
        m.put("status", p.status());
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

    /** 创建价格版本请求体。 */
    public record CreatePriceRequest(
            @NotBlank String priceCode,
            @NotNull Long providerId,
            Long modelId,
            Long modelVersionId,
            @NotBlank String usageType,
            @NotBlank String unit,
            @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String currency,
            @NotNull BigDecimal unitPrice,
            @NotBlank String pricingMode,
            @NotNull Instant effectiveAt,
            Instant expiredAt) {
    }

    /** 分页容器。 */
    public record PageResponse(List<Map<String, Object>> items, long total, int page, int size) {
    }
}