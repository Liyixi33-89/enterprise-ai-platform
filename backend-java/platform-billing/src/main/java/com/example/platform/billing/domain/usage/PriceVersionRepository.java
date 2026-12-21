package com.example.platform.billing.domain.usage;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * 价格版本仓储端口（domain 定义；infrastructure 用 MyBatis 实现）。
 *
 * <p>表所有权：billing 模块拥有 ai_price_version（DB-008 §13）。
 */
public interface PriceVersionRepository {

    /** 按 (price_code) 读取最大版本号（新版本 = max + 1）。 */
    int maxVersion(long tenantId, String priceCode);

    /** 插入新版本（DRAFT）。 */
    long insert(PriceVersion version);

    /** 按 id 读取。 */
    Optional<PriceVersion> findById(long tenantId, long id);

    /** 列表（分页）。 */
    List<PriceVersion> list(long tenantId, int limit, int offset);

    /** 列表总数。 */
    long count(long tenantId);

    /** 发布（DRAFT → PUBLISHED 一次性 CAS）。 */
    int publish(long tenantId, long id);

    /**
     * 选择适用价格：按 occurredAt（实际发生时间）选生效版本；同 (provider, modelVersion, usageType) 优先更具体的
     * modelVersionId 匹配，其次 modelId，最后通用（均为空）。
     */
    Optional<PriceVersion> findApplicable(long tenantId, long providerId, Long modelId,
                                        Long modelVersionId, String usageType, Instant occurredAt);
}