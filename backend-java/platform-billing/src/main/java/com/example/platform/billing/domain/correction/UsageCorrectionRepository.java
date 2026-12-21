package com.example.platform.billing.domain.correction;

import java.util.List;
import java.util.Optional;

/**
 * 账本更正仓储端口（domain 定义，infrastructure 用 MyBatis 实现）。
 *
 * <p>表所有权：billing（ai_usage_correction，V019）。
 * 仅追加：接口不提供 update / delete，从端口层禁止改写历史更正记录。
 */
public interface UsageCorrectionRepository {

    /** 插入更正记录（append-only）；返回 id。 */
    long insert(UsageCorrection correction);

    Optional<UsageCorrection> findByCode(long tenantId, String correctionCode);

    List<UsageCorrection> listByUsage(long tenantId, long usageLedgerId);

    /** 编码重复（唯一约束转换）。 */
    final class DuplicateCorrectionCodeException extends RuntimeException {
        public DuplicateCorrectionCodeException(String message) {
            super(message);
        }
    }
}