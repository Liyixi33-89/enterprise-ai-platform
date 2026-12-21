-- ======================================================================
-- Flyway migration: V019__add_budget_bill_correction_tables.sql
-- 目标库: platform_db
-- 依据: PRD-16 FR-16-008/009/012/013；DB-008 §11/§15/§16；AUDIT-GAP-001
--
-- 本迁移补齐 PRD-16 中尚未落表的实体（预算/账单导入与核对/账本更正）：
--   1) ai_budget_account      预算账户（周期+额度+币种）
--   2) ai_budget_reservation  Run 预算预留（支持幂等键、状态机、并发控制）
--   3) ai_budget_settlement   预算结算（实际费用 vs 预留差异）
--   4) ai_usage_correction    账本更正记录（append-only，显式关联原账本）
--   5) ai_bill_import         供应商账单导入批次
--   6) ai_bill_record         供应商账单原始记录（保留原始引用，去重）
--   7) ai_bill_reconciliation 平台 vs 供应商核对结果
--
-- ⚠️ 不加显式 BEGIN/COMMIT：Flyway 自行管理迁移事务。
-- ⚠️ 所有金额用 NUMERIC(20,8) 或 (24,10) + currency。
-- ======================================================================

-- 1) 预算账户
CREATE TABLE ai_budget_account (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    account_code VARCHAR(100) NOT NULL,
    account_name VARCHAR(200) NOT NULL,

    scope_type VARCHAR(32) NOT NULL,
    scope_id BIGINT,

    currency CHAR(3) NOT NULL,
    period_type VARCHAR(32) NOT NULL DEFAULT 'MONTHLY',

    budget_limit NUMERIC(24,10) NOT NULL DEFAULT 0,
    reserved_amount NUMERIC(24,10) NOT NULL DEFAULT 0,
    settled_amount NUMERIC(24,10) NOT NULL DEFAULT 0,
    row_version BIGINT NOT NULL DEFAULT 0,

    status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_ai_budget_account_tenant
        FOREIGN KEY (tenant_id)
        REFERENCES sys_tenant(id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_budget_account_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_budget_account_code
        UNIQUE (tenant_id, account_code),

    CONSTRAINT ck_ai_budget_scope_type
        CHECK (scope_type IN ('TENANT', 'USER', 'APPLICATION', 'DEPARTMENT')),

    CONSTRAINT ck_ai_budget_period_type
        CHECK (period_type IN ('DAILY', 'WEEKLY', 'MONTHLY', 'QUARTERLY', 'YEARLY', 'TOTAL')),

    CONSTRAINT ck_ai_budget_currency
        CHECK (currency ~ '^[A-Z]{3}$'),

    CONSTRAINT ck_ai_budget_status
        CHECK (status IN ('ACTIVE', 'SUSPENDED', 'CLOSED')),

    CONSTRAINT ck_ai_budget_amounts
        CHECK (budget_limit >= 0 AND reserved_amount >= 0 AND settled_amount >= 0),

    CONSTRAINT ck_ai_budget_scope_id
        CHECK (scope_type = 'TENANT' OR scope_id IS NOT NULL)
);

CREATE INDEX idx_ai_budget_account_scope
    ON ai_budget_account (tenant_id, scope_type, scope_id, status);

-- 2) 预算预留
CREATE TABLE ai_budget_reservation (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    budget_account_id BIGINT NOT NULL,
    run_id BIGINT NOT NULL,
    user_id BIGINT,

    reservation_key VARCHAR(150) NOT NULL,
    amount NUMERIC(24,10) NOT NULL,
    currency CHAR(3) NOT NULL,

    status VARCHAR(32) NOT NULL DEFAULT 'RESERVED',

    reserved_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    expires_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_ai_budget_reservation_account
        FOREIGN KEY (tenant_id, budget_account_id)
        REFERENCES ai_budget_account(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_ai_budget_reservation_run
        FOREIGN KEY (tenant_id, run_id)
        REFERENCES platform_run(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_budget_reservation_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_budget_reservation_key
        UNIQUE (tenant_id, reservation_key),

    CONSTRAINT ck_ai_budget_reservation_status
        CHECK (status IN ('RESERVED', 'SETTLEMENT_PENDING', 'SETTLED', 'RELEASED', 'EXPIRED', 'FAILED')),

    CONSTRAINT ck_ai_budget_reservation_amount
        CHECK (amount >= 0),

    CONSTRAINT ck_ai_budget_reservation_currency
        CHECK (currency ~ '^[A-Z]{3}$')
);

CREATE INDEX idx_ai_budget_reservation_run
    ON ai_budget_reservation (tenant_id, run_id, status);

CREATE INDEX idx_ai_budget_reservation_account
    ON ai_budget_reservation (tenant_id, budget_account_id, status, created_at DESC);

-- 3) 预算结算
CREATE TABLE ai_budget_settlement (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    reservation_id BIGINT NOT NULL,
    usage_ledger_id BIGINT,

    reserved_amount NUMERIC(24,10) NOT NULL,
    actual_amount NUMERIC(24,10) NOT NULL DEFAULT 0,
    difference_amount NUMERIC(24,10) NOT NULL DEFAULT 0,
    currency CHAR(3) NOT NULL,

    status VARCHAR(32) NOT NULL DEFAULT 'PENDING',

    settled_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_ai_budget_settlement_reservation
        FOREIGN KEY (tenant_id, reservation_id)
        REFERENCES ai_budget_reservation(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_ai_budget_settlement_usage
        FOREIGN KEY (tenant_id, usage_ledger_id)
        REFERENCES ai_usage_record(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_budget_settlement_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_budget_settlement_reservation
        UNIQUE (tenant_id, reservation_id),

    CONSTRAINT ck_ai_budget_settlement_status
        CHECK (status IN ('PENDING', 'SETTLED', 'FAILED', 'REVERSED')),

    CONSTRAINT ck_ai_budget_settlement_amounts
        CHECK (reserved_amount >= 0 AND actual_amount >= 0),

    CONSTRAINT ck_ai_budget_settlement_currency
        CHECK (currency ~ '^[A-Z]{3}$')
);

CREATE INDEX idx_ai_budget_settlement_usage
    ON ai_budget_settlement (tenant_id, usage_ledger_id);

-- 4) 账本更正记录（append-only）
CREATE TABLE ai_usage_correction (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    correction_code VARCHAR(100) NOT NULL,
    usage_ledger_id BIGINT NOT NULL,
    corrected_usage_ledger_id BIGINT,

    correction_type VARCHAR(32) NOT NULL,
    reason_code VARCHAR(100) NOT NULL,
    reason_description VARCHAR(1000),

    quantity_delta NUMERIC(24,8),
    amount_delta NUMERIC(24,10),
    currency CHAR(3) NOT NULL,

    before_status VARCHAR(32),
    after_status VARCHAR(32),

    corrected_by BIGINT,
    corrected_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_ai_usage_correction_usage
        FOREIGN KEY (tenant_id, usage_ledger_id)
        REFERENCES ai_usage_record(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_ai_usage_correction_corrected
        FOREIGN KEY (tenant_id, corrected_usage_ledger_id)
        REFERENCES ai_usage_record(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_usage_correction_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_usage_correction_code
        UNIQUE (tenant_id, correction_code),

    CONSTRAINT ck_ai_usage_correction_type
        CHECK (correction_type IN ('QUANTITY', 'AMOUNT', 'REFUND', 'DUPLICATE', 'LATE_USAGE', 'PRICE_FIX')),

    CONSTRAINT ck_ai_usage_correction_currency
        CHECK (currency ~ '^[A-Z]{3}$'),

    CONSTRAINT ck_ai_usage_correction_reason
        CHECK (length(trim(reason_code)) > 0)
);

CREATE INDEX idx_ai_usage_correction_usage
    ON ai_usage_correction (tenant_id, usage_ledger_id, corrected_at DESC);

-- 5) 供应商账单导入批次
CREATE TABLE ai_bill_import (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    import_code VARCHAR(100) NOT NULL,
    provider_id BIGINT NOT NULL,

    bill_period_start TIMESTAMPTZ NOT NULL,
    bill_period_end TIMESTAMPTZ NOT NULL,

    source_ref VARCHAR(500) NOT NULL,
    source_hash CHAR(64) NOT NULL,
    currency CHAR(3) NOT NULL,

    record_count INTEGER NOT NULL DEFAULT 0,
    matched_count INTEGER NOT NULL DEFAULT 0,
    diff_count INTEGER NOT NULL DEFAULT 0,

    status VARCHAR(32) NOT NULL DEFAULT 'IMPORTED',

    imported_by BIGINT,
    imported_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_ai_bill_import_tenant
        FOREIGN KEY (tenant_id)
        REFERENCES sys_tenant(id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_bill_import_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_bill_import_code
        UNIQUE (tenant_id, import_code),

    CONSTRAINT uk_ai_bill_import_source_hash
        UNIQUE (tenant_id, source_hash),

    CONSTRAINT ck_ai_bill_import_status
        CHECK (status IN ('IMPORTED', 'RECONCILING', 'COMPLETED', 'FAILED')),

    CONSTRAINT ck_ai_bill_import_period
        CHECK (bill_period_end > bill_period_start),

    CONSTRAINT ck_ai_bill_import_counts
        CHECK (record_count >= 0 AND matched_count >= 0 AND diff_count >= 0),

    CONSTRAINT ck_ai_bill_import_currency
        CHECK (currency ~ '^[A-Z]{3}$'),

    CONSTRAINT ck_ai_bill_import_source_hash_hex
        CHECK (source_hash ~ '^[0-9a-f]{64}$')
);

CREATE INDEX idx_ai_bill_import_provider
    ON ai_bill_import (tenant_id, provider_id, bill_period_start DESC);

-- 6) 供应商账单原始记录
CREATE TABLE ai_bill_record (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    bill_import_id BIGINT NOT NULL,
    provider_id BIGINT NOT NULL,
    model_id BIGINT,

    provider_record_id VARCHAR(128) NOT NULL,

    usage_quantity NUMERIC(24,8),
    amount NUMERIC(24,10) NOT NULL,
    currency CHAR(3) NOT NULL,

    occurred_at TIMESTAMPTZ NOT NULL,
    raw_json JSONB NOT NULL DEFAULT '{}'::jsonb,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_ai_bill_record_import
        FOREIGN KEY (tenant_id, bill_import_id)
        REFERENCES ai_bill_import(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_bill_record_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_bill_record_provider_record
        UNIQUE (tenant_id, provider_id, provider_record_id),

    CONSTRAINT ck_ai_bill_record_amount
        CHECK (amount >= 0),

    CONSTRAINT ck_ai_bill_record_quantity
        CHECK (usage_quantity IS NULL OR usage_quantity >= 0),

    CONSTRAINT ck_ai_bill_record_currency
        CHECK (currency ~ '^[A-Z]{3}$'),

    CONSTRAINT ck_ai_bill_record_raw
        CHECK (jsonb_typeof(raw_json) = 'object')
);

CREATE INDEX idx_ai_bill_record_import
    ON ai_bill_record (tenant_id, bill_import_id);

CREATE INDEX idx_ai_bill_record_occurred
    ON ai_bill_record (tenant_id, occurred_at);

-- 7) 核对结果
CREATE TABLE ai_bill_reconciliation (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    bill_import_id BIGINT NOT NULL,
    bill_record_id BIGINT,
    usage_ledger_id BIGINT,
    usage_charge_id BIGINT,

    provider_id BIGINT NOT NULL,
    model_id BIGINT,

    result_code VARCHAR(32) NOT NULL,
    platform_amount NUMERIC(24,10),
    provider_amount NUMERIC(24,10),
    amount_difference NUMERIC(24,10),
    platform_quantity NUMERIC(24,8),
    provider_quantity NUMERIC(24,8),
    currency CHAR(3) NOT NULL,

    resolution_status VARCHAR(32) NOT NULL DEFAULT 'OPEN',
    resolution_note VARCHAR(1000),
    resolved_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_ai_bill_reconciliation_import
        FOREIGN KEY (tenant_id, bill_import_id)
        REFERENCES ai_bill_import(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_ai_bill_reconciliation_record
        FOREIGN KEY (tenant_id, bill_record_id)
        REFERENCES ai_bill_record(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_ai_bill_reconciliation_usage
        FOREIGN KEY (tenant_id, usage_ledger_id)
        REFERENCES ai_usage_record(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_ai_bill_reconciliation_charge
        FOREIGN KEY (tenant_id, usage_charge_id)
        REFERENCES ai_billing_charge(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_bill_reconciliation_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_bill_reconciliation_record_usage
        UNIQUE (tenant_id, bill_import_id, bill_record_id, usage_ledger_id),

    CONSTRAINT ck_ai_bill_reconciliation_result
        CHECK (result_code IN ('MATCHED', 'PLATFORM_ONLY', 'PROVIDER_ONLY', 'AMOUNT_MISMATCH',
                               'USAGE_MISMATCH', 'PENDING', 'UNKNOWN', 'DUPLICATE')),

    CONSTRAINT ck_ai_bill_reconciliation_resolution
        CHECK (resolution_status IN ('OPEN', 'RESOLVED', 'IGNORED', 'ESCALATED')),

    CONSTRAINT ck_ai_bill_reconciliation_currency
        CHECK (currency ~ '^[A-Z]{3}$'),

    CONSTRAINT ck_ai_bill_reconciliation_amounts
        CHECK ((platform_amount IS NULL OR platform_amount >= 0)
               AND (provider_amount IS NULL OR provider_amount >= 0)
               AND (amount_difference IS NULL OR amount_difference >= 0))
);

CREATE INDEX idx_ai_bill_reconciliation_import
    ON ai_bill_reconciliation (tenant_id, bill_import_id, result_code);

CREATE INDEX idx_ai_bill_reconciliation_open
    ON ai_bill_reconciliation (tenant_id, resolution_status, created_at DESC);