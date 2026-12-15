-- ======================================================================
-- Flyway migration: V004__sys_config_model.sql
-- 目标库: platform_db
-- 来源: platform_db/ddl/03_sys_config_model.sql
-- 表数: 5 — ai_provider_config, ai_api_key, ai_model_config, ai_model_version, ai_model_route
--
-- ⚠️ 本脚本不含 IF NOT EXISTS（DB-013 §6.4：迁移失败必须暴露）。
--   例外：CREATE EXTENSION IF NOT EXISTS 保留（扩展无序号，且可能被 DBA 预装）。
-- ⚠️ Flyway 引擎版本待 M0.1 兼容验证后锁定（DB13-DEC-002）。
--    脚本内容不受引擎版本影响。
-- ======================================================================
CREATE TABLE ai_provider_config (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    code VARCHAR(64) NOT NULL,
    name VARCHAR(128) NOT NULL,

    provider_type VARCHAR(32) NOT NULL,
    base_url VARCHAR(1024),

    api_protocol VARCHAR(32) NOT NULL,
    auth_type VARCHAR(32) NOT NULL,

    connection_config JSONB NOT NULL DEFAULT '{}'::jsonb,
    egress_policy JSONB NOT NULL DEFAULT '{}'::jsonb,
    timeout_config JSONB NOT NULL DEFAULT '{}'::jsonb,

    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
    description VARCHAR(500),

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT uk_ai_provider_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_provider_code
        UNIQUE (tenant_id, code),

    CONSTRAINT ck_ai_provider_type
        CHECK (
            provider_type IN (
                'OPENAI_COMPATIBLE',
                'ANTHROPIC_COMPATIBLE',
                'GOOGLE_COMPATIBLE',
                'AZURE_OPENAI',
                'LOCAL',
                'CUSTOM'
            )
        ),

    CONSTRAINT ck_ai_provider_status
        CHECK (
            status IN (
                'DRAFT',
                'ACTIVE',
                'DISABLED',
                'ERROR',
                'DELETED'
            )
        ),

    CONSTRAINT ck_ai_provider_connection_json
        CHECK (jsonb_typeof(connection_config) = 'object'),

    CONSTRAINT ck_ai_provider_egress_json
        CHECK (jsonb_typeof(egress_policy) = 'object'),

    CONSTRAINT ck_ai_provider_timeout_json
        CHECK (jsonb_typeof(timeout_config) = 'object'),

    CONSTRAINT ck_ai_provider_row_version
        CHECK (row_version >= 0)
);

CREATE INDEX idx_ai_provider_status
    ON ai_provider_config (tenant_id, status, updated_at DESC);

