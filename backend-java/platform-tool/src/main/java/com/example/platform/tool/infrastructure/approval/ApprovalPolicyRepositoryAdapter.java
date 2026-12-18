package com.example.platform.tool.infrastructure.approval;

import com.example.platform.tool.domain.approval.ApprovalPolicy;
import com.example.platform.tool.domain.approval.ApprovalPolicyInsert;
import com.example.platform.tool.domain.approval.ApprovalPolicyRepository;

import java.util.List;
import java.util.Optional;

/**
 * ApprovalPolicyRepository 的 MyBatis 实现（Infrastructure 层）。
 */
public class ApprovalPolicyRepositoryAdapter implements ApprovalPolicyRepository {

    private final ApprovalPolicyMapper mapper;

    public ApprovalPolicyRepositoryAdapter(ApprovalPolicyMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<ApprovalPolicy> findById(long tenantId, long policyId) {
        return Optional.ofNullable(mapper.findById(tenantId, policyId)).map(ApprovalPolicyRepositoryAdapter::toView);
    }

    @Override
    public List<ApprovalPolicy> list(long tenantId, int limit, int offset) {
        return mapper.list(tenantId, limit, offset).stream()
                .map(ApprovalPolicyRepositoryAdapter::toView).toList();
    }

    @Override
    public long count(long tenantId) {
        return mapper.count(tenantId);
    }

    @Override
    public Optional<ApprovalPolicy> findLatestPublished(long tenantId, String policyCode) {
        return Optional.ofNullable(mapper.findLatestPublished(tenantId, policyCode))
                .map(ApprovalPolicyRepositoryAdapter::toView);
    }

    @Override
    public int maxVersion(long tenantId, String policyCode) {
        return mapper.maxVersion(tenantId, policyCode);
    }

    @Override
    public long insert(ApprovalPolicyInsert insertion) {
        ApprovalPolicyMapper.PolicyRow row = new ApprovalPolicyMapper.PolicyRow();
        row.setId(insertion.id());
        row.setTenantId(insertion.tenantId());
        row.setPolicyCode(insertion.policyCode());
        row.setPolicyName(insertion.policyName());
        row.setPolicyVersion(insertion.policyVersion());
        row.setRiskLevel(insertion.riskLevel());
        row.setApprovalMode(insertion.approvalMode());
        row.setApprovalConfig(insertion.approvalConfigJson());
        row.setStatus(insertion.status());
        row.setEffectiveAt(insertion.effectiveAt());
        row.setExpiredAt(insertion.expiredAt());
        mapper.insert(row);
        if (row.getId() == null) {
            throw new IllegalStateException("generated approval policy id was not returned");
        }
        return row.getId();
    }

    @Override
    public int updateStatus(long tenantId, long policyId, String expectedStatus, String newStatus) {
        return mapper.updateStatus(tenantId, policyId, expectedStatus, newStatus);
    }

    private static ApprovalPolicy toView(ApprovalPolicyMapper.PolicyRow r) {
        return new ApprovalPolicy(
                r.getId() == null ? 0L : r.getId(),
                r.getTenantId() == null ? 0L : r.getTenantId(),
                r.getPolicyCode(), r.getPolicyName(),
                r.getPolicyVersion() == null ? 0 : r.getPolicyVersion(),
                r.getRiskLevel(), r.getApprovalMode(),
                r.getApprovalConfig() == null ? "{}" : r.getApprovalConfig(),
                r.getStatus(), r.getEffectiveAt(), r.getExpiredAt(),
                r.getRowVersion() == null ? 0L : r.getRowVersion());
    }
}