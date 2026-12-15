-- ======================================================================
-- platform_db / 15_sys_lifecycle.sql
-- 数据生命周期与删除（DB-012）
-- 表数: 1 — platform_file_deletion_job
--
-- 权威源：本文件。DB 文档中的 DDL 为参考实现，须与本文件逐字一致（DB-013 §9 C3）。
-- 生成：2026-12-15 自 docs/06-数据库设计/DB-001~016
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
