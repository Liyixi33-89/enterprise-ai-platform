-- ======================================================================
-- Flyway migration: V006__sys_knowledge.sql
-- 目标库: platform_db
-- 来源: platform_db/ddl/05_sys_knowledge.sql
-- 表数: 3 — ai_knowledge_base, ai_document, ai_document_version
--
-- ⚠️ 本脚本不含 IF NOT EXISTS（DB-013 §6.4：迁移失败必须暴露）。
--   例外：CREATE EXTENSION IF NOT EXISTS 保留（扩展无序号，且可能被 DBA 预装）。
-- ⚠️ Flyway 引擎版本待 M0.1 兼容验证后锁定（DB13-DEC-002）。
--    脚本内容不受引擎版本影响。
-- ======================================================================
CREATE TABLE ai_knowledge_base (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    code VARCHAR(100) NOT NULL,
    name VARCHAR(200) NOT NULL,
    description VARCHAR(1000),

    profile_version VARCHAR(100) NOT NULL,
    profile_hash CHAR(64) NOT NULL,

    active_generation_id VARCHAR(128),

    status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
    generation_revision BIGINT NOT NULL DEFAULT 0,

    metadata_json JSONB,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_ai_kb_tenant
        FOREIGN KEY (tenant_id)
        REFERENCES sys_tenant(id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_kb_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_kb_tenant_code
        UNIQUE (tenant_id, code),

    CONSTRAINT ck_ai_kb_status
        CHECK (
            status IN (
                'ACTIVE',
                'BUILDING',
                'DISABLED',
                'DELETING',
                'DELETED'
            )
        ),

    CONSTRAINT ck_ai_kb_generation_revision
        CHECK (generation_revision >= 0),

    CONSTRAINT ck_ai_kb_profile_hash
        CHECK (profile_hash ~ '^[0-9a-f]{64}$'),

    CONSTRAINT ck_ai_kb_metadata_object
        CHECK (
            metadata_json IS NULL
            OR jsonb_typeof(metadata_json) = 'object'
        )
);

CREATE INDEX idx_ai_kb_tenant_status_updated
    ON ai_knowledge_base (
        tenant_id,
        status,
        updated_at DESC
    );

CREATE INDEX idx_ai_kb_active_generation
    ON ai_knowledge_base (
        tenant_id,
        active_generation_id
    )
    WHERE active_generation_id IS NOT NULL;

CREATE TABLE ai_document (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    kb_id BIGINT NOT NULL,

    name VARCHAR(255) NOT NULL,
    description VARCHAR(1000),

    active_version_id BIGINT,

    status VARCHAR(32) NOT NULL DEFAULT 'PENDING',
    deleted_at TIMESTAMPTZ,

    metadata_json JSONB,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_ai_document_tenant
        FOREIGN KEY (tenant_id)
        REFERENCES sys_tenant(id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_ai_document_kb
        FOREIGN KEY (tenant_id, kb_id)
        REFERENCES ai_knowledge_base(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_document_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT ck_ai_document_status
        CHECK (
            status IN (
                'PENDING',
                'ACTIVE',
                'FAILED',
                'DELETING',
                'DELETED'
            )
        ),

    CONSTRAINT ck_ai_document_deleted_at
        CHECK (
            (status IN ('DELETING', 'DELETED') AND deleted_at IS NOT NULL)
            OR
            (status NOT IN ('DELETING', 'DELETED'))
        ),

    CONSTRAINT ck_ai_document_metadata_object
        CHECK (
            metadata_json IS NULL
            OR jsonb_typeof(metadata_json) = 'object'
        )
);

CREATE INDEX idx_ai_document_kb_status
    ON ai_document (
        tenant_id,
        kb_id,
        status
    );

CREATE INDEX idx_ai_document_status_updated
    ON ai_document (
        tenant_id,
        status,
        updated_at DESC
    );

CREATE INDEX idx_ai_document_deleted_at
    ON ai_document (
        tenant_id,
        deleted_at
    )
    WHERE deleted_at IS NOT NULL;

CREATE TABLE ai_document_version (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    document_id BIGINT NOT NULL,

    version INTEGER NOT NULL,

    object_key VARCHAR(1024) NOT NULL,
    sha256 CHAR(64) NOT NULL,

    file_size BIGINT NOT NULL,
    mime VARCHAR(150) NOT NULL,
    original_filename VARCHAR(255) NOT NULL,

    status VARCHAR(32) NOT NULL DEFAULT 'UPLOADED',

    processing_manifest_hash CHAR(64),

    failure_code VARCHAR(100),
    failure_message VARCHAR(1000),

    processed_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_ai_document_version_tenant
        FOREIGN KEY (tenant_id)
        REFERENCES sys_tenant(id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_ai_document_version_document
        FOREIGN KEY (tenant_id, document_id)
        REFERENCES ai_document(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_document_version_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_document_version_number
        UNIQUE (tenant_id, document_id, version),

    CONSTRAINT uk_ai_document_version_document_id
        UNIQUE (tenant_id, document_id, id),

    CONSTRAINT ck_ai_document_version_positive
        CHECK (version > 0),

    CONSTRAINT ck_ai_document_version_file_size
        CHECK (file_size > 0),

    CONSTRAINT ck_ai_document_version_sha256
        CHECK (sha256 ~ '^[0-9a-f]{64}$'),

    CONSTRAINT ck_ai_document_version_manifest_hash
        CHECK (
            processing_manifest_hash IS NULL
            OR processing_manifest_hash ~ '^[0-9a-f]{64}$'
        ),

    CONSTRAINT ck_ai_document_version_status
        CHECK (
            status IN (
                'UPLOADED',
                'SCAN_PENDING',
                'PROCESSING',
                'READY',
                'FAILED',
                'DELETING',
                'DELETED'
            )
        ),

    CONSTRAINT ck_ai_document_version_failure
        CHECK (
            status <> 'FAILED'
            OR failure_code IS NOT NULL
        )
);

CREATE INDEX idx_ai_document_version_document_status
    ON ai_document_version (
        tenant_id,
        document_id,
        status
    );

CREATE INDEX idx_ai_document_version_status_updated
    ON ai_document_version (
        tenant_id,
        status,
        updated_at DESC
    );

CREATE INDEX idx_ai_document_version_sha256
    ON ai_document_version (
        tenant_id,
        sha256
    );
