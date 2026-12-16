-- ======================================================================
-- platform_db / 09_sys_integration.sql
-- 集成与企业连接（DB-014）
-- 表数: 8 — api_client, api_client_credential, api_permission_scope, integration_connection, integration_connection_version, mcp_server_connection, mcp_discovered_tool, external_call_record
--
-- 权威源：本文件。DB 文档中的 DDL 为参考实现，须与本文件逐字一致（DB-013 §9 C3）。
-- 生成：2026-12-15 自 docs/06-数据库设计/DB-001~016
-- ======================================================================

CREATE TABLE IF NOT EXISTS api_client (
    id              BIGSERIAL    PRIMARY KEY,
    tenant_id       BIGINT       NOT NULL,
    client_code     VARCHAR(100) NOT NULL,
    name            VARCHAR(300) NOT NULL,
    owner_user_id   BIGINT       NOT NULL,
    status          VARCHAR(32)  NOT NULL DEFAULT 'ACTIVE',
    description     VARCHAR(1000),
    disabled_at     TIMESTAMPTZ,
    disabled_reason VARCHAR(500),
    created_by      BIGINT       NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    row_version     BIGINT       NOT NULL DEFAULT 0,

    CONSTRAINT uk_api_client_tenant_id   UNIQUE (tenant_id, id),
    CONSTRAINT uk_api_client_code        UNIQUE (tenant_id, client_code),
    CONSTRAINT fk_api_client_tenant      FOREIGN KEY (tenant_id) REFERENCES sys_tenant (id),
    CONSTRAINT fk_api_client_owner       FOREIGN KEY (tenant_id, owner_user_id)
        REFERENCES sys_tenant_member (tenant_id, user_id),
    CONSTRAINT ck_api_client_status      CHECK (status IN ('ACTIVE','DISABLED','DELETED')),
    CONSTRAINT ck_api_client_disabled    CHECK (
        status <> 'DISABLED' OR (disabled_at IS NOT NULL AND disabled_reason IS NOT NULL))
);

CREATE INDEX ix_api_client_status ON api_client (tenant_id, status);

-- 4.2 集成凭据

CREATE TABLE IF NOT EXISTS api_client_credential (
    id              BIGSERIAL    PRIMARY KEY,
    tenant_id       BIGINT       NOT NULL,
    api_client_id   BIGINT       NOT NULL,
    credential_type VARCHAR(32)  NOT NULL,
    key_prefix      VARCHAR(16)  NOT NULL,
    secret_hash     VARCHAR(256) NOT NULL,
    status          VARCHAR(32)  NOT NULL DEFAULT 'ACTIVE',
    expires_at      TIMESTAMPTZ  NOT NULL,
    rotated_from_id BIGINT,
    last_used_at    TIMESTAMPTZ,
    created_by      BIGINT       NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    row_version     BIGINT       NOT NULL DEFAULT 0,

    CONSTRAINT uk_api_client_cred_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uk_api_client_cred_prefix    UNIQUE (tenant_id, key_prefix),
    CONSTRAINT fk_api_client_cred_client    FOREIGN KEY (tenant_id, api_client_id)
        REFERENCES api_client (tenant_id, id),
    CONSTRAINT fk_api_client_cred_rotated   FOREIGN KEY (tenant_id, rotated_from_id)
        REFERENCES api_client_credential (tenant_id, id),
    CONSTRAINT ck_api_client_cred_type      CHECK (credential_type IN ('API_KEY','CLIENT_SECRET')),
    CONSTRAINT ck_api_client_cred_status    CHECK (status IN ('ACTIVE','ROTATING','REVOKED','EXPIRED'))
);

CREATE INDEX ix_api_client_cred_client ON api_client_credential (tenant_id, api_client_id, status);
-- 过期清理扫描
CREATE INDEX ix_api_client_cred_expiry ON api_client_credential (expires_at)
    WHERE status IN ('ACTIVE','ROTATING');

-- 4.3 权限映射（非授权引擎）

CREATE TABLE IF NOT EXISTS api_permission_scope (
    id            BIGSERIAL    PRIMARY KEY,
    tenant_id     BIGINT       NOT NULL,
    api_client_id BIGINT       NOT NULL,
    resource_type VARCHAR(64)  NOT NULL,
    resource_id   BIGINT,
    action        VARCHAR(128) NOT NULL,
    acl_id        BIGINT,
    status        VARCHAR(32)  NOT NULL DEFAULT 'ACTIVE',
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    row_version   BIGINT       NOT NULL DEFAULT 0,

    CONSTRAINT uk_api_permission_scope_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uk_api_permission_scope_unique
        UNIQUE (tenant_id, api_client_id, resource_type, resource_id, action),
    CONSTRAINT fk_api_permission_scope_client FOREIGN KEY (tenant_id, api_client_id)
        REFERENCES api_client (tenant_id, id),
    CONSTRAINT fk_api_permission_scope_acl FOREIGN KEY (tenant_id, acl_id)
        REFERENCES sys_resource_acl (tenant_id, id),
    CONSTRAINT ck_api_permission_scope_status CHECK (status IN ('ACTIVE','REVOKED'))
);

