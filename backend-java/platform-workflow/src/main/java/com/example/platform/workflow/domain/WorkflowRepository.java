package com.example.platform.workflow.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Workflow 配置仓储端口（domain 定义；infrastructure MyBatis 实现；M6.1）。
 *
 * <p>表所有权：platform-workflow 拥有 {@code ai_workflow_config} / {@code ai_workflow_version}
 * / {@code ai_workflow_node} / {@code ai_workflow_edge}。
 */
public interface WorkflowRepository {

    long insertWorkflow(WorkflowConfig workflow);

    Optional<WorkflowConfig> findWorkflow(long tenantId, long workflowId);

    Optional<WorkflowConfig> findByCode(long tenantId, String code);

    List<WorkflowConfig> listWorkflows(long tenantId, int limit, int offset);

    long countWorkflows(long tenantId);

    int updateWorkflowPublished(long tenantId, long workflowId, long versionId, String status,
                                long expectedRowVersion);

    int updateWorkflowStatus(long tenantId, long workflowId, String status,
                             long expectedRowVersion);

    long insertVersion(WorkflowVersion version);

    Optional<WorkflowVersion> findVersion(long tenantId, long versionId);

    Optional<WorkflowVersion> findVersionOwned(long tenantId, long workflowId, long versionId);

    List<WorkflowVersion> listVersions(long tenantId, long workflowId);

    Optional<WorkflowVersion> findLatestVersion(long tenantId, long workflowId);

    int publishVersion(long tenantId, long versionId, Instant publishedAt,
                       long expectedRowVersion);

    int revokeVersion(long tenantId, long versionId, long expectedRowVersion);

    /** 校验回执状态更新（VALIDATED：Python validate PASS 后）。 */
    int markValidated(long tenantId, long versionId, String status, long expectedRowVersion);
}