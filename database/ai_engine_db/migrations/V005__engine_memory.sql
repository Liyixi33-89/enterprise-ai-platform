-- ======================================================================
-- Flyway migration: V005__engine_memory.sql
-- 目标库: ai_engine_db
-- 来源: ai_engine_db/ddl/04_engine_memory.sql
-- 表数: 3 — conversation_context, engine_message, memory_record
--
-- ⚠️ 本脚本不含 IF NOT EXISTS（DB-013 §6.4：迁移失败必须暴露）。
--   例外：CREATE EXTENSION IF NOT EXISTS 保留（扩展无序号，且可能被 DBA 预装）。
-- ⚠️ Flyway 引擎版本待 M0.1 兼容验证后锁定（DB13-DEC-002）。
--    脚本内容不受引擎版本影响。
-- ======================================================================
CREATE TABLE conversation_context (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    platform_conversation_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,

    last_message_sequence BIGINT NOT NULL DEFAULT 0,

    summary_ref JSONB,

    context_version BIGINT NOT NULL DEFAULT 0,

    auth_epoch_snapshot BIGINT,

    context_status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE',

    deleted_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT uk_conversation_context_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_conversation_context_conversation
        UNIQUE (
            tenant_id,
            platform_conversation_id
        ),

    CONSTRAINT ck_conversation_context_status
        CHECK (
            context_status IN (
                'ACTIVE',
                'DELETING',
                'DELETED'
            )
        ),

    CONSTRAINT ck_conversation_context_sequence
        CHECK (last_message_sequence >= 0)
);

CREATE TABLE engine_message (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    context_id BIGINT NOT NULL,
    execution_id BIGINT NOT NULL,

    message_sequence BIGINT NOT NULL,

    message_role VARCHAR(24) NOT NULL,
    message_type VARCHAR(32) NOT NULL DEFAULT 'TEXT',

    tool_call_id VARCHAR(128),

    content JSONB NOT NULL,

    content_hash VARCHAR(64) NOT NULL,

    source_message_id BIGINT,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_engine_message_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_engine_message_sequence
        UNIQUE (
            tenant_id,
            context_id,
            message_sequence
        ),

    CONSTRAINT fk_engine_message_context
        FOREIGN KEY (tenant_id, context_id)
        REFERENCES conversation_context (tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_engine_message_execution
        FOREIGN KEY (tenant_id, execution_id)
        REFERENCES engine_execution (tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT ck_engine_message_role
        CHECK (
            message_role IN (
                'SYSTEM',
                'USER',
                'ASSISTANT',
                'TOOL'
            )
        ),

    CONSTRAINT ck_engine_message_type
        CHECK (
            message_type IN (
                'TEXT',
                'TOOL_CALL',
                'TOOL_RESULT',
                'MULTIMODAL',
                'STRUCTURED'
            )
        ),

    CONSTRAINT ck_engine_message_content
        CHECK (jsonb_typeof(content) IN ('object', 'array')),

    CONSTRAINT ck_engine_message_hash
        CHECK (content_hash ~ '^[0-9a-f]{64}$')
);

CREATE TABLE memory_record (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    context_id BIGINT,

    user_id BIGINT NOT NULL,

    memory_type VARCHAR(32) NOT NULL,

    content JSONB NOT NULL,

    content_hash VARCHAR(64) NOT NULL,

    acl_epoch_snapshot BIGINT,

    expires_at TIMESTAMPTZ,

    memory_status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE',

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_memory_record_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT fk_memory_record_context
        FOREIGN KEY (tenant_id, context_id)
        REFERENCES conversation_context (tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT ck_memory_record_type
        CHECK (
            memory_type IN (
                'CONTEXT',
                'SUMMARY',
                'EXPLICIT',
                'SEMANTIC'
            )
        ),

    CONSTRAINT ck_memory_record_status
        CHECK (
            memory_status IN (
                'ACTIVE',
                'EXPIRED',
                'DELETING',
                'DELETED'
            )
        ),

    CONSTRAINT ck_memory_record_content
        CHECK (jsonb_typeof(content) = 'object'),

    CONSTRAINT ck_memory_record_hash
        CHECK (content_hash ~ '^[0-9a-f]{64}$')
);
