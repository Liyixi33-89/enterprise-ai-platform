package com.example.platform.billing.application.bill;

import com.example.platform.billing.domain.bill.BillImport;
import com.example.platform.billing.domain.bill.BillMatcher;
import com.example.platform.billing.domain.bill.BillMatcher.MatchOutcome;
import com.example.platform.billing.domain.bill.BillReconciliation;
import com.example.platform.billing.domain.bill.BillRecord;
import com.example.platform.billing.domain.bill.BillRepository;
import com.example.platform.billing.domain.bill.BillRepository.DuplicateBillImportException;
import com.example.platform.billing.domain.bill.BillRepository.DuplicateBillRecordException;
import com.example.platform.billing.domain.bill.BillRepository.PlatformCharge;
import com.example.platform.common.IdGenerator;
import com.example.platform.common.audit.AuditEvent;
import com.example.platform.common.audit.AuditSink;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 供应商账单导入与核对用例（PRD-16 FR-16-012）。
 *
 * <p>规则落地：
 * <ul>
 *   <li>导入保留原始引用（sourceRef）与摘要（sourceHash）；同 sourceHash 重复导入幂等返回既有批次；</li>
 *   <li>同一供应商账单记录（providerId + providerRecordId）不重复入库，不形成重复差异；</li>
 *   <li>核对只在同 provider + 同币种 + 同账单周期内比较；</li>
 *   <li>差异处理只更新核对记录状态（OPEN → RESOLVED/IGNORED/ESCALATED），
 *       <b>不覆盖正式 Usage Ledger</b>（修正走 UsageCorrectionService）；</li>
 *   <li>核对结果明细与导入批次计数同事务提交。</li>
 * </ul>
 */
public class BillReconciliationService {

    private static final Set<String> RESOLUTIONS = Set.of("RESOLVED", "IGNORED", "ESCALATED");

    private final BillRepository repository;
    private final AuditSink auditSink;
    private final IdGenerator idGenerator;
    private final Clock clock;

    public BillReconciliationService(BillRepository repository, AuditSink auditSink,
                                     IdGenerator idGenerator, Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.auditSink = Objects.requireNonNull(auditSink, "auditSink");
        this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * 导入供应商账单并立即核对（幂等）。
     */
    @Transactional
    public ImportResult importAndReconcile(long tenantId, long actorUserId, ImportCommand c) {
        validateImport(c);
        // 1) 同 sourceHash 幂等：不重复导入、不重复形成差异
        var existing = repository.findImportBySourceHash(tenantId, c.sourceHash());
        if (existing.isPresent()) {
            BillImport imp = existing.get();
            return new ImportResult(imp, repository.listReconciliations(tenantId, imp.id()), false);
        }
        Instant now = clock.instant();
        long importId = idGenerator.nextId();
        BillImport billImport = new BillImport(
                importId, tenantId, c.importCode().trim(), c.providerId(),
                c.billPeriodStart(), c.billPeriodEnd(), c.sourceRef().trim(),
                c.sourceHash(), c.currency(), 0, 0, 0, "IMPORTED", actorUserId, now);
        try {
            repository.insertImport(billImport);
        } catch (DuplicateBillImportException ex) {
            // importCode 冲突：按 sourceHash 幂等语义返回既有或 409
            BillImport dup = repository.findImportBySourceHash(tenantId, c.sourceHash())
                    .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                            "Bill import code already exists."));
            return new ImportResult(dup, repository.listReconciliations(tenantId, dup.id()), false);
        }

