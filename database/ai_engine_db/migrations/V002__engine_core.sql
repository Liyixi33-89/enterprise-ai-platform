-- ======================================================================
-- Flyway migration: V002__engine_core.sql
-- 目标库: ai_engine_db
-- 来源: ai_engine_db/ddl/01_engine_core.sql
-- 表数: 5 — engine_execution, engine_step, engine_attempt, engine_checkpoint, engine_event
--
-- ⚠️ 本脚本不含 IF NOT EXISTS（DB-013 §6.4：迁移失败必须暴露）。
--   例外：CREATE EXTENSION IF NOT EXISTS 保留（扩展无序号，且可能被 DBA 预装）。
-- ⚠️ Flyway 引擎版本待 M0.1 兼容验证后锁定（DB13-DEC-002）。
--    脚本内容不受引擎版本影响。
-- ======================================================================
CREATE TABLE engine_execution (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    platform_run_id BIGINT NOT NULL,
    platform_task_id BIGINT,

    execution_type VARCHAR(32) NOT NULL,
    execution_status VARCHAR(32) NOT NULL DEFAULT 'ACCEPTED',

    manifest_id BIGINT NOT NULL,
    manifest_hash VARCHAR(64) NOT NULL,
    manifest_schema_version VARCHAR(32) NOT NULL,
    manifest_json JSONB NOT NULL,

    execution_config_hash VARCHAR(64) NOT NULL,

    user_id BIGINT,

    deadline_at TIMESTAMPTZ NOT NULL,

    started_at TIMESTAMPTZ,
    finished_at TIMESTAMPTZ,

    lease_owner VARCHAR(128),
    lease_until TIMESTAMPTZ,

    fencing_token BIGINT NOT NULL DEFAULT 0,

    heartbeat_at TIMESTAMPTZ,

    cancel_requested_at TIMESTAMPTZ,

    current_checkpoint_id BIGINT,

    last_event_sequence BIGINT NOT NULL DEFAULT 0,

    error_code VARCHAR(96),
    error_summary VARCHAR(512),

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT uk_engine_execution_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_engine_execution_platform_run
        UNIQUE (tenant_id, platform_run_id),

    CONSTRAINT ck_engine_execution_type
        CHECK (
            execution_type IN (
                'CHAT',
                'AGENT',
                'WORKFLOW',
                'RAG',
                'EVALUATION',
                'DOCUMENT_PROCESSING'
            )
        ),

    CONSTRAINT ck_engine_execution_status
        CHECK (
            execution_status IN (
                'ACCEPTED',
                'QUEUED',
                'RUNNING',
                'WAITING',
                'WAITING_APPROVAL',
                'CANCEL_REQUESTED',
                'SUCCESS',
                'FAILED',
                'CANCELED',
                'UNKNOWN',
                'TIMED_OUT'
            )
        ),

    CONSTRAINT ck_engine_execution_fencing
        CHECK (fencing_token >= 0),

    CONSTRAINT ck_engine_execution_event_sequence
        CHECK (last_event_sequence >= 0),

    CONSTRAINT ck_engine_execution_manifest
        CHECK (jsonb_typeof(manifest_json) = 'object'),

    CONSTRAINT ck_engine_execution_manifest_hash
        CHECK (manifest_hash ~ '^[0-9a-f]{64}$'),

    CONSTRAINT ck_engine_execution_config_hash
        CHECK (execution_config_hash ~ '^[0-9a-f]{64}$')
);

