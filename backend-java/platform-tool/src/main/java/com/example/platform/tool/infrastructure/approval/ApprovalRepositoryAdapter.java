package com.example.platform.tool.infrastructure.approval;

import com.example.platform.tool.domain.approval.ApprovalConsumption;
import com.example.platform.tool.domain.approval.ApprovalRecord;
import com.example.platform.tool.domain.approval.ApprovalRepository;
import com.example.platform.tool.domain.approval.ApprovalRequestRecord;
import com.example.platform.tool.domain.approval.ApprovalStatus;

import java.sql.SQLException;
import java.util.Optional;

/**
 * ApprovalRepository 的 MyBatis 实现（Infrastructure 层）。
 */
public class ApprovalRepositoryAdapter implements ApprovalRepository {

    private final ApprovalMapper mapper;

    public ApprovalRepositoryAdapter(ApprovalMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<ApprovalRecord> lockById(long tenantId, long approvalId) {
        ApprovalMapper.ApprovalRow row = mapper.lockById(tenantId, approvalId);
        return Optional.ofNullable(row).map(ApprovalRepositoryAdapter::toRecord);
    }

    private static ApprovalRecord toRecord(ApprovalMapper.ApprovalRow row) {
        return new ApprovalRecord(
                row.getId() == null ? 0L : row.getId(),
                row.getTenantId() == null ? 0L : row.getTenantId(),
                row.getApprovalCode(),
                row.getRunId() == null ? 0L : row.getRunId(),
                row.getTaskId(),
                row.getRequesterUserId() == null ? 0L : row.getRequesterUserId(),
                row.getToolId() == null ? 0L : row.getToolId(),
                row.getToolVersionId() == null ? 0L : row.getToolVersionId(),
                row.getPolicyId() == null ? 0L : row.getPolicyId(),
                row.getPolicyVersion() == null ? 0 : row.getPolicyVersion(),
                row.getActionCode(),
                row.getInputHash(),
                ApprovalStatus.valueOf(row.getStatus()),
                row.getExpiresAt(),
                row.getRowVersion() == null ? 0L : row.getRowVersion());
    }

    @Override
    public Optional<ApprovalConsumption> findConsumptionByApproval(long tenantId, long approvalId) {
        ApprovalMapper.ConsumptionRow row = mapper.findConsumptionByApproval(tenantId, approvalId);
        if (row == null) {
            return Optional.empty();
        }
        return Optional.of(new ApprovalConsumption(
                row.getId() == null ? 0L : row.getId(),
                row.getTenantId() == null ? 0L : row.getTenantId(),
                row.getApprovalRequestId() == null ? 0L : row.getApprovalRequestId(),
                row.getRunId() == null ? 0L : row.getRunId(),
                row.getToolVersionId() == null ? 0L : row.getToolVersionId(),
                row.getInputHash(),
                row.getConsumptionId(),
                row.getConsumedAt()));
    }

    @Override
    public int casConsume(long tenantId, long approvalId) {
        return mapper.casConsume(tenantId, approvalId);
    }

    @Override
    public void insertConsumption(ApprovalConsumptionInsert insertion) {
        ApprovalMapper.ConsumptionInsertRow row = new ApprovalMapper.ConsumptionInsertRow();
        row.setId(insertion.id());
        row.setTenantId(insertion.tenantId());
        row.setApprovalRequestId(insertion.approvalRequestId());
        row.setRunId(insertion.runId());
        row.setToolVersionId(insertion.toolVersionId());
        row.setInputHash(insertion.inputHash());
        row.setConsumptionId(insertion.consumptionId());
        try {
            mapper.insertConsumption(row);
        } catch (RuntimeException ex) {
            if (isUniqueViolation(ex)) {
                throw new ConsumptionConflictException("approval consumption conflict");
            }
            throw ex;
        }
    }

    @Override
    public int markExpired(long tenantId, long approvalId) {
        return mapper.markExpired(tenantId, approvalId);
    }

    @Override
    public int casDecide(long tenantId, long approvalId, String targetStatus) {
        return mapper.casDecide(tenantId, approvalId, targetStatus);
    }

    @Override
    public boolean hasDecision(long tenantId, long approvalId, long approverUserId) {
        return mapper.countDecisionByApprover(tenantId, approvalId, approverUserId) > 0;
    }

    @Override
    public void insertApproval(ApprovalRequestRecord record) {
        ApprovalMapper.ApprovalInsertRow row = new ApprovalMapper.ApprovalInsertRow();
        row.setId(record.id());
        row.setTenantId(record.tenantId());
        row.setApprovalCode(record.approvalCode());
        row.setRunId(record.runId());
        row.setTaskId(record.taskId());
        row.setRequesterUserId(record.requesterUserId());
        row.setToolId(record.toolId());
        row.setToolVersionId(record.toolVersionId());
        row.setPolicyId(record.policyId());
        row.setPolicyVersion(record.policyVersion());
        row.setResourceScope(record.resourceScopeJson());
        row.setActionCode(record.actionCode());
        row.setInputHash(record.inputHash());
        row.setRequestSummary(record.requestSummaryJson());
        row.setExpiresAt(record.expiresAt());
        mapper.insertApproval(row);
    }

    @Override
    public Optional<ApprovalRecord> findById(long tenantId, long approvalId) {
        ApprovalMapper.ApprovalRow row = mapper.findById(tenantId, approvalId);
        if (row == null) {
            return Optional.empty();
        }
        return Optional.of(toRecord(row));
    }

    @Override
    public java.util.List<ApprovalRecord> listByRun(long tenantId, long runId) {
        return mapper.listByRun(tenantId, runId).stream().map(row -> toRecord(row)).toList();
    }

    @Override
    public void insertDecision(ApprovalDecisionInsert insertion) {
        ApprovalMapper.DecisionInsertRow row = new ApprovalMapper.DecisionInsertRow();
        row.setId(insertion.id());
        row.setTenantId(insertion.tenantId());
        row.setApprovalRequestId(insertion.approvalRequestId());
        row.setApproverUserId(insertion.approverUserId());
        row.setDecision(insertion.decision());
        row.setComment(insertion.comment());
        try {
            mapper.insertDecision(row);
        } catch (RuntimeException ex) {
            if (isUniqueViolation(ex)) {
                throw new DecisionDuplicateException("approval decision already submitted");
            }
            throw ex;
        }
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