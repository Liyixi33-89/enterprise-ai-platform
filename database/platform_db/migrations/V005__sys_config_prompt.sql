-- ======================================================================
-- Flyway migration: V005__sys_config_prompt.sql
-- 目标库: platform_db
-- 来源: platform_db/ddl/04_sys_config_prompt.sql
-- 表数: 2 — ai_prompt, ai_prompt_version
--
-- ⚠️ 本脚本不含 IF NOT EXISTS（DB-013 §6.4：迁移失败必须暴露）。
--   例外：CREATE EXTENSION IF NOT EXISTS 保留（扩展无序号，且可能被 DBA 预装）。
-- ⚠️ Flyway 引擎版本待 M0.1 兼容验证后锁定（DB13-DEC-002）。
--    脚本内容不受引擎版本影响。
-- ======================================================================
CREATE TABLE ai_prompt (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    code VARCHAR(64) NOT NULL,
    name VARCHAR(128) NOT NULL,

    prompt_type VARCHAR(32) NOT NULL,

    published_version_id BIGINT,

    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
    description VARCHAR(500),

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT uk_ai_prompt_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_prompt_code
        UNIQUE (tenant_id, code),

    CONSTRAINT ck_ai_prompt_type
        CHECK (
            prompt_type IN (
                'SYSTEM',
                'USER',
                'AGENT',
                'RAG',
                'WORKFLOW',
                'TOOL',
                'EVALUATION'
            )
        ),

    CONSTRAINT ck_ai_prompt_status
        CHECK (
            status IN (
                'DRAFT',
                'ACTIVE',
                'DISABLED',
                'DEPRECATED',
                'DELETED'
            )
        ),

    CONSTRAINT ck_ai_prompt_row_version
        CHECK (row_version >= 0)
);

CREATE INDEX idx_ai_prompt_type_status
    ON ai_prompt (
        tenant_id,
        prompt_type,
        status
    );

CREATE INDEX idx_ai_prompt_updated
    ON ai_prompt (
        tenant_id,
        updated_at DESC
    );

CREATE TABLE ai_prompt_version (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    prompt_id BIGINT NOT NULL,

    version INTEGER NOT NULL,
    version_label VARCHAR(64),

    template_format VARCHAR(32) NOT NULL,
    template JSONB NOT NULL,
    variables_json JSONB NOT NULL,

    schema_version INTEGER NOT NULL DEFAULT 1,

    definition_hash VARCHAR(64) NOT NULL,

    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
    published_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT uk_ai_prompt_version_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_prompt_version_prompt_version
        UNIQUE (tenant_id, prompt_id, version),

    CONSTRAINT uk_ai_prompt_version_prompt_id
        UNIQUE (tenant_id, prompt_id, id),

    CONSTRAINT fk_ai_prompt_version_prompt
        FOREIGN KEY (tenant_id, prompt_id)
        REFERENCES ai_prompt (tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT ck_ai_prompt_version_positive
        CHECK (version > 0),

    CONSTRAINT ck_ai_prompt_template_format
        CHECK (
            template_format IN (
                'CHAT_MESSAGES_JSON'
            )
        ),

    CONSTRAINT ck_ai_prompt_template_object
        CHECK (
            jsonb_typeof(template) = 'object'
        ),

    CONSTRAINT ck_ai_prompt_variables_object
        CHECK (
            jsonb_typeof(variables_json) = 'object'
        ),

    CONSTRAINT ck_ai_prompt_schema_version
        CHECK (schema_version > 0),

    CONSTRAINT ck_ai_prompt_definition_hash
        CHECK (
            definition_hash ~ '^[0-9a-f]{64}$'
        ),

    CONSTRAINT ck_ai_prompt_version_status
        CHECK (
            status IN (
                'DRAFT',
                'VALIDATING',
                'VALIDATED',
                'PUBLISHED',
                'DEPRECATED',
                'REVOKED'
            )
        ),

    CONSTRAINT ck_ai_prompt_published_at
        CHECK (
            status NOT IN (
                'PUBLISHED',
                'DEPRECATED',
                'REVOKED'
            )
            OR published_at IS NOT NULL
        ),

    CONSTRAINT ck_ai_prompt_version_row_version
        CHECK (row_version >= 0)
);

CREATE INDEX idx_ai_prompt_version_status
    ON ai_prompt_version (
        tenant_id,
        prompt_id,
        status,
        version DESC
    );

CREATE INDEX idx_ai_prompt_version_created
    ON ai_prompt_version (
        tenant_id,
        prompt_id,
        created_at DESC
    );
