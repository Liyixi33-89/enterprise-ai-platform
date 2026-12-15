-- ======================================================================
-- Flyway migration: V015__sys_lifecycle.sql
-- 目标库: platform_db
-- 来源: platform_db/ddl/15_sys_lifecycle.sql
-- 表数: 1 — platform_file_deletion_job
--
-- ⚠️ 本脚本不含 IF NOT EXISTS（DB-013 §6.4：迁移失败必须暴露）。
--   例外：CREATE EXTENSION IF NOT EXISTS 保留（扩展无序号，且可能被 DBA 预装）。
-- ⚠️ Flyway 引擎版本待 M0.1 兼容验证后锁定（DB13-DEC-002）。
--    脚本内容不受引擎版本影响。
-- ======================================================================
CREATE TABLE platform_file_deletion_job (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    file_id BIGINT NOT NULL,

    deletion_type VARCHAR(32) NOT NULL,
    status VARCHAR(32) NOT NULL,

    reason VARCHAR(512),
    requested_by BIGINT,

    requested_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    retention_check_at TIMESTAMPTZ,

    engine_cleanup_status VARCHAR(32) NOT NULL DEFAULT 'PENDING',
    storage_cleanup_status VARCHAR(32) NOT NULL DEFAULT 'PENDING',

    retry_count INTEGER NOT NULL DEFAULT 0,
    next_retry_at TIMESTAMPTZ,

    last_error_code VARCHAR(128),
    last_error_message VARCHAR(1024),

    completed_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_file_deletion_job_file
        FOREIGN KEY (tenant_id, file_id)
        REFERENCES platform_file (tenant_id, id),

    CONSTRAINT ck_file_deletion_retry
        CHECK (retry_count >= 0),

    CONSTRAINT ck_file_deletion_status
        CHECK (
            status IN (
                'REQUESTED',
                'ACCESS_REVOKED',
                'WAITING_ENGINE',
                'WAITING_STORAGE',
                'DELETING',
                'RETRY_WAIT',
                'COMPLETED',
                'BLOCKED',
                'FAILED'
            )
        )
);

CREATE INDEX idx_file_deletion_pending
    ON platform_file_deletion_job (next_retry_at, requested_at)
    WHERE status IN (
        'REQUESTED',
        'ACCESS_REVOKED',
        'WAITING_ENGINE',
        'WAITING_STORAGE',
        'DELETING',
        'RETRY_WAIT'
    );

CREATE INDEX idx_file_deletion_file
    ON platform_file_deletion_job (tenant_id, file_id, requested_at DESC);
