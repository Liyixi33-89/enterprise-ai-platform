package com.example.platform.evaluation.domain;

import java.util.List;
import java.util.Optional;

/**
 * 评测治理仓储端口（domain 定义；infrastructure MyBatis 实现；M7.1）。
 *
 * <p>表所有权：platform-evaluation 拥有 {@code ai_evaluation_dataset} /
 * {@code ai_evaluation_job}。
 */
public interface EvaluationRepository {

    // ------------------------------------------------------------- dataset

    long insertDataset(EvaluationDataset dataset);

    Optional<EvaluationDataset> findDataset(long tenantId, long datasetId);

    Optional<EvaluationDataset> findByCodeAndVersion(long tenantId, String code, int version);

    List<EvaluationDataset> listDatasets(long tenantId, int limit, int offset);

    /** 发布（DRAFT → ACTIVE）。 */
    int publishDataset(long tenantId, long datasetId, long expectedRowVersion);

    /** 归档（ACTIVE → ARCHIVED）。 */
    int archiveDataset(long tenantId, long datasetId, long expectedRowVersion);

    // ----------------------------------------------------------------- job

    long insertJob(EvaluationJob job);

    Optional<EvaluationJob> findJob(long tenantId, long jobId);

    List<EvaluationJob> listJobs(long tenantId, int limit, int offset);

    /** 状态投影迁移（CAS：仅当当前状态等于 fromStatus）。 */
    int transitionJob(long tenantId, long jobId, String fromStatus, String targetStatus);
}