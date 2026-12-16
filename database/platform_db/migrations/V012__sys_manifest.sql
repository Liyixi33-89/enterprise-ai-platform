-- ======================================================================
-- Flyway migration: V012__sys_manifest.sql
-- 目标库: platform_db
-- 来源: platform_db/ddl/12_sys_manifest.sql
-- 表数: 2 — ai_manifest, ai_validation_receipt
--
-- ⚠️ 本脚本不含 IF NOT EXISTS（DB-013 §6.4：迁移失败必须暴露）。
--   例外：CREATE EXTENSION IF NOT EXISTS 保留。
-- ⚠️ Flyway 引擎版本待 M0.1 兼容验证后锁定（DB13-DEC-002）。
-- ======================================================================
CREATE TABLE ai_manifest (
    id               BIGSERIAL     PRIMARY KEY,
    tenant_id        BIGINT        NOT NULL,
    run_id           BIGINT        NOT NULL,
    manifest_hash    CHAR(64)      NOT NULL,
    schema_version   VARCHAR(16)   NOT NULL,
    content          JSONB         NOT NULL,
    entry_type       VARCHAR(32)   NOT NULL,
    entry_version_id BIGINT        NOT NULL,
    dependency_count SMALLINT      NOT NULL DEFAULT 0,
    dependency_hash  CHAR(64)      NOT NULL,
    resource_hash    CHAR(64),
    deadline_at      TIMESTAMPTZ   NOT NULL,
    invalidated_at   TIMESTAMPTZ,
    invalidated_reason VARCHAR(200),
    created_at       TIMESTAMPTZ   NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_ai_manifest_tenant_id  UNIQUE (tenant_id, id),
    CONSTRAINT uk_ai_manifest_run        UNIQUE (tenant_id, run_id),
    CONSTRAINT fk_ai_manifest_tenant     FOREIGN KEY (tenant_id) REFERENCES sys_tenant (id),
    CONSTRAINT fk_ai_manifest_run        FOREIGN KEY (tenant_id, run_id)
        REFERENCES platform_run (tenant_id, id),
    CONSTRAINT ck_ai_manifest_entry_type CHECK (entry_type IN ('AGENT','WORKFLOW')),
    CONSTRAINT ck_ai_manifest_hash_len   CHECK (length(manifest_hash) = 64),
    CONSTRAINT ck_ai_manifest_dep_hash   CHECK (length(dependency_hash) = 64),
    CONSTRAINT ck_ai_manifest_dep_count  CHECK (dependency_count >= 0),
    CONSTRAINT ck_ai_manifest_invalid    CHECK (
        invalidated_at IS NULL OR invalidated_reason IS NOT NULL),

    CONSTRAINT ck_ai_manifest_manifest_hex
        CHECK (manifest_hash ~ '^[0-9a-f]{64}$'),

    CONSTRAINT ck_ai_manifest_dependency_hex
        CHECK (dependency_hash ~ '^[0-9a-f]{64}$'),

    CONSTRAINT ck_ai_manifest_resource_hex
        CHECK (resource_hash ~ '^[0-9a-f]{64}$')
);

-- 按 Hash 反查（对账/排障）
CREATE INDEX ix_ai_manifest_hash ON ai_manifest (tenant_id, manifest_hash);
-- 按入口版本查询（"哪些 Run 用了这个 Agent 版本"）
CREATE INDEX ix_ai_manifest_entry ON ai_manifest (tenant_id, entry_type, entry_version_id);
-- 未作废的 Manifest（大部分查询只关心有效快照）
CREATE INDEX ix_ai_manifest_valid ON ai_manifest (tenant_id, created_at DESC)
    WHERE invalidated_at IS NULL;

-- 4.2 发布校验回执

CREATE TABLE ai_validation_receipt (
    id                      BIGSERIAL     PRIMARY KEY,
    tenant_id               BIGINT        NOT NULL,
    target_type             VARCHAR(32)   NOT NULL,
    target_version_id       BIGINT        NOT NULL,
    content_hash            CHAR(64)      NOT NULL,
    dependency_hash         CHAR(64),
    schema_version          VARCHAR(16)   NOT NULL,
    engine_protocol_version VARCHAR(32)   NOT NULL,
    validation_status       VARCHAR(16)   NOT NULL,
    errors                  JSONB,
    warnings                JSONB,
    receipt_hash            CHAR(64)      NOT NULL,
    issued_at               TIMESTAMPTZ   NOT NULL DEFAULT NOW(),
    expires_at              TIMESTAMPTZ   NOT NULL,
    consumed_at             TIMESTAMPTZ,
    consumed_by             BIGINT,

    CONSTRAINT uk_ai_validation_receipt_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT fk_ai_validation_receipt_tenant    FOREIGN KEY (tenant_id) REFERENCES sys_tenant (id),
    CONSTRAINT fk_ai_validation_receipt_consumer  FOREIGN KEY (tenant_id, consumed_by)
        REFERENCES sys_tenant_member (tenant_id, user_id),
    CONSTRAINT ck_ai_validation_receipt_type      CHECK (target_type IN
        ('PROMPT','MODEL','AGENT','TOOL','WORKFLOW')),
    CONSTRAINT ck_ai_validation_receipt_status    CHECK (validation_status IN
        ('PASS','FAIL','INDETERMINATE')),
    CONSTRAINT ck_ai_validation_receipt_hash_len  CHECK (length(content_hash) = 64),
    CONSTRAINT ck_ai_validation_receipt_rhash_len CHECK (length(receipt_hash) = 64),
    CONSTRAINT ck_ai_validation_receipt_expiry    CHECK (expires_at > issued_at),
    CONSTRAINT ck_ai_validation_receipt_consumed  CHECK (
        consumed_at IS NULL OR consumed_by IS NOT NULL),

    CONSTRAINT ck_ai_validation_receipt_content_hex
        CHECK (content_hash ~ '^[0-9a-f]{64}$'),

    CONSTRAINT ck_ai_validation_receipt_receipt_hex
        CHECK (receipt_hash ~ '^[0-9a-f]{64}$'),

    CONSTRAINT ck_ai_validation_receipt_dependency_hex
        CHECK (dependency_hash ~ '^[0-9a-f]{64}$')
);

-- 发布时查最新有效回执（ADR-205 决策 3 的 6 条件校验入口）
CREATE INDEX ix_ai_validation_receipt_lookup
    ON ai_validation_receipt (tenant_id, target_type, target_version_id, content_hash, issued_at DESC);

-- 过期回执清理扫描
CREATE INDEX ix_ai_validation_receipt_expiry
    ON ai_validation_receipt (expires_at)
    WHERE consumed_at IS NULL;

-- 按状态排查失败原因
CREATE INDEX ix_ai_validation_receipt_status
    ON ai_validation_receipt (tenant_id, validation_status, issued_at DESC)
    WHERE validation_status <> 'PASS';
