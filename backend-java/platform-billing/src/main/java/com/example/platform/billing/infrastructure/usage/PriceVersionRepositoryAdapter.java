package com.example.platform.billing.infrastructure.usage;

import com.example.platform.billing.domain.usage.PriceVersion;
import com.example.platform.billing.domain.usage.PriceVersionRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * PriceVersionRepository 的 MyBatis 实现（Infrastructure 层）。
 */
public class PriceVersionRepositoryAdapter implements PriceVersionRepository {

    private final PriceVersionMapper mapper;

    public PriceVersionRepositoryAdapter(PriceVersionMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public int maxVersion(long tenantId, String priceCode) {
        return mapper.maxVersion(tenantId, priceCode);
    }

    @Override
    public long insert(PriceVersion version) {
        PriceVersionMapper.PriceRow row = toRow(version);
        mapper.insert(row);
        return version.id();
    }

    @Override
    public Optional<PriceVersion> findById(long tenantId, long id) {
        return Optional.ofNullable(mapper.findById(tenantId, id)).map(PriceVersionRepositoryAdapter::toView);
    }

    @Override
    public List<PriceVersion> list(long tenantId, int limit, int offset) {
        return mapper.list(tenantId, limit, offset).stream()
                .map(PriceVersionRepositoryAdapter::toView).toList();
    }

    @Override
    public long count(long tenantId) {
        return mapper.count(tenantId);
    }

    @Override
    public int publish(long tenantId, long id) {
        return mapper.publish(tenantId, id);
    }

    @Override
    public Optional<PriceVersion> findApplicable(long tenantId, long providerId, Long modelId,
                                                 Long modelVersionId, String usageType,
                                                 Instant occurredAt) {
        return Optional.ofNullable(mapper.findApplicable(tenantId, providerId, modelId,
                modelVersionId, usageType, occurredAt)).map(PriceVersionRepositoryAdapter::toView);
    }

    private static PriceVersion toView(PriceVersionMapper.PriceRow r) {
        return new PriceVersion(
                r.getId() == null ? 0L : r.getId(),
                r.getTenantId() == null ? 0L : r.getTenantId(),
                r.getPriceCode(),
                r.getProviderId() == null ? 0L : r.getProviderId(),
                r.getModelId(),
                r.getModelVersionId(),
                r.getUsageType(),
                r.getUnit(),
                r.getCurrency(),
                r.getUnitPrice(),
                r.getPricingMode(),
                r.getVersion() == null ? 0 : r.getVersion(),
                r.getEffectiveAt(),
                r.getExpiredAt(),
                r.getStatus());
    }

    private static PriceVersionMapper.PriceRow toRow(PriceVersion v) {
        PriceVersionMapper.PriceRow r = new PriceVersionMapper.PriceRow();
        r.setId(v.id());
        r.setTenantId(v.tenantId());
        r.setPriceCode(v.priceCode());
        r.setProviderId(v.providerId());
        r.setModelId(v.modelId());
        r.setModelVersionId(v.modelVersionId());
        r.setUsageType(v.usageType());
        r.setUnit(v.unit());
        r.setCurrency(v.currency());
        r.setUnitPrice(v.unitPrice());
        r.setPricingMode(v.pricingMode());
        r.setVersion(v.version());
        r.setEffectiveAt(v.effectiveAt());
        r.setExpiredAt(v.expiredAt());
        r.setStatus(v.status());
        return r;
    }
}