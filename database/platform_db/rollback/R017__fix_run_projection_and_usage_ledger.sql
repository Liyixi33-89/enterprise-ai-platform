-- ======================================================================
-- Rollback for: V017__fix_run_projection_and_usage_ledger.sql
-- 目标库: platform_db
-- 回滚档位: R-可逆（结构可逆；已收敛的投影状态值不可恢复原始旧值）
--
-- ⚠️ 手工执行，不由 Flyway 自动运行（Community 版无 U__，DEC-DB-001）。
-- ⚠️ 不使用 CASCADE。
-- ======================================================================

BEGIN;

-- 4) ai_usage_record
ALTER TABLE ai_usage_record DROP CONSTRAINT uk_ai_usage_call_attempt;
ALTER TABLE ai_usage_record DROP CONSTRAINT ck_ai_usage_call_pair;
ALTER TABLE ai_usage_record DROP CONSTRAINT ck_ai_usage_quantity;
DELETE FROM ai_usage_record WHERE quantity IS NULL;
ALTER TABLE ai_usage_record ALTER COLUMN quantity SET NOT NULL;
ALTER TABLE ai_usage_record ADD CONSTRAINT ck_ai_usage_quantity
    CHECK (quantity >= 0);
ALTER TABLE ai_usage_record DROP COLUMN attempt_no;
ALTER TABLE ai_usage_record DROP COLUMN call_id;

-- 3.2) projection 增补列
ALTER TABLE platform_run_projection DROP CONSTRAINT ck_platform_run_projection_projection_waiting_reason;
ALTER TABLE platform_run_projection DROP COLUMN pending_gap_sequence;
ALTER TABLE platform_run_projection DROP COLUMN reconciliation_reason;
ALTER TABLE platform_run_projection DROP COLUMN reconciliation_required;
ALTER TABLE platform_run_projection DROP COLUMN error_code;
ALTER TABLE platform_run_projection DROP COLUMN waiting_reason;
ALTER TABLE platform_run_projection DROP COLUMN current_execution_id;

-- 3.1) platform_task.status 回退旧草案枚举（先映射回旧值，避免旧 CHECK 拒绝新值）
ALTER TABLE platform_task DROP CONSTRAINT ck_platform_task_status;
UPDATE platform_task SET status = 'PENDING' WHERE status IN ('CREATED', 'DISPATCHING', 'ACCEPTED');
UPDATE platform_task SET status = 'RUNNING' WHERE status IN ('WAITING', 'CANCEL_REQUESTED');
UPDATE platform_task SET status = 'RUNNING' WHERE status IN ('REJECTED', 'TIMED_OUT');
UPDATE platform_task SET status = 'SUCCESS' WHERE status = 'SUCCEEDED';
ALTER TABLE platform_task ADD CONSTRAINT ck_platform_task_status
    CHECK (
        status IN (
            'PENDING',
            'QUEUED',
            'RUNNING',
            'WAITING_APPROVAL',
            'WAITING_INPUT',
            'CANCELLING',
            'SUCCESS',
            'FAILED',
            'CANCELED',
            'PARTIAL_SUCCESS'
        )
    );
ALTER TABLE platform_task ALTER COLUMN status SET DEFAULT 'PENDING';

-- 3) platform_run_projection.status（先映射回旧草案值）
ALTER TABLE platform_run_projection DROP CONSTRAINT ck_platform_run_projection_projection_status;
UPDATE platform_run_projection SET status = 'CREATED' WHERE status IN ('ACCEPTED', 'REJECTED');
UPDATE platform_run_projection SET status = 'WAITING_APPROVAL' WHERE status IN ('WAITING', 'CANCEL_REQUESTED');
UPDATE platform_run_projection SET status = 'SUCCESS' WHERE status = 'SUCCEEDED';
UPDATE platform_run_projection SET status = 'CANCELLING' WHERE status = 'CANCELED';
ALTER TABLE platform_run_projection ADD CONSTRAINT ck_platform_run_projection_projection_status
    CHECK (
        status IN (
            'CREATED',
            'QUEUED',
            'ACCEPTED',
            'RUNNING',
            'WAITING_APPROVAL',
            'WAITING_INPUT',
            'PAUSED',
            'CANCELLING',
            'SUCCESS',
            'FAILED',
            'CANCELED',
            'TIMED_OUT',
            'UNKNOWN'
        )
    );
ALTER TABLE platform_run_projection ALTER COLUMN status SET DEFAULT 'CREATED';

-- 2) projection FK back to self (V008 原状)
ALTER TABLE platform_run_projection DROP CONSTRAINT fk_platform_run_projection_projection_run;
ALTER TABLE platform_run_projection ADD CONSTRAINT fk_platform_run_projection_projection_run
    FOREIGN KEY (tenant_id, run_id)
    REFERENCES platform_run_projection(tenant_id, id)
    ON DELETE RESTRICT;

-- 1) run FK back to self (V008 原状)
ALTER TABLE platform_run DROP CONSTRAINT fk_platform_run_task;
ALTER TABLE platform_run ADD CONSTRAINT fk_platform_run_task
    FOREIGN KEY (tenant_id, task_id)
    REFERENCES platform_run(tenant_id, id)
    ON DELETE RESTRICT;

COMMIT;