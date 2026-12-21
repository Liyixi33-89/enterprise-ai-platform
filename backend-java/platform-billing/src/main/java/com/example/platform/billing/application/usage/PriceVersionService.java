package com.example.platform.billing.application.usage;

import com.example.platform.billing.domain.usage.PriceVersion;
import com.example.platform.billing.domain.usage.PriceVersionRepository;
import com.example.platform.common.IdGenerator;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 价格版本管理用例（PRD-16 FR-16-004；DB-008 §13；CONTRACT-009 §14）。
 *
 * <p>规则：
 * <ul>
 *   <li>新价格 = 同 price_code 的 maxVersion + 1（DRAFT），不得原地修改已发布版本；</li>
 *   <li>发布：DRAFT → PUBLISHED（CAS）；已发布版本只能通过新建版本变更；</li>
 *   <li>价格缺失不自动套用其他模型价格；历史账本已绑定价格快照，不受后续价格变更影响。</li>
 * </ul>
 */
public class PriceVersionService {

    private static final Set<String> PRICING_MODES = Set.of("PER_UNIT", "TIERED", "FIXED_REQUEST");
    private static final Set<String> USAGE_TYPES = Set.of(
            "CHAT_COMPLETION", "EMBEDDING", "RERANK", "EVALUATION", "IMAGE", "OTHER");

    private final PriceVersionRepository repository;
    private final IdGenerator idGenerator;
    private final Clock clock;

    public PriceVersionService(PriceVersionRepository repository, IdGenerator idGenerator,
                               Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Transactional
    public PriceVersion create(long tenantId, CreatePriceCommand command) {
        validate(command);
        int nextVersion = repository.maxVersion(tenantId, command.priceCode()) + 1;
        long id = idGenerator.nextId();
        PriceVersion version = new PriceVersion(
                id, tenantId, command.priceCode(), command.providerId(), command.modelId(),
                command.modelVersionId(), command.usageType(), command.unit(), command.currency(),
                command.unitPrice(), command.pricingMode(), nextVersion, command.effectiveAt(),
                command.expiredAt(), "DRAFT");
        repository.insert(version);
        return repository.findById(tenantId, id)
                .orElseThrow(() -> new IllegalStateException("inserted price not found: " + id));
    }

    @Transactional
    public PriceVersion publish(long tenantId, long priceId) {
        PriceVersion price = repository.findById(tenantId, priceId)
                .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "Price version not found."));
        if (!"DRAFT".equals(price.status())) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Price version state does not allow publish.");
        }
        if (repository.publish(tenantId, priceId) != 1) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Price version state does not allow publish.");
        }
        return repository.findById(tenantId, priceId).orElseThrow();
    }

    public List<PriceVersion> list(long tenantId, int page, int size) {
        if (page < 1 || size < 1 || size > 100) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "page must be >= 1 and size in [1,100].");
        }
        return repository.list(tenantId, size, (page - 1) * size);
    }

    public long count(long tenantId) {
        return repository.count(tenantId);
    }

    public PriceVersion get(long tenantId, long priceId) {
        return repository.findById(tenantId, priceId)
                .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "Price version not found."));
    }

    private static void validate(CreatePriceCommand c) {
        if (c.priceCode() == null || c.priceCode().isBlank() || c.priceCode().length() > 100) {
            throw invalid("priceCode must be non-blank and <= 100 chars.");
        }
        if (c.providerId() == null || c.providerId() <= 0) {
            throw invalid("providerId is required.");
        }
        if (c.usageType() == null || !USAGE_TYPES.contains(c.usageType())) {
            throw invalid("usageType must be a registered metric type.");
        }
        if (c.unit() == null || c.unit().isBlank() || c.unit().length() > 32) {
            throw invalid("unit is required and <= 32 chars.");
        }
        if (c.currency() == null || !c.currency().matches("^[A-Z]{3}$")) {
            throw invalid("currency must be 3 uppercase letters.");
        }
        if (c.unitPrice() == null || c.unitPrice().signum() < 0) {
            throw invalid("unitPrice must be >= 0.");
        }
        if (c.pricingMode() == null || !PRICING_MODES.contains(c.pricingMode())) {
            throw invalid("pricingMode must be PER_UNIT/TIERED/FIXED_REQUEST.");
        }
        if (c.effectiveAt() == null) {
            throw invalid("effectiveAt is required.");
        }
        if (c.expiredAt() != null && !c.expiredAt().isAfter(c.effectiveAt())) {
            throw invalid("expiredAt must be after effectiveAt.");
        }
    }

    private static PlatformException invalid(String message) {
        return new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400, message);
    }

    /** 创建价格版本命令。 */
    public record CreatePriceCommand(
            String priceCode,
            Long providerId,
            Long modelId,
            Long modelVersionId,
            String usageType,
            String unit,
            String currency,
            BigDecimal unitPrice,
            String pricingMode,
            Instant effectiveAt,
            Instant expiredAt) {
    }
}