CREATE TABLE engine_step (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    execution_id BIGINT NOT NULL,

    step_sequence BIGINT NOT NULL,
    step_key VARCHAR(128) NOT NULL,

    step_type VARCHAR(32) NOT NULL,
    step_status VARCHAR(24) NOT NULL DEFAULT 'PENDING',

    input_ref JSONB,
    output_ref JSONB,

    started_at TIMESTAMPTZ,
    finished_at TIMESTAMPTZ,

    error_code VARCHAR(96),
    error_summary VARCHAR(512),

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT uk_engine_step_tenant_id
        UNIQUE (tenant_id, id),

    -- 支撑 engine_attempt / tool_execution / workflow_node_execution / engine_usage_event
    -- 的复合外键 (tenant_id, execution_id, step_id)
    CONSTRAINT uk_engine_step_execution_id
        UNIQUE (tenant_id, execution_id, id),

    CONSTRAINT uk_engine_step_execution_sequence
        UNIQUE (
            tenant_id,
            execution_id,
            step_sequence
        ),

    CONSTRAINT uk_engine_step_execution_key
        UNIQUE (
            tenant_id,
            execution_id,
            step_key
        ),

    CONSTRAINT fk_engine_step_execution
        FOREIGN KEY (tenant_id, execution_id)
        REFERENCES engine_execution (tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT ck_engine_step_type
        CHECK (
            step_type IN (
                'SYSTEM',
                'MODEL',
                'RETRIEVAL',
                'TOOL',
                'WORKFLOW_NODE',
                'MEMORY',
                'VALIDATION',
                'OUTPUT'
            )
        ),

    CONSTRAINT ck_engine_step_status
        CHECK (
            step_status IN (
                'PENDING',
                'RUNNING',
                'WAITING',
                'SUCCESS',
                'FAILED',
                'CANCELED',
                'UNKNOWN',
                'SKIPPED'
            )
        ),

    CONSTRAINT ck_engine_step_sequence
        CHECK (step_sequence > 0)
);

CREATE TABLE engine_attempt (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    execution_id BIGINT NOT NULL,
    step_id BIGINT NOT NULL,

    attempt_no INTEGER NOT NULL,

    attempt_status VARCHAR(24) NOT NULL DEFAULT 'RUNNING',

    worker_id VARCHAR(128) NOT NULL,
    fencing_token BIGINT NOT NULL,

    request_hash VARCHAR(64),

    response_ref JSONB,

    error_code VARCHAR(96),
    error_summary VARCHAR(512),

    started_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    finished_at TIMESTAMPTZ,

    duration_ms BIGINT,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_engine_attempt_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_engine_attempt_step_no
        UNIQUE (
            tenant_id,
            step_id,
            attempt_no
        ),

    CONSTRAINT fk_engine_attempt_step
        FOREIGN KEY (
            tenant_id,
            execution_id,
            step_id
        )
        REFERENCES engine_step (
            tenant_id,
            execution_id,
            id
        )
        ON DELETE RESTRICT,

    CONSTRAINT ck_engine_attempt_no
        CHECK (attempt_no > 0),

    CONSTRAINT ck_engine_attempt_status
        CHECK (
            attempt_status IN (
                'RUNNING',
                'SUCCESS',
                'FAILED',
                'CANCELED',
                'UNKNOWN',
                'TIMED_OUT'
            )
        ),

    CONSTRAINT ck_engine_attempt_fencing
        CHECK (fencing_token >= 0),

    CONSTRAINT ck_engine_attempt_duration
        CHECK (
            duration_ms IS NULL
            OR duration_ms >= 0
        )
);

CREATE TABLE engine_checkpoint (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    execution_id BIGINT NOT NULL,

    checkpoint_sequence BIGINT NOT NULL,

    graph_version VARCHAR(64) NOT NULL,
    runtime_version VARCHAR(64) NOT NULL,
    state_schema_version VARCHAR(32) NOT NULL,

    state_json JSONB NOT NULL,
    state_hash VARCHAR(64) NOT NULL,

    next_action VARCHAR(128),

    parent_checkpoint_id BIGINT,

    fencing_token BIGINT NOT NULL,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_engine_checkpoint_tenant_id
        UNIQUE (tenant_id, id),

    -- 支撑以 (tenant_id, execution_id, checkpoint_id) 引用本表
    CONSTRAINT uk_engine_checkpoint_execution_id
        UNIQUE (tenant_id, execution_id, id),

    CONSTRAINT uk_engine_checkpoint_sequence
        UNIQUE (
            tenant_id,
            execution_id,
            checkpoint_sequence
        ),

    CONSTRAINT fk_engine_checkpoint_execution
        FOREIGN KEY (tenant_id, execution_id)
        REFERENCES engine_execution (tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_engine_checkpoint_parent
        FOREIGN KEY (
            tenant_id,
            execution_id,
            parent_checkpoint_id
        )
        REFERENCES engine_checkpoint (
            tenant_id,
            execution_id,
            id
        )
        ON DELETE RESTRICT,

    CONSTRAINT ck_engine_checkpoint_sequence
        CHECK (checkpoint_sequence > 0),

    CONSTRAINT ck_engine_checkpoint_fencing
        CHECK (fencing_token >= 0),

    CONSTRAINT ck_engine_checkpoint_state
        CHECK (jsonb_typeof(state_json) = 'object'),

    CONSTRAINT ck_engine_checkpoint_hash
        CHECK (state_hash ~ '^[0-9a-f]{64}$')
);

CREATE TABLE engine_event (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    execution_id BIGINT NOT NULL,

    event_sequence BIGINT NOT NULL,

    event_type VARCHAR(64) NOT NULL,
    event_schema_version VARCHAR(32) NOT NULL,

    event_payload JSONB NOT NULL,

    occurred_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_engine_event_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_engine_event_sequence
        UNIQUE (
            tenant_id,
            execution_id,
            event_sequence
        ),

    CONSTRAINT fk_engine_event_execution
        FOREIGN KEY (tenant_id, execution_id)
        REFERENCES engine_execution (tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT ck_engine_event_sequence
        CHECK (event_sequence > 0),

    CONSTRAINT ck_engine_event_payload
        CHECK (jsonb_typeof(event_payload) = 'object')
);
