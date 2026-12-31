package com.example.platform.evaluation.infrastructure;

import com.example.platform.evaluation.domain.EvaluationDataset;
import com.example.platform.evaluation.domain.EvaluationJob;
import com.example.platform.evaluation.domain.EvaluationRepository;

import java.util.List;
import java.util.Optional;

/**
 * EvaluationRepository 的 MyBatis 实现（infrastructure 层；M7.1）。
 */
public class EvaluationRepositoryAdapter implements EvaluationRepository {

    private final EvaluationMapper mapper;

    public EvaluationRepositoryAdapter(EvaluationMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public long insertDataset(EvaluationDataset d) {
        EvaluationMapper.DatasetRow row = new EvaluationMapper.DatasetRow();
        row.setId(d.id());
        row.setTenantId(d.tenantId());
        row.setCode(d.code());
        row.setVersion(d.version());
        row.setSampleObjectRef(d.sampleObjectRef());
        row.setSourcePolicyJson(d.sourcePolicyJson());
        row.setAclPolicyJson(d.aclPolicyJson());
        row.setHash(d.hash());
        row.setStatus(d.status());
        mapper.insertDataset(row);
        return d.id();
    }

    @Override
    public Optional<EvaluationDataset> findDataset(long tenantId, long datasetId) {
        return Optional.ofNullable(mapper.findDataset(tenantId, datasetId)).map(this::toDataset);
    }

    @Override
    public Optional<EvaluationDataset> findByCodeAndVersion(long tenantId, String code,
                                                            int version) {
        return Optional.ofNullable(mapper.findByCodeAndVersion(tenantId, code, version))
                .map(this::toDataset);
    }

    @Override
    public List<EvaluationDataset> listDatasets(long tenantId, int limit, int offset) {
        return mapper.listDatasets(tenantId, limit, offset).stream().map(this::toDataset).toList();
    }

    @Override
    public int publishDataset(long tenantId, long datasetId, long expectedRowVersion) {
        return mapper.publishDataset(tenantId, datasetId, expectedRowVersion);
    }

    @Override
    public int archiveDataset(long tenantId, long datasetId, long expectedRowVersion) {
        return mapper.archiveDataset(tenantId, datasetId, expectedRowVersion);
    }

    @Override
    public long insertJob(EvaluationJob j) {
        EvaluationMapper.JobRow row = new EvaluationMapper.JobRow();
        row.setId(j.id());
        row.setTenantId(j.tenantId());
        row.setTaskId(j.taskId());
        row.setDatasetId(j.datasetId());
        row.setDatasetVersion(j.datasetVersion());
        row.setConfigJson(j.configJson());
        row.setStatusProjection(j.statusProjection());
        mapper.insertJob(row);
        return j.id();
    }

    @Override
    public Optional<EvaluationJob> findJob(long tenantId, long jobId) {
        return Optional.ofNullable(mapper.findJob(tenantId, jobId)).map(this::toJob);
    }

    @Override
    public List<EvaluationJob> listJobs(long tenantId, int limit, int offset) {
        return mapper.listJobs(tenantId, limit, offset).stream().map(this::toJob).toList();
    }

    @Override
    public int transitionJob(long tenantId, long jobId, String fromStatus, String targetStatus) {
        return mapper.transitionJob(tenantId, jobId, fromStatus, targetStatus);
    }

    private EvaluationDataset toDataset(EvaluationMapper.DatasetRow r) {
        return new EvaluationDataset(orZero(r.getId()), orZero(r.getTenantId()), r.getCode(),
                r.getVersion() == null ? 0 : r.getVersion(), r.getSampleObjectRef(),
                r.getSourcePolicyJson(), r.getAclPolicyJson(), r.getHash(), r.getStatus(),
                r.getCreatedAt(), r.getUpdatedAt(), orZero(r.getRowVersion()));
    }

    private EvaluationJob toJob(EvaluationMapper.JobRow r) {
        return new EvaluationJob(orZero(r.getId()), orZero(r.getTenantId()),
                orZero(r.getTaskId()), orZero(r.getDatasetId()),
                r.getDatasetVersion() == null ? 0 : r.getDatasetVersion(), r.getConfigJson(),
                r.getStatusProjection(), r.getCreatedAt(), r.getUpdatedAt(),
                orZero(r.getRowVersion()));
    }

    private static long orZero(Long value) {
        return value == null ? 0L : value;
    }
}