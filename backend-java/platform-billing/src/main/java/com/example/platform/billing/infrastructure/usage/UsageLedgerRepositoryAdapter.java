package com.example.platform.billing.infrastructure.usage;

import com.example.platform.billing.domain.usage.UsageLedgerEntry;
import com.example.platform.billing.domain.usage.UsageLedgerRepository;

import java.sql.SQLException;
import java.util.Optional;

/**
 * UsageLedgerRepository 的 MyBatis 实现（Infrastructure 层）。
 */
public class UsageLedgerRepositoryAdapter implements UsageLedgerRepository {

    private final UsageLedgerMapper mapper;

    public UsageLedgerRepositoryAdapter(UsageLedgerMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<UsageLedgerEntry> findByCallAttempt(long tenantId, String callId, int attemptNo) {
        return Optional.ofNullable(mapper.findByCallAttempt(tenantId, callId, attemptNo))
                .map(UsageLedgerRepositoryAdapter::toView);
    }

    @Override
    public Optional<UsageLedgerEntry> findBySourceUsage(long tenantId, String sourceSystem,
                                                        String sourceUsageId) {
        return Optional.ofNullable(mapper.findBySourceUsage(tenantId, sourceSystem, sourceUsageId))
                .map(UsageLedgerRepositoryAdapter::toView);
    }

    @Override
    public boolean insertOnce(UsageLedgerEntry entry) {
        UsageLedgerMapper.UsageRow row = new UsageLedgerMapper.UsageRow();
        row.setId(entry.id());
        row.setTenantId(entry.tenantId());
        row.setUsageCode(entry.usageCode());
        row.setSourceSystem(entry.sourceSystem());
        row.setSourceEventId(entry.sourceEventId());
        row.setSourceUsageId(entry.sourceUsageId());
        row.setRunId(entry.runId());
        row.setTaskId(entry.taskId());
        row.setCallId(entry.callId());
        row.setAttemptNo(entry.attemptNo());
        row.setUsageType(entry.usageType());
        row.setQuantity(entry.quantity());
        row.setUnit(entry.unit());
        row.setUsageStatus(entry.usageStatus());
        row.setOccurredAt(entry.occurredAt());
        row.setRawUsageHash(entry.rawUsageHash());
        row.setMetadataJson(entry.metadataJson());
        try {
            mapper.insert(row);
            return true;
        } catch (RuntimeException ex) {
            if (isUniqueViolation(ex)) {
                // 并发重复入账（业务键或来源键冲突）→ 幂等
                return false;
            }
            throw ex;
        }
    }

    @Override
    public Optional<UsageLedgerEntry> findById(long tenantId, long id) {
        return Optional.ofNullable(mapper.findById(tenantId, id))
                .map(UsageLedgerRepositoryAdapter::toView);
    }

    @Override
    public java.util.List<UsageLedgerEntry> listUnpriced(long tenantId, int limit) {
        return mapper.listUnpriced(tenantId, limit).stream()
                .map(UsageLedgerRepositoryAdapter::toView).toList();
    }

    @Override
    public java.util.List<UsageLedgerEntry> list(long tenantId, int limit, int offset) {
        return mapper.list(tenantId, limit, offset).stream()
                .map(UsageLedgerRepositoryAdapter::toView).toList();
    }

    @Override
    public long count(long tenantId) {
        return mapper.count(tenantId);
    }

    @Override
    public long countByStatus(long tenantId, String usageStatus) {
        return mapper.countByStatus(tenantId, usageStatus);
    }

    @Override
    public java.util.List<UsageLedgerEntry> listByRun(long tenantId, long runId) {
        return mapper.listByRun(tenantId, runId).stream()
                .map(UsageLedgerRepositoryAdapter::toView).toList();
    }

    private static UsageLedgerEntry toView(UsageLedgerMapper.UsageRow r) {
        return new UsageLedgerEntry(
                r.getId() == null ? 0L : r.getId(),
                r.getTenantId() == null ? 0L : r.getTenantId(),
                r.getUsageCode(), r.getSourceSystem(), r.getSourceEventId(), r.getSourceUsageId(),
                r.getRunId(), r.getTaskId(), r.getCallId(), r.getAttemptNo(), r.getUsageType(),
                r.getQuantity(), r.getUnit(), r.getUsageStatus(), r.getOccurredAt(),
                r.getRawUsageHash(), r.getMetadataJson());
    }

    private static boolean isUniqueViolation(Throwable ex) {
        Throwable cur = ex;
        while (cur != null) {
            if (cur instanceof SQLException sql && "23505".equals(sql.getSQLState())) {
                return true;
            }
            cur = cur.getCause();
        }
        return false;
    }
}