-- ======================================================================
-- Flyway migration: V008__sys_conversation_task.sql
-- 目标库: platform_db
-- 来源: platform_db/ddl/07_sys_conversation_task.sql
-- 表数: 5 — ai_conversation, ai_message, platform_task, platform_run, platform_run_projection
--
-- ⚠️ 本脚本不含 IF NOT EXISTS（DB-013 §6.4：迁移失败必须暴露）。
--   例外：CREATE EXTENSION IF NOT EXISTS 保留（扩展无序号，且可能被 DBA 预装）。
-- ⚠️ Flyway 引擎版本待 M0.1 兼容验证后锁定（DB13-DEC-002）。
--    脚本内容不受引擎版本影响。
-- ======================================================================
CREATE TABLE ai_conversation (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    conversation_code VARCHAR(100) NOT NULL,
    owner_user_id BIGINT NOT NULL,
    application_id BIGINT,

    title VARCHAR(300),
    description VARCHAR(1000),

    status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',

    message_count BIGINT NOT NULL DEFAULT 0,
    last_message_at TIMESTAMPTZ,

    archived_at TIMESTAMPTZ,
    deleted_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_ai_conversation_tenant
        FOREIGN KEY (tenant_id)
        REFERENCES sys_tenant(id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_conversation_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_conversation_code
        UNIQUE (tenant_id, conversation_code),

    CONSTRAINT ck_ai_conversation_status
        CHECK (
            status IN (
                'ACTIVE',
                'ARCHIVED',
                'DELETING',
                'DELETED'
            )
        ),

    CONSTRAINT ck_ai_conversation_message_count
        CHECK (message_count >= 0),

    CONSTRAINT ck_ai_conversation_deleted_at
        CHECK (
            (status = 'DELETED' AND deleted_at IS NOT NULL)
            OR status <> 'DELETED'
        )
);

CREATE INDEX idx_ai_conversation_owner
    ON ai_conversation (
        tenant_id,
        owner_user_id,
        updated_at DESC
    );

CREATE INDEX idx_ai_conversation_status
    ON ai_conversation (
        tenant_id,
        status,
        updated_at DESC
    );

CREATE TABLE ai_message (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    conversation_id BIGINT NOT NULL,
    run_id BIGINT,

    sequence_no BIGINT NOT NULL,

    message_role VARCHAR(32) NOT NULL,
    content_type VARCHAR(32) NOT NULL,
    content_json JSONB NOT NULL,

    status VARCHAR(32) NOT NULL DEFAULT 'ACCEPTED',

    client_message_id VARCHAR(100),
    token_usage_ref VARCHAR(200),

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_ai_message_conversation
        FOREIGN KEY (tenant_id, conversation_id)
        REFERENCES ai_conversation(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_message_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_message_sequence
        UNIQUE (
            tenant_id,
            conversation_id,
            sequence_no
        ),

    CONSTRAINT ck_ai_message_role
        CHECK (
            message_role IN (
                'USER',
                'ASSISTANT',
                'SYSTEM',
                'NOTICE'
            )
        ),

    CONSTRAINT ck_ai_message_content_type
        CHECK (
            content_type IN (
                'TEXT',
                'RICH_TEXT',
                'MULTIMODAL',
                'STRUCTURED'
            )
        ),

    CONSTRAINT ck_ai_message_status
        CHECK (
            status IN (
                'ACCEPTED',
                'PROCESSING',
                'COMPLETED',
                'FAILED',
                'CANCELED'
            )
        ),

    CONSTRAINT ck_ai_message_content_json
        CHECK (jsonb_typeof(content_json) = 'object'),

    CONSTRAINT ck_ai_message_sequence
        CHECK (sequence_no > 0)
);

CREATE UNIQUE INDEX uk_ai_message_client_id
    ON ai_message (
        tenant_id,
        conversation_id,
        client_message_id
    )
    WHERE client_message_id IS NOT NULL;

CREATE INDEX idx_ai_message_conversation
    ON ai_message (
        tenant_id,
        conversation_id,
        sequence_no
    );

CREATE INDEX idx_ai_message_run
    ON ai_message (
        tenant_id,
        run_id
    )
    WHERE run_id IS NOT NULL;

CREATE TABLE platform_task (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    task_code VARCHAR(100) NOT NULL,
    owner_user_id BIGINT NOT NULL,

    conversation_id BIGINT,

    task_type VARCHAR(50) NOT NULL,
    title VARCHAR(300) NOT NULL,
    description VARCHAR(1000),

    status VARCHAR(32) NOT NULL DEFAULT 'PENDING',

    priority SMALLINT NOT NULL DEFAULT 5,
    progress_percent SMALLINT NOT NULL DEFAULT 0,

    result_summary JSONB,

    error_code VARCHAR(100),
    error_message VARCHAR(1000),

    started_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    cancelled_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_platform_task_tenant
        FOREIGN KEY (tenant_id)
        REFERENCES sys_tenant(id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_platform_task_conversation
        FOREIGN KEY (tenant_id, conversation_id)
        REFERENCES ai_conversation(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_platform_task_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_platform_task_code
        UNIQUE (tenant_id, task_code),

    CONSTRAINT ck_platform_task_status
        CHECK (
            status IN (
                'PENDING',
                'QUEUED',
                'RUNNING',
                'WAITING_APPROVAL',
                'WAITING_INPUT',
                'CANCELLING',
                'SUCCESS',
                'FAILED',
                'CANCELED',
                'PARTIAL_SUCCESS'
            )
        ),

    CONSTRAINT ck_platform_task_priority
        CHECK (priority BETWEEN 1 AND 10),

    CONSTRAINT ck_platform_task_progress
        CHECK (progress_percent BETWEEN 0 AND 100),

    CONSTRAINT ck_platform_task_result_summary
        CHECK (
            result_summary IS NULL
            OR jsonb_typeof(result_summary) = 'object'
        )
);

CREATE INDEX idx_platform_task_owner
    ON platform_task (
        tenant_id,
        owner_user_id,
        created_at DESC
    );

CREATE INDEX idx_platform_task_status
    ON platform_task (
        tenant_id,
        status,
        updated_at DESC
    );

CREATE INDEX idx_platform_task_conversation
    ON platform_task (
        tenant_id,
        conversation_id
    )
    WHERE conversation_id IS NOT NULL;

CREATE TABLE platform_run (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    run_code VARCHAR(100) NOT NULL,

    task_id BIGINT,
    conversation_id BIGINT,
    trigger_message_id BIGINT,

    owner_user_id BIGINT NOT NULL,

    run_type VARCHAR(32) NOT NULL,
    target_id BIGINT NOT NULL,
    target_version_id BIGINT NOT NULL,

    manifest_id VARCHAR(100) NOT NULL,
    manifest_hash CHAR(64) NOT NULL,

    request_id VARCHAR(100) NOT NULL,
    runtime_request_id VARCHAR(100),

    deadline_at TIMESTAMPTZ NOT NULL,

    cancel_requested_at TIMESTAMPTZ,
    resume_requested_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_platform_run_tenant
        FOREIGN KEY (tenant_id)
        REFERENCES sys_tenant(id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_platform_run_task
        FOREIGN KEY (tenant_id, task_id)
        REFERENCES platform_run(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_platform_run_conversation
        FOREIGN KEY (tenant_id, conversation_id)
        REFERENCES ai_conversation(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_platform_run_trigger_message
        FOREIGN KEY (tenant_id, trigger_message_id)
        REFERENCES ai_message(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_platform_run_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_platform_run_code
        UNIQUE (tenant_id, run_code),

    CONSTRAINT uk_platform_run_request
        UNIQUE (tenant_id, request_id),

    CONSTRAINT ck_platform_run_type
        CHECK (
            run_type IN (
                'AGENT',
                'WORKFLOW'
            )
        ),

    CONSTRAINT ck_platform_run_manifest_hash
        CHECK (
            manifest_hash ~ '^[0-9a-f]{64}$'
        ),

    CONSTRAINT ck_platform_run_target
        CHECK (
            target_id > 0
            AND target_version_id > 0
        )
);

CREATE INDEX idx_platform_run_task
    ON platform_run (
        tenant_id,
        task_id,
        created_at DESC
    )
    WHERE task_id IS NOT NULL;

CREATE INDEX idx_platform_run_conversation
    ON platform_run (
        tenant_id,
        conversation_id,
        created_at DESC
    )
    WHERE conversation_id IS NOT NULL;

CREATE INDEX idx_platform_run_owner
    ON platform_run (
        tenant_id,
        owner_user_id,
        created_at DESC
    );

CREATE INDEX idx_platform_run_target
    ON platform_run (
        tenant_id,
        run_type,
        target_id,
        target_version_id
    );

CREATE TABLE platform_run_projection (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    run_id BIGINT NOT NULL,

    status VARCHAR(32) NOT NULL DEFAULT 'CREATED',

    progress_percent SMALLINT,
    current_stage VARCHAR(100),
    status_message VARCHAR(1000),

    last_event_id VARCHAR(100),
    last_event_sequence BIGINT,

    source_updated_at TIMESTAMPTZ,
    projected_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_platform_run_projection_projection_run
        FOREIGN KEY (tenant_id, run_id)
        REFERENCES platform_run_projection(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_platform_run_projection_projection_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_platform_run_projection_projection_run
        UNIQUE (tenant_id, run_id),

    CONSTRAINT ck_platform_run_projection_projection_status
        CHECK (
            status IN (
                'CREATED',
                'QUEUED',
                'ACCEPTED',
                'RUNNING',
                'WAITING_APPROVAL',
                'WAITING_INPUT',
                'PAUSED',
                'CANCELLING',
                'SUCCESS',
                'FAILED',
                'CANCELED',
                'TIMED_OUT',
                'UNKNOWN'
            )
        ),

    CONSTRAINT ck_platform_run_projection_projection_progress
        CHECK (
            progress_percent IS NULL
            OR progress_percent BETWEEN 0 AND 100
        )
);

CREATE INDEX idx_platform_run_projection_projection_status
    ON platform_run_projection (
        tenant_id,
        status,
        projected_at DESC
    );