        // 2) 原始记录入库（同供应商记录不重复入库）
        List<BillRecord> newRecords = new ArrayList<>();
        for (BillRecordInput input : c.records()) {
            if (input.providerRecordId() == null || input.providerRecordId().isBlank()
                    || input.providerRecordId().length() > 128) {
                throw invalid("providerRecordId is required and <= 128 chars.");
            }
            if (input.amount() == null || input.amount().signum() < 0) {
                throw invalid("record amount must be >= 0.");
            }
            if (input.occurredAt() == null) {
                throw invalid("record occurredAt is required.");
            }
            if (repository.findRecordByProviderRecord(tenantId, c.providerId(),
                    input.providerRecordId().trim()).isPresent()) {
                continue; // 重复的供应商记录：跳过，不形成重复差异
            }
            BillRecord record = new BillRecord(
                    idGenerator.nextId(), tenantId, importId, c.providerId(), input.modelId(),
                    input.providerRecordId().trim(), input.usageQuantity(), input.amount(),
                    c.currency(), input.occurredAt(),
                    input.rawJson() == null || input.rawJson().isBlank() ? "{}" : input.rawJson());
            try {
                repository.insertRecord(record);
                newRecords.add(record);
            } catch (DuplicateBillRecordException ex) {
                // 并发重复：跳过
            }
        }

        // 3) 平台侧候选（同 provider + 同币种 + 同周期）
        List<PlatformCharge> platformCharges = repository.listPlatformCharges(
                tenantId, c.providerId(), c.currency(), c.billPeriodStart(), c.billPeriodEnd());
        List<MatchOutcome> outcomes = BillMatcher.match(newRecords, platformCharges);

        // 4) 落核对结果（按 import 幂等：同 import+record+usage 不重复）
        int matched = 0;
        int diff = 0;
        List<BillReconciliation> saved = new ArrayList<>();
        for (MatchOutcome outcome : outcomes) {
            Long billRecordId = outcome.providerRecord() == null ? null : outcome.providerRecord().id();
            Long usageLedgerId = outcome.platformCharge() == null
                    ? null : outcome.platformCharge().usageLedgerId();
            if (repository.existsReconciliation(tenantId, importId, billRecordId, usageLedgerId)) {
                continue;
            }
            if (BillMatcher.MATCHED.equals(outcome.resultCode())) {
                matched++;
            } else {
                diff++;
            }
            BillReconciliation result = buildResult(tenantId, importId, c.providerId(),
                    outcome, c.currency(), now);
            repository.insertReconciliation(result);
            saved.add(result);
        }
        String status = "COMPLETED";
        repository.updateImportCounts(tenantId, importId, newRecords.size(), matched, diff, status);
        BillImport updated = repository.findImport(tenantId, importId).orElse(billImport);

