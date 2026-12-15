-- ======================================================================
-- Flyway migration: V003__engine_result.sql
-- 目标库: ai_engine_db
-- 来源: ai_engine_db/ddl/02_engine_result.sql
-- 表数: 6 — agent_execution, tool_execution, workflow_execution, workflow_node_execution, agent_execution_step, evaluation_result
--
-- ⚠️ 本脚本不含 IF NOT EXISTS（DB-013 §6.4：迁移失败必须暴露）。
--   例外：CREATE EXTENSION IF NOT EXISTS 保留（扩展无序号，且可能被 DBA 预装）。
-- ⚠️ Flyway 引擎版本待 M0.1 兼容验证后锁定（DB13-DEC-002）。
--    脚本内容不受引擎版本影响。
-- ======================================================================
CREATE TABLE agent_execution (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    execution_id BIGINT NOT NULL,

    agent_id BIGINT NOT NULL,
    agent_version_id BIGINT NOT NULL,
    agent_version_hash VARCHAR(64) NOT NULL,

    iteration_count INTEGER NOT NULL DEFAULT 0,
    tool_call_count INTEGER NOT NULL DEFAULT 0,

    max_iterations INTEGER NOT NULL,
    max_tool_calls INTEGER NOT NULL,

    token_budget BIGINT NOT NULL,
    tokens_consumed BIGINT NOT NULL DEFAULT 0,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_agent_execution_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_agent_execution_execution
        UNIQUE (tenant_id, execution_id),

    CONSTRAINT fk_agent_execution_execution
        FOREIGN KEY (tenant_id, execution_id)
        REFERENCES engine_execution (tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT ck_agent_execution_iteration
        CHECK (
            iteration_count >= 0
            AND max_iterations > 0
            AND iteration_count <= max_iterations
        ),

    CONSTRAINT ck_agent_execution_tool_count
        CHECK (
            tool_call_count >= 0
            AND max_tool_calls > 0
            AND tool_call_count <= max_tool_calls
        ),

    CONSTRAINT ck_agent_execution_token_budget
        CHECK (
            token_budget > 0
            AND tokens_consumed >= 0
        ),

    CONSTRAINT ck_agent_execution_version_hash
        CHECK (agent_version_hash ~ '^[0-9a-f]{64}$')
);

CREATE TABLE tool_execution (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    execution_id BIGINT NOT NULL,
    step_id BIGINT,

    tool_id BIGINT NOT NULL,
    tool_version_id BIGINT NOT NULL,

    logical_call_id VARCHAR(128) NOT NULL,

    business_idempotency_key VARCHAR(256),

    args_hash VARCHAR(64) NOT NULL,

    tool_status VARCHAR(24) NOT NULL DEFAULT 'CREATED',

    effect_type VARCHAR(24) NOT NULL,

    external_request_id VARCHAR(256),

    result_ref JSONB,

    verification_status VARCHAR(24) NOT NULL DEFAULT 'NOT_REQUIRED',

    error_code VARCHAR(96),
    error_summary VARCHAR(512),

    started_at TIMESTAMPTZ,
    finished_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT uk_tool_execution_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_tool_execution_logical_call
        UNIQUE (
            tenant_id,
            execution_id,
            logical_call_id
        ),

    CONSTRAINT fk_tool_execution_execution
        FOREIGN KEY (tenant_id, execution_id)
        REFERENCES engine_execution (tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_tool_execution_step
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

    CONSTRAINT ck_tool_execution_status
        CHECK (
            tool_status IN (
                'CREATED',
                'RUNNING',
                'WAITING_APPROVAL',
                'SUCCESS',
                'FAILED',
                'UNKNOWN',
                'CANCELED'
            )
        ),

    CONSTRAINT ck_tool_execution_effect
        CHECK (
            effect_type IN (
                'READ',
                'WRITE',
                'APPROVAL_REQUIRED'
            )
        ),

    CONSTRAINT ck_tool_execution_verification
        CHECK (
            verification_status IN (
                'NOT_REQUIRED',
                'PENDING',
                'CONFIRMED_SUCCESS',
                'CONFIRMED_NOT_EXECUTED',
                'UNKNOWN'
            )
        ),

    CONSTRAINT ck_tool_execution_args_hash
        CHECK (args_hash ~ '^[0-9a-f]{64}$')
);

CREATE TABLE workflow_execution (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    execution_id BIGINT NOT NULL,

    workflow_id BIGINT NOT NULL,
    workflow_version_id BIGINT NOT NULL,

    definition_hash VARCHAR(64) NOT NULL,

    current_node_id VARCHAR(128),

    completed_node_count INTEGER NOT NULL DEFAULT 0,
    failed_node_count INTEGER NOT NULL DEFAULT 0,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_workflow_execution_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_workflow_execution_execution
        UNIQUE (tenant_id, execution_id),

    CONSTRAINT fk_workflow_execution_execution
        FOREIGN KEY (tenant_id, execution_id)
        REFERENCES engine_execution (tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT ck_workflow_execution_hash
        CHECK (definition_hash ~ '^[0-9a-f]{64}$'),

    CONSTRAINT ck_workflow_execution_counts
        CHECK (
            completed_node_count >= 0
            AND failed_node_count >= 0
        )
);

CREATE TABLE workflow_node_execution (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    workflow_execution_id BIGINT NOT NULL,
    execution_id BIGINT NOT NULL,
    step_id BIGINT NOT NULL,

    node_id VARCHAR(128) NOT NULL,

    node_sequence BIGINT NOT NULL,

    branch_id VARCHAR(128),

    node_status VARCHAR(24) NOT NULL DEFAULT 'PENDING',

    input_ref JSONB,
    output_ref JSONB,

    started_at TIMESTAMPTZ,
    finished_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_workflow_node_execution_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_workflow_node_execution_sequence
        UNIQUE (
            tenant_id,
            workflow_execution_id,
            node_sequence
        ),

    CONSTRAINT fk_workflow_node_execution_workflow
        FOREIGN KEY (
            tenant_id,
            workflow_execution_id
        )
        REFERENCES workflow_execution (tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_workflow_node_execution_step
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

    CONSTRAINT ck_workflow_node_execution_status
        CHECK (
            node_status IN (
                'PENDING',
                'RUNNING',
                'WAITING',
                'SUCCESS',
                'FAILED',
                'CANCELED',
                'SKIPPED',
                'UNKNOWN'
            )
        ),

    CONSTRAINT ck_workflow_node_execution_sequence
        CHECK (node_sequence > 0)
);

CREATE TABLE agent_execution_step (
    id                 BIGSERIAL    PRIMARY KEY,
    tenant_id          BIGINT       NOT NULL,
    agent_execution_id BIGINT       NOT NULL,
    step_id            VARCHAR(64)  NOT NULL,
    model_call_id      VARCHAR(100),
    tool_execution_id  BIGINT,
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at         TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    row_version        BIGINT       NOT NULL DEFAULT 0,

    CONSTRAINT uk_agent_execution_step_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uk_agent_execution_step_step UNIQUE (tenant_id, agent_execution_id, step_id),
    CONSTRAINT fk_agent_execution_step_exec FOREIGN KEY (tenant_id, agent_execution_id)
        REFERENCES agent_execution (tenant_id, id),
    CONSTRAINT fk_agent_execution_step_tool FOREIGN KEY (tenant_id, tool_execution_id)
        REFERENCES tool_execution (tenant_id, id)
);

CREATE INDEX ix_agent_execution_step_tool ON agent_execution_step (tenant_id, tool_execution_id);

CREATE TABLE evaluation_result (
    id              BIGSERIAL     PRIMARY KEY,
    tenant_id       BIGINT        NOT NULL,
    execution_id    BIGINT        NOT NULL,
    platform_job_id BIGINT        NOT NULL,
    case_id         VARCHAR(100)  NOT NULL,
    metric          VARCHAR(64)   NOT NULL,
    metric_version  VARCHAR(32)   NOT NULL,
    value           NUMERIC(20,8),
    output_ref      VARCHAR(500),
    created_at      TIMESTAMPTZ   NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_evaluation_result_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uk_evaluation_result_case_metric
        UNIQUE (tenant_id, platform_job_id, case_id, metric, metric_version),
    CONSTRAINT fk_evaluation_result_exec FOREIGN KEY (tenant_id, execution_id)
        REFERENCES engine_execution (tenant_id, id)
);

CREATE INDEX ix_evaluation_result_job ON evaluation_result (tenant_id, platform_job_id);
CREATE INDEX ix_evaluation_result_metric ON evaluation_result (tenant_id, metric, metric_version);
