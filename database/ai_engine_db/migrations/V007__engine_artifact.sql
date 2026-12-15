-- ======================================================================
-- Flyway migration: V007__engine_artifact.sql
-- 目标库: ai_engine_db
-- 来源: ai_engine_db/ddl/06_engine_artifact.sql
-- 表数: 1 — engine_artifact
--
-- ⚠️ 本脚本不含 IF NOT EXISTS（DB-013 §6.4：迁移失败必须暴露）。
--   例外：CREATE EXTENSION IF NOT EXISTS 保留（扩展无序号，且可能被 DBA 预装）。
-- ⚠️ Flyway 引擎版本待 M0.1 兼容验证后锁定（DB13-DEC-002）。
--    脚本内容不受引擎版本影响。
-- ======================================================================
CREATE TABLE engine_artifact (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    artifact_code VARCHAR(64) NOT NULL,

    execution_id BIGINT,
    run_id BIGINT,

    artifact_type VARCHAR(64) NOT NULL,
    artifact_name VARCHAR(512) NOT NULL,

    provider_code VARCHAR(64) NOT NULL,
    bucket_name VARCHAR(255) NOT NULL,
    object_key VARCHAR(1024) NOT NULL,
    object_version_id VARCHAR(512),

    content_type VARCHAR(255),

    file_size BIGINT NOT NULL,

    checksum_algorithm VARCHAR(32) NOT NULL,
    checksum_value VARCHAR(128) NOT NULL,

    artifact_status VARCHAR(32) NOT NULL,

    expires_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT uk_engine_artifact_code
        UNIQUE (tenant_id, artifact_code),

    CONSTRAINT uk_engine_artifact_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT ck_engine_artifact_size
        CHECK (file_size >= 0),

    CONSTRAINT ck_engine_artifact_status
        CHECK (
            artifact_status IN (
                'CREATING',
                'AVAILABLE',
                'EXPIRED',
                'DELETING',
                'DELETED',
                'FAILED',
                'UNKNOWN'
            )
        )
);

CREATE INDEX idx_engine_artifact_execution
    ON engine_artifact (tenant_id, execution_id);

CREATE INDEX idx_engine_artifact_run
    ON engine_artifact (tenant_id, run_id);

CREATE INDEX idx_engine_artifact_expire
    ON engine_artifact (expires_at)
    WHERE artifact_status = 'AVAILABLE';