CREATE INDEX ix_api_permission_scope_client ON api_permission_scope (tenant_id, api_client_id, status);

-- 4.4 集成连接

CREATE TABLE IF NOT EXISTS integration_connection (
    id                BIGSERIAL    PRIMARY KEY,
    tenant_id         BIGINT       NOT NULL,
    code              VARCHAR(100) NOT NULL,
    name              VARCHAR(300) NOT NULL,
    connection_type   VARCHAR(32)  NOT NULL,
    active_version_id BIGINT,
    status            VARCHAR(32)  NOT NULL DEFAULT 'DRAFT',
    review_status     VARCHAR(32)  NOT NULL DEFAULT 'PENDING',
    health_status     VARCHAR(32)  NOT NULL DEFAULT 'UNKNOWN',
    created_by        BIGINT       NOT NULL,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    row_version       BIGINT       NOT NULL DEFAULT 0,

    CONSTRAINT uk_integration_connection_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uk_integration_connection_code      UNIQUE (tenant_id, code),
    CONSTRAINT fk_integration_connection_tenant    FOREIGN KEY (tenant_id) REFERENCES sys_tenant (id),
    CONSTRAINT ck_integration_connection_type      CHECK (connection_type IN ('HTTP','PROVIDER','MCP')),
    CONSTRAINT ck_integration_connection_status    CHECK (status IN
        ('DRAFT','PENDING_REVIEW','APPROVED','ACTIVE','REJECTED','DISABLED','DELETED')),
    CONSTRAINT ck_integration_connection_health    CHECK (health_status IN
        ('HEALTHY','DEGRADED','UNHEALTHY','UNKNOWN'))
);

CREATE INDEX ix_integration_connection_status ON integration_connection (tenant_id, status);

-- 4.5 连接版本（不可变）

CREATE TABLE IF NOT EXISTS integration_connection_version (
    id               BIGSERIAL    PRIMARY KEY,
    tenant_id        BIGINT       NOT NULL,
    connection_id    BIGINT       NOT NULL,
    version          INT          NOT NULL,
    base_url         VARCHAR(500) NOT NULL,
    protocol         VARCHAR(32)  NOT NULL DEFAULT 'HTTPS',
    path_template    VARCHAR(500),
    auth_type        VARCHAR(32)  NOT NULL DEFAULT 'NONE',
    auth_secret_ref  VARCHAR(200),
    timeout_ms       INT          NOT NULL DEFAULT 30000,
    max_retries      SMALLINT     NOT NULL DEFAULT 2,
    egress_policy    JSONB,
    definition_hash  CHAR(64)     NOT NULL,
    created_by       BIGINT       NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_integration_conn_ver_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uk_integration_conn_ver_version   UNIQUE (tenant_id, connection_id, version),
    CONSTRAINT fk_integration_conn_ver_conn      FOREIGN KEY (tenant_id, connection_id)
        REFERENCES integration_connection (tenant_id, id),
    CONSTRAINT ck_integration_conn_ver_protocol  CHECK (protocol IN ('HTTPS')),
    CONSTRAINT ck_integration_conn_ver_auth      CHECK (auth_type IN ('NONE','API_KEY','OAUTH2','MTLS')),
    CONSTRAINT ck_integration_conn_ver_timeout   CHECK (timeout_ms > 0 AND timeout_ms <= 300000),
    CONSTRAINT ck_integration_conn_ver_retries   CHECK (max_retries >= 0 AND max_retries <= 5),

    CONSTRAINT ck_integration_conn_ver_def_hex
        CHECK (definition_hash ~ '^[0-9a-f]{64}$')
);

-- 4.6 MCP 连接

CREATE TABLE IF NOT EXISTS mcp_server_connection (
    id               BIGSERIAL    PRIMARY KEY,
    tenant_id        BIGINT       NOT NULL,
    code             VARCHAR(100) NOT NULL,
    name             VARCHAR(300) NOT NULL,
    endpoint         VARCHAR(500) NOT NULL,
    transport        VARCHAR(32)  NOT NULL,
    protocol_version VARCHAR(32),
    auth_secret_ref  VARCHAR(200),
    review_status    VARCHAR(32)  NOT NULL DEFAULT 'PENDING',
    status           VARCHAR(32)  NOT NULL DEFAULT 'DRAFT',
    health_status    VARCHAR(32)  NOT NULL DEFAULT 'UNKNOWN',
    last_probe_at    TIMESTAMPTZ,
    created_by       BIGINT       NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    row_version      BIGINT       NOT NULL DEFAULT 0,

    CONSTRAINT uk_mcp_server_connection_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uk_mcp_server_connection_code      UNIQUE (tenant_id, code),
    CONSTRAINT fk_mcp_server_connection_tenant    FOREIGN KEY (tenant_id) REFERENCES sys_tenant (id),
    CONSTRAINT ck_mcp_server_connection_transport CHECK (transport IN
        ('STDIO','SSE','STREAMABLE_HTTP')),
    CONSTRAINT ck_mcp_server_connection_status    CHECK (status IN
        ('DRAFT','PENDING_REVIEW','APPROVED','ACTIVE','REJECTED','DISABLED','DELETED')),
    CONSTRAINT ck_mcp_server_connection_health    CHECK (health_status IN
        ('HEALTHY','DEGRADED','UNHEALTHY','UNKNOWN'))
);

