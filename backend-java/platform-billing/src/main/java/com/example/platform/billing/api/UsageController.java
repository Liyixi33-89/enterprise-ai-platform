package com.example.platform.billing.api;

import com.example.platform.billing.application.usage.UsagePricingService;
import com.example.platform.billing.application.usage.UsageQueryService;
import com.example.platform.common.api.ApiResponse;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.common.identity.AuthenticatedActor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Usage 查询 API（CONTRACT-009 §19.1；public-v1.yaml {@code /usage/summary}）。
 *
 * <p>⚠️ 知道 runId 不等于有权读取成本信息：本组端点需 {@code usage:view}（Controller 方法级授权）；
 * 租户上下文取自 JWT 主体，不接收客户端自报（CONTRACT-009 §19.2）。
 */
@RestController
@RequestMapping("/api/v1/usage")
public class UsageController {

    private final UsageQueryService queryService;
    private final UsagePricingService pricingService;

    public UsageController(UsageQueryService queryService, UsagePricingService pricingService) {
        this.queryService = queryService;
        this.pricingService = pricingService;
    }

    /** 用量汇总（唯一账本，按币种分组；金额 Decimal 字符串）。 */
    @GetMapping("/summary")
    @PreAuthorize("hasAuthority('usage:view')")
    public ApiResponse<Map<String, Object>> summary() {
        long tenantId = actor().tenantId();
        UsageQueryService.UsageSummary summary = queryService.summarize(tenantId);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("totalCalls", summary.totalRecords());
        data.put("pricedCalls", summary.pricedRecords());
        data.put("unknownCalls", summary.unknownRecords());
        data.put("costsByCurrency", summary.costsByCurrency().stream().map(c -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("currency", c.currency());
            item.put("finalAmount", c.finalAmount());
            item.put("chargeCount", c.chargeCount());
            return item;
        }).toList());
        return ApiResponse.of(data);
    }

    /** 账本分页查询。 */
    @GetMapping("/records")
    @PreAuthorize("hasAuthority('usage:view')")
    public ApiResponse<PageResponse> records(
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        long tenantId = actor().tenantId();
        List<UsageQueryService.UsageRecordView> items = queryService.records(tenantId, page, size)
                .stream().map(UsageQueryService.UsageRecordView::from).toList();
        return ApiResponse.of(new PageResponse(items, 0, page, size));
    }

    /** 某 Run 的用量明细。 */
    @GetMapping("/runs/{runId}")
    @PreAuthorize("hasAuthority('usage:view')")
    public ApiResponse<List<UsageQueryService.UsageRecordView>> runRecords(
            @PathVariable("runId") String runId) {
        long tenantId = actor().tenantId();
        long parsed = parseId(runId, "runId");
        return ApiResponse.of(queryService.runRecords(tenantId, parsed).stream()
                .map(UsageQueryService.UsageRecordView::from).toList());
    }

    private static long parseId(String raw, String field) {
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException ex) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    field + " must be a decimal string.");
        }
    }

    private static AuthenticatedActor actor() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null
                || !(authentication.getPrincipal() instanceof AuthenticatedActor actor)) {
            throw new PlatformException(ErrorCode.UNAUTHORIZED, 401, "Authentication required.");
        }
        return actor;
    }

    /** 分页容器。 */
    public record PageResponse(List<UsageQueryService.UsageRecordView> items, long total,
                               int page, int size) {
    }
}