CREATE TABLE ai_api_key (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    provider_id BIGINT NOT NULL,

    key_name VARCHAR(128) NOT NULL,
    purpose VARCHAR(32) NOT NULL,

    ciphertext BYTEA NOT NULL,
    nonce BYTEA NOT NULL,
    wrapped_dek BYTEA NOT NULL,

    kek_version VARCHAR(64) NOT NULL,
    encryption_algorithm VARCHAR(32) NOT NULL,

    fingerprint VARCHAR(128),
    masked_value VARCHAR(128),

    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',

    expires_at TIMESTAMPTZ,
    last_used_at TIMESTAMPTZ,

    rotated_from_id BIGINT,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT uk_ai_api_key_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT fk_ai_api_key_provider
        FOREIGN KEY (tenant_id, provider_id)
        REFERENCES ai_provider_config (tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_ai_api_key_rotated_from
        FOREIGN KEY (tenant_id, rotated_from_id)
        REFERENCES ai_api_key (tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT ck_ai_api_key_purpose
        CHECK (
            purpose IN (
                'CHAT',
                'EMBEDDING',
                'RERANK',
                'MULTIMODAL',
                'GENERAL'
            )
        ),

    CONSTRAINT ck_ai_api_key_status
        CHECK (
            status IN (
                'ACTIVE',
                'ROTATING',
                'DISABLED',
                'EXPIRED',
                'REVOKED',
                'DESTROYED'
            )
        ),

    CONSTRAINT ck_ai_api_key_algorithm
        CHECK (
            encryption_algorithm IN (
                'AES-256-GCM'
            )
        ),

    CONSTRAINT ck_ai_api_key_ciphertext
        CHECK (octet_length(ciphertext) > 0),

    CONSTRAINT ck_ai_api_key_nonce
        CHECK (octet_length(nonce) > 0),

    CONSTRAINT ck_ai_api_key_wrapped_dek
        CHECK (octet_length(wrapped_dek) > 0),

    CONSTRAINT ck_ai_api_key_row_version
        CHECK (row_version >= 0)
);

CREATE INDEX idx_ai_api_key_provider_status
    ON ai_api_key (
        tenant_id,
        provider_id,
        status,
        purpose
    );

CREATE INDEX idx_ai_api_key_expiration
    ON ai_api_key (
        tenant_id,
        expires_at
    )
    WHERE expires_at IS NOT NULL;

CREATE TABLE ai_model_config (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    provider_id BIGINT NOT NULL,

    code VARCHAR(64) NOT NULL,
    name VARCHAR(128) NOT NULL,

    model_code VARCHAR(256) NOT NULL,
    model_family VARCHAR(64),

    model_type VARCHAR(32) NOT NULL,

    published_version_id BIGINT,

    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
    description VARCHAR(500),

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT uk_ai_model_config_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_model_config_provider_code
        UNIQUE (tenant_id, provider_id, code),

    CONSTRAINT uk_ai_model_config_provider_model_code
        UNIQUE (tenant_id, provider_id, model_code),

    CONSTRAINT fk_ai_model_config_provider
        FOREIGN KEY (tenant_id, provider_id)
        REFERENCES ai_provider_config (tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT ck_ai_model_config_type
        CHECK (
            model_type IN (
                'CHAT',
                'EMBEDDING',
                'RERANK',
                'VISION',
                'AUDIO',
                'MULTIMODAL',
                'IMAGE_GENERATION'
            )
        ),

    CONSTRAINT ck_ai_model_config_status
        CHECK (
            status IN (
                'DRAFT',
                'ACTIVE',
                'DISABLED',
                'DEPRECATED',
                'DELETED'
            )
        ),

    CONSTRAINT ck_ai_model_config_row_version
        CHECK (row_version >= 0)
);

CREATE INDEX idx_ai_model_config_provider
    ON ai_model_config (
        tenant_id,
        provider_id,
        status
    );

CREATE INDEX idx_ai_model_config_type
    ON ai_model_config (
        tenant_id,
        model_type,
        status
    );

CREATE TABLE ai_model_version (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    model_id BIGINT NOT NULL,

    version INTEGER NOT NULL,
    version_label VARCHAR(64),

    capabilities_json JSONB NOT NULL,
    profile_json JSONB NOT NULL,

    price_version VARCHAR(64),
    pricing_snapshot JSONB NOT NULL DEFAULT '{}'::jsonb,

    schema_version INTEGER NOT NULL DEFAULT 1,

    definition_hash VARCHAR(64) NOT NULL,

    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
    published_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT uk_ai_model_version_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_model_version_model_version
        UNIQUE (tenant_id, model_id, version),

    CONSTRAINT uk_ai_model_version_model_id
        UNIQUE (tenant_id, model_id, id),

    CONSTRAINT fk_ai_model_version_model
        FOREIGN KEY (tenant_id, model_id)
        REFERENCES ai_model_config (tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT ck_ai_model_version_positive
        CHECK (version > 0),

    CONSTRAINT ck_ai_model_version_schema
        CHECK (schema_version > 0),

    CONSTRAINT ck_ai_model_version_capabilities
        CHECK (
            jsonb_typeof(capabilities_json) = 'object'
        ),

    CONSTRAINT ck_ai_model_version_profile
        CHECK (
            jsonb_typeof(profile_json) = 'object'
        ),

    CONSTRAINT ck_ai_model_version_pricing
        CHECK (
            jsonb_typeof(pricing_snapshot) = 'object'
        ),

    CONSTRAINT ck_ai_model_version_hash
        CHECK (
            definition_hash ~ '^[0-9a-f]{64}$'
        ),

    CONSTRAINT ck_ai_model_version_status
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

    CONSTRAINT ck_ai_model_version_published_at
        CHECK (
            status NOT IN ('PUBLISHED', 'DEPRECATED', 'REVOKED')
            OR published_at IS NOT NULL
        ),

    CONSTRAINT ck_ai_model_version_row_version
        CHECK (row_version >= 0)
);

CREATE INDEX idx_ai_model_version_status
    ON ai_model_version (
        tenant_id,
        model_id,
        status,
        version DESC
    );

CREATE TABLE ai_model_route (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    code VARCHAR(64) NOT NULL,
    name VARCHAR(128) NOT NULL,

    version INTEGER NOT NULL,

    policy_json JSONB NOT NULL,

    schema_version INTEGER NOT NULL DEFAULT 1,
    definition_hash VARCHAR(64) NOT NULL,

    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
    published_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT uk_ai_model_route_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_model_route_code_version
        UNIQUE (tenant_id, code, version),

    CONSTRAINT ck_ai_model_route_version
        CHECK (version > 0),

    CONSTRAINT ck_ai_model_route_schema
        CHECK (schema_version > 0),

    CONSTRAINT ck_ai_model_route_policy
        CHECK (
            jsonb_typeof(policy_json) = 'object'
        ),

    CONSTRAINT ck_ai_model_route_hash
        CHECK (
            definition_hash ~ '^[0-9a-f]{64}$'
        ),

    CONSTRAINT ck_ai_model_route_status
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

    CONSTRAINT ck_ai_model_route_published_at
        CHECK (
            status NOT IN ('PUBLISHED', 'DEPRECATED', 'REVOKED')
            OR published_at IS NOT NULL
        ),

    CONSTRAINT ck_ai_model_route_row_version
        CHECK (row_version >= 0)
);

CREATE INDEX idx_ai_model_route_status
    ON ai_model_route (
        tenant_id,
        code,
        status,
        version DESC
    );