-- 4.7 MCP 发现结果（待审核数据）

CREATE TABLE IF NOT EXISTS mcp_discovered_tool (
    id                       BIGSERIAL     PRIMARY KEY,
    tenant_id                BIGINT        NOT NULL,
    mcp_server_connection_id BIGINT        NOT NULL,
    tool_name                VARCHAR(200)  NOT NULL,
    tool_description         VARCHAR(2000),
    input_schema             JSONB,
    output_schema            JSONB,
    schema_hash              CHAR(64),
    review_status            VARCHAR(32)   NOT NULL DEFAULT 'PENDING',
    reviewed_by              BIGINT,
    reviewed_at              TIMESTAMPTZ,
    promoted_tool_version_id BIGINT,
    first_seen_at            TIMESTAMPTZ   NOT NULL DEFAULT NOW(),
    last_seen_at             TIMESTAMPTZ   NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_mcp_discovered_tool_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uk_mcp_discovered_tool_unique    UNIQUE (tenant_id, mcp_server_connection_id, tool_name),
    CONSTRAINT fk_mcp_discovered_tool_conn      FOREIGN KEY (tenant_id, mcp_server_connection_id)
        REFERENCES mcp_server_connection (tenant_id, id),
    CONSTRAINT fk_mcp_discovered_tool_promoted  FOREIGN KEY (tenant_id, promoted_tool_version_id)
        REFERENCES ai_tool_version (tenant_id, id),
    CONSTRAINT ck_mcp_discovered_tool_review    CHECK (review_status IN
        ('PENDING','APPROVED','REJECTED')),
    CONSTRAINT ck_mcp_discovered_tool_promote   CHECK (
        review_status <> 'APPROVED' OR promoted_tool_version_id IS NOT NULL
        OR reviewed_at IS NOT NULL),

    CONSTRAINT ck_mcp_discovered_tool_schema_hex
        CHECK (schema_hash ~ '^[0-9a-f]{64}$')
);

CREATE INDEX ix_mcp_discovered_tool_review ON mcp_discovered_tool (tenant_id, review_status);

-- 4.8 外部调用记录

CREATE TABLE IF NOT EXISTS external_call_record (
    id                       BIGSERIAL    PRIMARY KEY,
    tenant_id                BIGINT       NOT NULL,
    api_client_id            BIGINT,
    connection_version_id    BIGINT,
    mcp_server_connection_id BIGINT,
    call_type                VARCHAR(32)  NOT NULL,
    target_host              VARCHAR(300) NOT NULL,
    request_hash             CHAR(64)     NOT NULL,
    http_status              SMALLINT,
    result_status            VARCHAR(32)  NOT NULL,
    error_code               VARCHAR(100),
    duration_ms              INT,
    run_id                   BIGINT,
    trace_id                 VARCHAR(64),
    occurred_at              TIMESTAMPTZ  NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_external_call_record_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT fk_external_call_record_client    FOREIGN KEY (tenant_id, api_client_id)
        REFERENCES api_client (tenant_id, id),
    CONSTRAINT fk_external_call_record_conn_ver  FOREIGN KEY (tenant_id, connection_version_id)
        REFERENCES integration_connection_version (tenant_id, id),
    CONSTRAINT fk_external_call_record_mcp       FOREIGN KEY (tenant_id, mcp_server_connection_id)
        REFERENCES mcp_server_connection (tenant_id, id),
    CONSTRAINT ck_external_call_record_type      CHECK (call_type IN ('HTTP','MCP','PROVIDER')),
    CONSTRAINT ck_external_call_record_result    CHECK (result_status IN
        ('SUCCESS','FAILED','UNKNOWN','DENIED')),
    CONSTRAINT ck_external_call_record_duration  CHECK (duration_ms IS NULL OR duration_ms >= 0),

    CONSTRAINT ck_external_call_record_request_hex
        CHECK (request_hash ~ '^[0-9a-f]{64}$')
);

CREATE INDEX ix_external_call_record_time    ON external_call_record (tenant_id, occurred_at DESC);
CREATE INDEX ix_external_call_record_client  ON external_call_record (tenant_id, api_client_id, occurred_at DESC);
CREATE INDEX ix_external_call_record_run     ON external_call_record (tenant_id, run_id);
CREATE INDEX ix_external_call_record_unknown ON external_call_record (tenant_id, occurred_at)
    WHERE result_status = 'UNKNOWN';