        auditSink.record(new AuditEvent(
                tenantId, "BILL_IMPORTED", "USER", actorUserId, "platform-java",
                "PROVIDER_BILL", String.valueOf(importId), "bill:import", "SUCCESS",
                null, com.example.platform.common.TraceContext.current(),
                Map.of("providerId", String.valueOf(c.providerId()), "currency", c.currency(),
                        "recordCount", newRecords.size(), "matchedCount", matched,
                        "diffCount", diff, "sourceHash", c.sourceHash()),
                now));
        return new ImportResult(updated, saved, true);
    }

    private BillReconciliation buildResult(long tenantId, long importId, long providerId,
                                           MatchOutcome outcome, String currency, Instant now) {
        BillRecord provider = outcome.providerRecord();
        PlatformCharge platform = outcome.platformCharge();
        BigDecimal platformAmount = platform == null ? null : platform.finalAmount();
        BigDecimal providerAmount = provider == null ? null : provider.amount();
        BigDecimal amountDiff = null;
        if (platformAmount != null && providerAmount != null) {
            amountDiff = platformAmount.subtract(providerAmount).abs();
        }
        return new BillReconciliation(
                idGenerator.nextId(), tenantId, importId,
                provider == null ? null : provider.id(),
                platform == null ? null : platform.usageLedgerId(),
                platform == null ? null : platform.usageChargeId(),
                providerId,
                provider != null && provider.modelId() != null
                        ? provider.modelId() : (platform == null ? null : platform.modelId()),
                outcome.resultCode(),
                platformAmount, providerAmount, amountDiff,
                platform == null ? null : platform.quantity(),
                provider == null ? null : provider.usageQuantity(),
                currency,
                BillMatcher.MATCHED.equals(outcome.resultCode()) ? "IGNORED" : "OPEN",
                null,
                BillMatcher.MATCHED.equals(outcome.resultCode()) ? now : null,
                0L);
    }

    /** 处理差异（OPEN → RESOLVED/IGNORED/ESCALATED）；不修改账本。 */
    @Transactional
    public BillReconciliation resolve(long tenantId, long actorUserId, long reconciliationId,
                                      String resolutionStatus, String note) {
        if (resolutionStatus == null || !RESOLUTIONS.contains(resolutionStatus)) {
            throw invalid("resolutionStatus must be RESOLVED/IGNORED/ESCALATED.");
        }
        if (note == null || note.isBlank() || note.length() > 1000) {
            throw invalid("note is required and <= 1000 chars.");
        }
        BillReconciliation current = repository.findReconciliation(tenantId, reconciliationId)
                .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "Bill reconciliation not found."));
        if (!"OPEN".equals(current.resolutionStatus())) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Bill reconciliation is not open.");
        }
        Instant now = clock.instant();
        if (repository.resolveReconciliation(tenantId, reconciliationId, resolutionStatus, note, now) != 1) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Bill reconciliation is not open.");
        }
        auditSink.record(new AuditEvent(
                tenantId, "BILL_RECONCILIATION_RESOLVED", "USER", actorUserId, "platform-java",
                "BILL_RECONCILIATION", String.valueOf(reconciliationId), "bill:reconcile", "SUCCESS",
                null, com.example.platform.common.TraceContext.current(),
                Map.of("resolutionStatus", resolutionStatus, "resultCode", current.resultCode()),
                now));
        return repository.findReconciliation(tenantId, reconciliationId).orElse(current);
    }

    public BillImport getImport(long tenantId, long importId) {
        return repository.findImport(tenantId, importId)
                .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "Bill import not found."));
    }

    public List<BillImport> listImports(long tenantId, int page, int size) {
        if (page < 1 || size < 1 || size > 100) {
            throw invalid("page must be >= 1 and size in [1,100].");
        }
        return repository.listImports(tenantId, size, (page - 1) * size);
    }

    public long countImports(long tenantId) {
        return repository.countImports(tenantId);
    }

    public List<BillReconciliation> listReconciliations(long tenantId, long importId) {
        getImport(tenantId, importId);
        return repository.listReconciliations(tenantId, importId);
    }

    private static void validateImport(ImportCommand c) {
        if (c.importCode() == null || c.importCode().isBlank() || c.importCode().length() > 100) {
            throw invalid("importCode is required and <= 100 chars.");
        }
        if (c.providerId() == null || c.providerId() <= 0) {
            throw invalid("providerId is required.");
        }
        if (c.billPeriodStart() == null || c.billPeriodEnd() == null
                || !c.billPeriodEnd().isAfter(c.billPeriodStart())) {
            throw invalid("billPeriodEnd must be after billPeriodStart.");
        }
        if (c.sourceRef() == null || c.sourceRef().isBlank() || c.sourceRef().length() > 500) {
            throw invalid("sourceRef is required and <= 500 chars.");
        }
        if (c.currency() == null || !c.currency().matches("^[A-Z]{3}$")) {
            throw invalid("currency must be 3 uppercase letters.");
        }
        if (c.records() == null) {
            throw invalid("records is required.");
        }
        if (c.sourceHash() == null || !c.sourceHash().matches("^[0-9a-f]{64}$")) {
            throw invalid("sourceHash must be a 64-char lowercase hex digest.");
        }
    }

    private static PlatformException invalid(String message) {
        return new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400, message);
    }

    /** 导入结果。 */
    public record ImportResult(BillImport billImport, List<BillReconciliation> reconciliations,
                               boolean created) {
    }

    /** 导入命令。 */
    public record ImportCommand(String importCode, Long providerId, Instant billPeriodStart,
                                Instant billPeriodEnd, String sourceRef, String sourceHash,
                                String currency, List<BillRecordInput> records) {
    }

    /** 供应商账单记录输入。 */
    public record BillRecordInput(String providerRecordId, Long modelId, BigDecimal usageQuantity,
                                  BigDecimal amount, Instant occurredAt, String rawJson) {
    }
}