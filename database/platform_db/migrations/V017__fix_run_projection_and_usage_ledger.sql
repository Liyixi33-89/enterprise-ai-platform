-- ======================================================================
-- Flyway migration: V017__fix_run_projection_and_usage_ledger.sql
-- 目标库: platform_db
-- 依据: DEC-API-003 / CONTRACT-008 §7 / CONTRACT-009 §6.3 §12.2 / DB-007 / DB-008
--
-- 1) platform_run.fk_platform_run_task 原先自指 platform_run → 改指 platform_task
-- 2) platform_run_projection.fk_platform_run_projection_projection_run 原先自指 → 改指 platform_run
-- 3) platform_run_projection.status / platform_task.status 对齐 DEC-API-003 投影层枚举
-- 4) ai_usage_record 增加 call_id / attempt_no + UK(tenant_id, call_id, attempt_no)
--    并把 quantity 改为可空（UNKNOWN 不得以 0 冒充用量）
--
-- ⚠️ 不加显式 BEGIN/COMMIT：Flyway 自行管理迁移事务（显式 BEGIN 会触发
--    "there is already a transaction in progress" 导致迁移失败）。
-- ======================================================================

-- 1) fk_platform_run_task → platform_task(tenant_id, id)
ALTER TABLE platform_run DROP CONSTRAINT fk_platform_run_task;
ALTER TABLE platform_run ADD CONSTRAINT fk_platform_run_task
    FOREIGN KEY (tenant_id, task_id)
    REFERENCES platform_task(tenant_id, id)
    ON DELETE RESTRICT;

-- 2) platform_run_projection → platform_run(tenant_id, id)
ALTER TABLE platform_run_projection DROP CONSTRAINT fk_platform_run_projection_projection_run;
ALTER TABLE platform_run_projection ADD CONSTRAINT fk_platform_run_projection_projection_run
    FOREIGN KEY (tenant_id, run_id)
    REFERENCES platform_run(tenant_id, id)
    ON DELETE RESTRICT;

-- 3) platform_run_projection：先增补字段（供旧值收敛使用），再收敛旧值，再加新 CHECK
ALTER TABLE platform_run_projection
    ADD COLUMN current_execution_id BIGINT,
    ADD COLUMN waiting_reason VARCHAR(32),
    ADD COLUMN error_code VARCHAR(100),
    ADD COLUMN reconciliation_required BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN reconciliation_reason VARCHAR(500),
    ADD COLUMN pending_gap_sequence BIGINT,
    ADD CONSTRAINT ck_platform_run_projection_projection_waiting_reason
        CHECK (
            waiting_reason IS NULL
            OR waiting_reason IN (
                'APPROVAL',
                'CALLBACK',
                'RECONCILIATION',
                'RESOURCE',
                'OTHER'
            )
        );

ALTER TABLE platform_run_projection ALTER COLUMN status SET DEFAULT 'ACCEPTED';
ALTER TABLE platform_run_projection DROP CONSTRAINT ck_platform_run_projection_projection_status;
-- 旧草案值收敛到新枚举（仅影响旧数据；空库/测试库无行）
-- ⚠️ DEC-API-003 §2.5：UNKNOWN 不得折叠为 FAILED，投影为 WAITING + reconciliation_required
UPDATE platform_run_projection SET status = 'SUCCEEDED' WHERE status = 'SUCCESS';
UPDATE platform_run_projection
   SET status = 'WAITING', reconciliation_required = TRUE,
       reconciliation_reason = 'UNKNOWN_MIGRATED'
 WHERE status = 'UNKNOWN';
UPDATE platform_run_projection SET status = 'CANCEL_REQUESTED' WHERE status = 'CANCELLING';
UPDATE platform_run_projection
   SET status = 'WAITING'
 WHERE status IN ('WAITING_APPROVAL', 'WAITING_INPUT', 'PAUSED');
UPDATE platform_run_projection SET status = 'ACCEPTED' WHERE status = 'CREATED';
ALTER TABLE platform_run_projection ADD CONSTRAINT ck_platform_run_projection_projection_status
    CHECK (
        status IN (
            'ACCEPTED',
            'QUEUED',
            'RUNNING',
            'WAITING',
            'SUCCEEDED',
            'FAILED',
            'CANCEL_REQUESTED',
            'CANCELED',
            'TIMED_OUT',
            'REJECTED'
        )
    );

-- 3.1) platform_task.status 对齐 task-state.schema.json 12 态（DEC-API-003）
ALTER TABLE platform_task ALTER COLUMN status SET DEFAULT 'CREATED';
ALTER TABLE platform_task DROP CONSTRAINT ck_platform_task_status;
UPDATE platform_task SET status = 'CREATED' WHERE status = 'PENDING';
UPDATE platform_task SET status = 'SUCCEEDED' WHERE status = 'SUCCESS';
UPDATE platform_task SET status = 'FAILED' WHERE status = 'PARTIAL_SUCCESS';
UPDATE platform_task SET status = 'CANCEL_REQUESTED' WHERE status IN ('CANCELLING');
UPDATE platform_task SET status = 'WAITING' WHERE status IN ('WAITING_APPROVAL', 'WAITING_INPUT');
ALTER TABLE platform_task ADD CONSTRAINT ck_platform_task_status
    CHECK (
        status IN (
            'CREATED',
            'QUEUED',
            'DISPATCHING',
            'ACCEPTED',
            'RUNNING',
            'WAITING',
            'CANCEL_REQUESTED',
            'SUCCEEDED',
            'FAILED',
            'CANCELED',
            'TIMED_OUT',
            'REJECTED'
        )
    );

-- 4) ai_usage_record 账本业务键
ALTER TABLE ai_usage_record
    ADD COLUMN call_id VARCHAR(128),
    ADD COLUMN attempt_no INTEGER;

ALTER TABLE ai_usage_record ALTER COLUMN quantity DROP NOT NULL;
ALTER TABLE ai_usage_record DROP CONSTRAINT ck_ai_usage_quantity;
ALTER TABLE ai_usage_record ADD CONSTRAINT ck_ai_usage_quantity
    CHECK (quantity IS NULL OR quantity >= 0);

ALTER TABLE ai_usage_record ADD CONSTRAINT ck_ai_usage_call_pair
    CHECK (
        (call_id IS NULL AND attempt_no IS NULL)
        OR (
            call_id IS NOT NULL
            AND attempt_no IS NOT NULL
            AND attempt_no >= 1
        )
    );

ALTER TABLE ai_usage_record ADD CONSTRAINT uk_ai_usage_call_attempt
    UNIQUE (tenant_id, call_id, attempt_no);