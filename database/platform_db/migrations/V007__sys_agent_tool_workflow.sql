-- ======================================================================
-- Flyway migration: V007__sys_agent_tool_workflow.sql
-- 目标库: platform_db
-- 来源: platform_db/ddl/06_sys_agent_tool_workflow.sql
-- 表数: 10 — ai_agent_config, ai_agent_version, ai_tool_config, ai_tool_version, ai_agent_tool, ai_workflow_config, ai_workflow_version, ai_workflow_node, ai_workflow_edge, ai_agent_knowledge
--
-- ⚠️ 本脚本不含 IF NOT EXISTS（DB-013 §6.4：迁移失败必须暴露）。
--   例外：CREATE EXTENSION IF NOT EXISTS 保留（扩展无序号，且可能被 DBA 预装）。
-- ⚠️ Flyway 引擎版本待 M0.1 兼容验证后锁定（DB13-DEC-002）。
--    脚本内容不受引擎版本影响。
-- ======================================================================
CREATE TABLE ai_agent_config (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    code VARCHAR(100) NOT NULL,
    name VARCHAR(200) NOT NULL,
    description VARCHAR(1000),

    agent_type VARCHAR(50) NOT NULL,

    published_version_id BIGINT,

    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_ai_agent_config_tenant
        FOREIGN KEY (tenant_id)
        REFERENCES sys_tenant(id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_agent_config_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_agent_config_code
        UNIQUE (tenant_id, code),

    CONSTRAINT ck_ai_agent_config_status
        CHECK (
            status IN (
                'DRAFT',
                'PUBLISHED',
                'DISABLED',
                'DELETING',
                'DELETED'
            )
        )
);

CREATE TABLE ai_agent_version (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    agent_id BIGINT NOT NULL,

    version INTEGER NOT NULL,
    version_label VARCHAR(100),

    definition_json JSONB NOT NULL,
    definition_hash CHAR(64) NOT NULL,
    schema_version VARCHAR(50) NOT NULL,
    dependency_hash CHAR(64) NOT NULL,

    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',
    published_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_ai_agent_version_agent
        FOREIGN KEY (tenant_id, agent_id)
        REFERENCES ai_agent_config(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_agent_version_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_agent_version_number
        UNIQUE (tenant_id, agent_id, version),

    CONSTRAINT uk_ai_agent_version_owner
        UNIQUE (tenant_id, agent_id, id),

    CONSTRAINT ck_ai_agent_version_positive
        CHECK (version > 0),

    CONSTRAINT ck_ai_agent_version_status
        CHECK (
            status IN (
                'DRAFT',
                'VALIDATING',
                'VALIDATED',
                'PUBLISHED',
                'REVOKED',
                'FAILED'
            )
        ),

    CONSTRAINT ck_ai_agent_version_json
        CHECK (jsonb_typeof(definition_json) = 'object'),

    CONSTRAINT ck_ai_agent_version_hash
        CHECK (
            definition_hash ~ '^[0-9a-f]{64}$'
            AND dependency_hash ~ '^[0-9a-f]{64}$'
        )
);

CREATE TABLE ai_tool_config (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    code VARCHAR(100) NOT NULL,
    name VARCHAR(200) NOT NULL,
    description VARCHAR(1000),

    tool_type VARCHAR(50) NOT NULL,
    ownership_type VARCHAR(32) NOT NULL,

    published_version_id BIGINT,

    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_ai_tool_config_tenant
        FOREIGN KEY (tenant_id)
        REFERENCES sys_tenant(id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_tool_config_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_tool_config_code
        UNIQUE (tenant_id, code),

    CONSTRAINT ck_ai_tool_config_ownership
        CHECK (
            ownership_type IN ('PLATFORM', 'TENANT')
        ),

    CONSTRAINT ck_ai_tool_config_status
        CHECK (
            status IN (
                'DRAFT',
                'PUBLISHED',
                'DISABLED',
                'DELETING',
                'DELETED'
            )
        )
);

CREATE TABLE ai_tool_version (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    tool_id BIGINT NOT NULL,

    version INTEGER NOT NULL,
    version_label VARCHAR(100),

    input_schema JSONB NOT NULL,
    output_schema JSONB NOT NULL,
    execution_config JSONB NOT NULL,
    security_policy JSONB NOT NULL,

    risk_level VARCHAR(32) NOT NULL,

    definition_hash CHAR(64) NOT NULL,
    schema_version VARCHAR(50) NOT NULL,

    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',
    published_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_ai_tool_version_tool
        FOREIGN KEY (tenant_id, tool_id)
        REFERENCES ai_tool_config(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_tool_version_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_tool_version_number
        UNIQUE (tenant_id, tool_id, version),

    CONSTRAINT uk_ai_tool_version_owner
        UNIQUE (tenant_id, tool_id, id),

    CONSTRAINT ck_ai_tool_version_positive
        CHECK (version > 0),

    CONSTRAINT ck_ai_tool_version_risk
        CHECK (
            risk_level IN (
                'LOW',
                'MEDIUM',
                'HIGH',
                'CRITICAL'
            )
        ),

    CONSTRAINT ck_ai_tool_version_status
        CHECK (
            status IN (
                'DRAFT',
                'VALIDATING',
                'VALIDATED',
                'PUBLISHED',
                'REVOKED',
                'FAILED'
            )
        ),

    CONSTRAINT ck_ai_tool_version_schema
        CHECK (
            jsonb_typeof(input_schema) = 'object'
            AND jsonb_typeof(output_schema) = 'object'
            AND jsonb_typeof(execution_config) = 'object'
            AND jsonb_typeof(security_policy) = 'object'
        ),

    CONSTRAINT ck_ai_tool_version_hash
        CHECK (definition_hash ~ '^[0-9a-f]{64}$')
);

CREATE TABLE ai_agent_tool (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    agent_id BIGINT NOT NULL,
    agent_version_id BIGINT NOT NULL,

    tool_id BIGINT NOT NULL,
    tool_version_id BIGINT NOT NULL,

    binding_code VARCHAR(100) NOT NULL,
    binding_config JSONB,

    enabled BOOLEAN NOT NULL DEFAULT TRUE,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_agent_tool_agent_version
        FOREIGN KEY (
            tenant_id,
            agent_id,
            agent_version_id
        )
        REFERENCES ai_agent_version (
            tenant_id,
            agent_id,
            id
        )
        ON DELETE RESTRICT,

    CONSTRAINT fk_agent_tool_tool_version
        FOREIGN KEY (
            tenant_id,
            tool_id,
            tool_version_id
        )
        REFERENCES ai_tool_version (
            tenant_id,
            tool_id,
            id
        )
        ON DELETE RESTRICT,

    CONSTRAINT uk_agent_tool_binding_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_agent_tool_binding_code
        UNIQUE (
            tenant_id,
            agent_version_id,
            binding_code
        ),

    CONSTRAINT ck_agent_tool_binding_config
        CHECK (
            binding_config IS NULL
            OR jsonb_typeof(binding_config) = 'object'
        )
);

CREATE INDEX idx_agent_tool_binding_tool
    ON ai_agent_tool (
        tenant_id,
        tool_id,
        tool_version_id
    );

CREATE TABLE ai_workflow_config (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    code VARCHAR(100) NOT NULL,
    name VARCHAR(200) NOT NULL,
    description VARCHAR(1000),

    workflow_type VARCHAR(50) NOT NULL,

    published_version_id BIGINT,

    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_ai_workflow_config_tenant
        FOREIGN KEY (tenant_id)
        REFERENCES sys_tenant(id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_workflow_config_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_workflow_config_code
        UNIQUE (tenant_id, code),

    CONSTRAINT ck_ai_workflow_config_status
        CHECK (
            status IN (
                'DRAFT',
                'PUBLISHED',
                'DISABLED',
                'DELETING',
                'DELETED'
            )
        )
);

CREATE TABLE ai_workflow_version (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    workflow_id BIGINT NOT NULL,

    version INTEGER NOT NULL,
    version_label VARCHAR(100),

    definition_json JSONB NOT NULL,
    definition_hash CHAR(64) NOT NULL,
    schema_version VARCHAR(50) NOT NULL,
    dependency_hash CHAR(64) NOT NULL,

    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',
    published_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_ai_workflow_version_workflow
        FOREIGN KEY (tenant_id, workflow_id)
        REFERENCES ai_workflow_config(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_workflow_version_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_workflow_version_number
        UNIQUE (tenant_id, workflow_id, version),

    CONSTRAINT uk_ai_workflow_version_owner
        UNIQUE (tenant_id, workflow_id, id),

    CONSTRAINT ck_ai_workflow_version_positive
        CHECK (version > 0),

    CONSTRAINT ck_ai_workflow_version_status
        CHECK (
            status IN (
                'DRAFT',
                'VALIDATING',
                'VALIDATED',
                'PUBLISHED',
                'REVOKED',
                'FAILED'
            )
        ),

    CONSTRAINT ck_ai_workflow_version_json
        CHECK (jsonb_typeof(definition_json) = 'object'),

    CONSTRAINT ck_ai_workflow_version_hash
        CHECK (
            definition_hash ~ '^[0-9a-f]{64}$'
            AND dependency_hash ~ '^[0-9a-f]{64}$'
        )
);

CREATE TABLE ai_workflow_node (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    workflow_id BIGINT NOT NULL,
    workflow_version_id BIGINT NOT NULL,

    node_code VARCHAR(100) NOT NULL,
    node_type VARCHAR(50) NOT NULL,
    name VARCHAR(200) NOT NULL,

    position_json JSONB,
    config_json JSONB NOT NULL,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_ai_workflow_node_version
        FOREIGN KEY (
            tenant_id,
            workflow_id,
            workflow_version_id
        )
        REFERENCES ai_workflow_version (
            tenant_id,
            workflow_id,
            id
        )
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_workflow_node_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_workflow_node_code
        UNIQUE (
            tenant_id,
            workflow_version_id,
            node_code
        ),

    CONSTRAINT uk_ai_workflow_node_owner
        UNIQUE (
            tenant_id,
            workflow_version_id,
            id
        ),

    CONSTRAINT ck_ai_workflow_node_config
        CHECK (jsonb_typeof(config_json) = 'object'),

    CONSTRAINT ck_ai_workflow_node_position
        CHECK (
            position_json IS NULL
            OR jsonb_typeof(position_json) = 'object'
        )
);

CREATE INDEX idx_ai_workflow_node_version
    ON ai_workflow_node (
        tenant_id,
        workflow_version_id
    );

CREATE TABLE ai_workflow_edge (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    workflow_id BIGINT NOT NULL,
    workflow_version_id BIGINT NOT NULL,

    source_node_id BIGINT NOT NULL,
    target_node_id BIGINT NOT NULL,

    edge_code VARCHAR(100) NOT NULL,
    condition_json JSONB,
    priority INTEGER,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_ai_workflow_edge_source
        FOREIGN KEY (
            tenant_id,
            workflow_version_id,
            source_node_id
        )
        REFERENCES ai_workflow_node (
            tenant_id,
            workflow_version_id,
            id
        )
        ON DELETE RESTRICT,

    CONSTRAINT fk_ai_workflow_edge_target
        FOREIGN KEY (
            tenant_id,
            workflow_version_id,
            target_node_id
        )
        REFERENCES ai_workflow_node (
            tenant_id,
            workflow_version_id,
            id
        )
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_workflow_edge_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_workflow_edge_code
        UNIQUE (
            tenant_id,
            workflow_version_id,
            edge_code
        ),

    CONSTRAINT ck_ai_workflow_edge_not_self
        CHECK (source_node_id <> target_node_id),

    CONSTRAINT ck_ai_workflow_edge_condition
        CHECK (
            condition_json IS NULL
            OR jsonb_typeof(condition_json) = 'object'
        )
);

CREATE INDEX idx_ai_workflow_edge_source
    ON ai_workflow_edge (
        tenant_id,
        workflow_version_id,
        source_node_id
    );

CREATE INDEX idx_ai_workflow_edge_target
    ON ai_workflow_edge (
        tenant_id,
        workflow_version_id,
        target_node_id
    );

CREATE TABLE ai_agent_knowledge (
    id                BIGSERIAL    PRIMARY KEY,
    tenant_id         BIGINT       NOT NULL,
    agent_version_id  BIGINT       NOT NULL,
    kb_id             BIGINT       NOT NULL,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    row_version       BIGINT       NOT NULL DEFAULT 0,

    CONSTRAINT uk_ai_agent_knowledge_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uk_ai_agent_knowledge_binding UNIQUE (tenant_id, agent_version_id, kb_id),
    CONSTRAINT fk_ai_agent_knowledge_tenant FOREIGN KEY (tenant_id)
        REFERENCES sys_tenant (id),
    CONSTRAINT fk_ai_agent_knowledge_agent_version FOREIGN KEY (tenant_id, agent_version_id)
        REFERENCES ai_agent_version (tenant_id, id),
    CONSTRAINT fk_ai_agent_knowledge_kb FOREIGN KEY (tenant_id, kb_id)
        REFERENCES ai_knowledge_base (tenant_id, id)
);

CREATE INDEX ix_ai_agent_knowledge_kb ON ai_agent_knowledge (tenant_id, kb_id);
