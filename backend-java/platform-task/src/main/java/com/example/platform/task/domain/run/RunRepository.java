package com.example.platform.task.domain.run;

import java.time.Instant;
import java.util.Optional;

/**
 * Run / Task 创建仓储端口（domain 定义，infrastructure 用 MyBatis 实现）。
 *
 * <p>表所有权：task 模块拥有 platform_run / platform_run_projection / platform_task /
 * ai_manifest（ARCH-002 §7.2）。
 */
public interface RunRepository {

    /** 按幂等请求键查找既有 Run（tenant + request_id 唯一）。 */
    Optional<RunRequestRef> findRunByRequestId(long tenantId, String requestId);

    /** 插入 platform_task（CREATED）并回填 id。 */
    long insertTask(NewTask task);

    /** 插入 platform_run（request_id 为幂等键）。 */
    void insertRun(NewRun run);

    /** 插入 ai_manifest（冻结配置快照，不可变）。 */
    void insertManifest(NewManifest manifest);

    /** 插入 platform_run_projection（初始 ACCEPTED）。 */
    void insertProjection(NewProjection projection);

    /** 更新 Run 取消/恢复意图时间戳（cancel_requested_at / resume_requested_at）。 */
    void markRunControlIntent(long tenantId, long runId, boolean cancel, Instant at);

    /** 幂等键命中时的既有 Run 引用。 */
    record RunRequestRef(long runId, long taskId) {
    }

    /** 新建 Task。 */
    record NewTask(long id, long tenantId, String taskCode, long ownerUserId, String taskType,
                   String title, String status) {
    }

    /** 新建 Run。 */
    record NewRun(long id, long tenantId, String runCode, long taskId, long ownerUserId,
                  String runType, long targetId, long targetVersionId, String manifestId,
                  String manifestHash, String requestId, Instant deadlineAt) {
    }

    /** 冻结 Manifest 快照。 */
    record NewManifest(long id, long tenantId, long runId, String manifestHash,
                       String schemaVersion, String contentJson, String entryType,
                       long entryVersionId, String dependencyHash, Instant deadlineAt) {
    }

    /** 初始 Run 投影。 */
    record NewProjection(long id, long tenantId, long runId, String status, Instant projectedAt) {
    }
}