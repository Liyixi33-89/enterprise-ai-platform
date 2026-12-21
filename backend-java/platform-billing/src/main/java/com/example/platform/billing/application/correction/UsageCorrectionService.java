package com.example.platform.billing.application.correction;

import com.example.platform.billing.domain.correction.UsageCorrection;
import com.example.platform.billing.domain.correction.UsageCorrectionRepository;
import com.example.platform.billing.domain.correction.UsageCorrectionRepository.DuplicateCorrectionCodeException;
import com.example.platform.billing.domain.usage.UsageLedgerEntry;
import com.example.platform.billing.domain.usage.UsageLedgerRepository;
import com.example.platform.common.IdGenerator;
import com.example.platform.common.audit.AuditEvent;
import com.example.platform.common.audit.AuditSink;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 账本更正用例（PRD-16 FR-16-013；CONTRACT-009 §11.5）。
 *
 * <p>约束落地：
 * <ul>
 *   <li>修正必须经过权限检查（Controller {@code usage:correct}，CRITICAL）；</li>
 *   <li>记录操作人、时间、原因、依据（reasonCode 必填，reasonDescription 可选）；</li>
 *   <li>不允许无审计地删除/覆盖已入账记录：本服务只 INSERT 更正记录，
 *       不改写 ai_usage_record 原行；</li>
 *   <li>修正记录显式关联原账本（usageLedgerId），可关联更正后账本行（correctedUsageLedgerId）；</li>
 *   <li>人工调整不能伪装成供应商原始 Usage：source 固定为 MANUAL_CORRECTION（审计记录）。</li>
 * </ul>
 */
public class UsageCorrectionService {

    private static final Set<String> CORRECTION_TYPES =
            Set.of("QUANTITY", "AMOUNT", "REFUND", "DUPLICATE", "LATE_USAGE", "PRICE_FIX");

    private final UsageCorrectionRepository correctionRepository;
    private final UsageLedgerRepository ledgerRepository;
    private final AuditSink auditSink;
    private final IdGenerator idGenerator;
    private final Clock clock;

    public UsageCorrectionService(UsageCorrectionRepository correctionRepository,
                                  UsageLedgerRepository ledgerRepository,
                                  AuditSink auditSink,
                                  IdGenerator idGenerator,
                                  Clock clock) {
        this.correctionRepository = Objects.requireNonNull(correctionRepository, "correctionRepository");
        this.ledgerRepository = Objects.requireNonNull(ledgerRepository, "ledgerRepository");
        this.auditSink = Objects.requireNonNull(auditSink, "auditSink");
        this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Transactional
    public UsageCorrection correct(long tenantId, long actorUserId, CorrectCommand c) {
        if (c.correctionCode() == null || c.correctionCode().isBlank()
                || c.correctionCode().length() > 100) {
            throw invalid("correctionCode is required and <= 100 chars.");
        }
        if (c.usageLedgerId() == null || c.usageLedgerId() <= 0) {
            throw invalid("usageLedgerId is required.");
        }
        if (c.correctionType() == null || !CORRECTION_TYPES.contains(c.correctionType())) {
            throw invalid("correctionType must be QUANTITY/AMOUNT/REFUND/DUPLICATE/LATE_USAGE/PRICE_FIX.");
        }
        if (c.reasonCode() == null || c.reasonCode().isBlank() || c.reasonCode().length() > 100) {
            throw invalid("reasonCode is required and <= 100 chars.");
        }
        if (c.currency() == null || !c.currency().matches("^[A-Z]{3}$")) {
            throw invalid("currency must be 3 uppercase letters.");
        }
        // 幂等：同 correctionCode 返回既有记录
        var existing = correctionRepository.findByCode(tenantId, c.correctionCode());
        if (existing.isPresent()) {
            return existing.get();
        }
        UsageLedgerEntry ledger = ledgerRepository.findById(tenantId, c.usageLedgerId())
                .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "Usage ledger record not found."));
        if (c.correctedUsageLedgerId() != null) {
            ledgerRepository.findById(tenantId, c.correctedUsageLedgerId())
                    .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                            "Corrected usage ledger record not found."));
        }
        Instant now = clock.instant();
        UsageCorrection correction = new UsageCorrection(
                idGenerator.nextId(), tenantId, c.correctionCode().trim(), ledger.id(),
                c.correctedUsageLedgerId(), c.correctionType(), c.reasonCode().trim(),
                c.reasonDescription(), c.quantityDelta(), c.amountDelta(), c.currency(),
                ledger.usageStatus(), c.afterStatus(), actorUserId, now);
        try {
            correctionRepository.insert(correction);
        } catch (DuplicateCorrectionCodeException ex) {
            return correctionRepository.findByCode(tenantId, c.correctionCode())
                    .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_IDEMPOTENCY_CONFLICT,
                            409, "Correction code conflict."));
        }
        // 审计（无审计的人工调整被禁止；metadata 只放低敏标识，不含原始正文）
        auditSink.record(new AuditEvent(
                tenantId,
                "USAGE_CORRECTION",
                "USER",
                actorUserId,
                "platform-java",
                "USAGE_LEDGER",
                String.valueOf(ledger.id()),
                "usage:correct",
                "SUCCESS",
                null,
                com.example.platform.common.TraceContext.current(),
                Map.of(
                        "correctionCode", correction.correctionCode(),
                        "correctionType", correction.correctionType(),
                        "reasonCode", correction.reasonCode(),
                        "currency", correction.currency(),
                        "source", "MANUAL_CORRECTION"),
                now));
        return correction;
    }

    public List<UsageCorrection> listByUsage(long tenantId, long usageLedgerId) {
        if (usageLedgerId <= 0) {
            throw invalid("usageLedgerId is required.");
        }
        return correctionRepository.listByUsage(tenantId, usageLedgerId);
    }

    private static PlatformException invalid(String message) {
        return new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400, message);
    }

    public record CorrectCommand(
            String correctionCode,
            Long usageLedgerId,
            Long correctedUsageLedgerId,
            String correctionType,
            String reasonCode,
            String reasonDescription,
            BigDecimal quantityDelta,
            BigDecimal amountDelta,
            String currency,
            String afterStatus) {
    }
}