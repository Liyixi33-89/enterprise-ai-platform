-- ======================================================================
-- Flyway migration: V014__sys_file_object.sql
-- 目标库: platform_db
-- 来源: platform_db/ddl/14_sys_file_object.sql
-- 表数: 5 — platform_file, platform_file_version, platform_storage_object, platform_file_upload_session, platform_storage_policy
--
-- ⚠️ 本脚本不含 IF NOT EXISTS（DB-013 §6.4：迁移失败必须暴露）。
--   例外：CREATE EXTENSION IF NOT EXISTS 保留（扩展无序号，且可能被 DBA 预装）。
-- ⚠️ Flyway 引擎版本待 M0.1 兼容验证后锁定（DB13-DEC-002）。
--    脚本内容不受引擎版本影响。
-- ======================================================================
CREATE TABLE platform_file (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    file_code VARCHAR(64) NOT NULL,
    file_name VARCHAR(512) NOT NULL,
    original_file_name VARCHAR(512),

    file_category VARCHAR(64) NOT NULL,
    source_type VARCHAR(64) NOT NULL,

    owner_user_id BIGINT,

    storage_policy_id BIGINT NOT NULL,
    current_version_id BIGINT,

    status VARCHAR(32) NOT NULL,

    legal_hold BOOLEAN NOT NULL DEFAULT FALSE,
    retention_until TIMESTAMPTZ,

    deleted_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT uk_platform_file_tenant_code
        UNIQUE (tenant_id, file_code),

    CONSTRAINT uk_platform_file_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT ck_platform_file_status
        CHECK (
            status IN (
                'UPLOADING',
                'QUARANTINED',
                'SCANNING',
                'AVAILABLE',
                'REJECTED',
                'DELETING',
                'DELETED',
                'FAILED'
            )
        )
);

CREATE INDEX idx_platform_file_tenant_status
    ON platform_file (tenant_id, status);

CREATE INDEX idx_platform_file_tenant_category
    ON platform_file (tenant_id, file_category);

CREATE INDEX idx_platform_file_retention
    ON platform_file (retention_until)
    WHERE status = 'AVAILABLE'
      AND legal_hold = FALSE;

CREATE TABLE platform_file_version (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    file_id BIGINT NOT NULL,

    version_no INTEGER NOT NULL,

    object_id BIGINT,

    file_name VARCHAR(512) NOT NULL,
    content_type VARCHAR(255),
    file_extension VARCHAR(32),

    file_size BIGINT NOT NULL,
    sha256 CHAR(64),

    status VARCHAR(32) NOT NULL,
    scan_status VARCHAR(32) NOT NULL DEFAULT 'PENDING',

    created_by BIGINT,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_file_version_file
        FOREIGN KEY (tenant_id, file_id)
        REFERENCES platform_file (tenant_id, id),

    CONSTRAINT uk_file_version_no
        UNIQUE (tenant_id, file_id, version_no),

    CONSTRAINT uk_file_version_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT ck_file_version_size
        CHECK (file_size >= 0),

    CONSTRAINT ck_file_version_status
        CHECK (
            status IN (
                'PENDING',
                'UPLOADED',
                'SCANNING',
                'AVAILABLE',
                'REJECTED',
                'DELETING',
                'DELETED',
                'FAILED'
            )
        )
);

CREATE INDEX idx_file_version_file
    ON platform_file_version (tenant_id, file_id, version_no DESC);

CREATE TABLE platform_storage_object (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    file_version_id BIGINT NOT NULL,

    provider_code VARCHAR(64) NOT NULL,
    storage_region VARCHAR(128),

    bucket_name VARCHAR(255) NOT NULL,
    object_key VARCHAR(1024) NOT NULL,
    object_version_id VARCHAR(512),

    storage_class VARCHAR(64),
    encryption_mode VARCHAR(64),

    checksum_algorithm VARCHAR(32) NOT NULL,
    checksum_value VARCHAR(128) NOT NULL,

    file_size BIGINT NOT NULL,

    storage_status VARCHAR(32) NOT NULL,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_storage_object_file_version
        FOREIGN KEY (tenant_id, file_version_id)
        REFERENCES platform_file_version (tenant_id, id),

    CONSTRAINT uk_storage_object_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT ck_storage_object_size
        CHECK (file_size >= 0),

    CONSTRAINT ck_storage_object_status
        CHECK (
            storage_status IN (
                'PENDING',
                'UPLOADING',
                'STORED',
                'QUARANTINED',
                'DELETING',
                'DELETED',
                'DELETE_FAILED',
                'UNKNOWN'
            )
        )
);

CREATE UNIQUE INDEX uk_storage_object_location
    ON platform_storage_object (
        provider_code,
        bucket_name,
        object_key,
        COALESCE(object_version_id, '')
    );

CREATE INDEX idx_storage_object_version
    ON platform_storage_object (tenant_id, file_version_id);

CREATE TABLE platform_file_upload_session (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    file_id BIGINT NOT NULL,
    file_version_id BIGINT NOT NULL,

    upload_session_code VARCHAR(64) NOT NULL,
    upload_token_hash VARCHAR(128),

    expected_size BIGINT NOT NULL,
    expected_sha256 CHAR(64),
    expected_content_type VARCHAR(255),

    uploaded_size BIGINT,
    uploaded_checksum VARCHAR(128),

    provider_upload_id VARCHAR(512),

    status VARCHAR(32) NOT NULL,

    expires_at TIMESTAMPTZ NOT NULL,
    completed_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_upload_session_file
        FOREIGN KEY (tenant_id, file_id)
        REFERENCES platform_file (tenant_id, id),

    CONSTRAINT fk_upload_session_version
        FOREIGN KEY (tenant_id, file_version_id)
        REFERENCES platform_file_version (tenant_id, id),

    CONSTRAINT uk_upload_session_code
        UNIQUE (tenant_id, upload_session_code),

    CONSTRAINT ck_upload_expected_size
        CHECK (expected_size >= 0),

    CONSTRAINT ck_upload_session_status
        CHECK (
            status IN (
                'CREATED',
                'AUTHORIZED',
                'UPLOADING',
                'COMPLETING',
                'COMPLETED',
                'EXPIRED',
                'ABORTED',
                'FAILED'
            )
        )
);

CREATE INDEX idx_upload_session_expire
    ON platform_file_upload_session (expires_at)
    WHERE status IN (
        'CREATED',
        'AUTHORIZED',
        'UPLOADING',
        'COMPLETING'
    );

CREATE TABLE platform_storage_policy (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    policy_code VARCHAR(64) NOT NULL,
    policy_name VARCHAR(128) NOT NULL,

    file_category VARCHAR(64) NOT NULL,

    retention_days INTEGER,

    legal_hold_allowed BOOLEAN NOT NULL DEFAULT TRUE,
    encryption_required BOOLEAN NOT NULL DEFAULT TRUE,
    malware_scan_required BOOLEAN NOT NULL DEFAULT TRUE,

    max_file_size BIGINT,

    allowed_content_types JSONB,

    storage_class VARCHAR(64),

    enabled BOOLEAN NOT NULL DEFAULT TRUE,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_storage_policy_code
        UNIQUE (tenant_id, policy_code),

    CONSTRAINT uk_storage_policy_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT ck_storage_policy_retention
        CHECK (retention_days IS NULL OR retention_days >= 0),

    CONSTRAINT ck_storage_policy_max_size
        CHECK (max_file_size IS NULL OR max_file_size >= 0)
);

CREATE INDEX idx_storage_policy_category
    ON platform_storage_policy (tenant_id, file_category, enabled);
