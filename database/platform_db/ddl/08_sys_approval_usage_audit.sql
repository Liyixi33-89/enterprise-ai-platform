-- ======================================================================
-- platform_db / 08_sys_approval_usage_audit.sql
-- 审批、Usage、计费、审计、评估（DB-008）
-- 表数: 20 — ai_approval_policy, ai_approval, ai_approval_decision, ai_approval_consumption, ai_usage_record, ai_price_version, ai_billing_plan, ai_billing_charge, ai_billing_adjustment, ai_audit_log, ai_audit_access_record, ai_evaluation_dataset, ai_evaluation_job, ai_budget_account, ai_budget_reservation, ai_budget_settlement, ai_usage_correction, ai_bill_import, ai_bill_record, ai_bill_reconciliation
--
-- 权威源：本文件。DB 文档中的 DDL 为参考实现，须与本文件逐字一致（DB-013 §9 C3）。
-- 生成：2026-12-15 自 docs/06-数据库设计/DB-001~016
-- ======================================================================

CREATE TABLE ai_approval_policy (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    policy_code VARCHAR(100) NOT NULL,
    policy_name VARCHAR(200) NOT NULL,
    policy_version INTEGER NOT NULL,

    risk_level VARCHAR(32) NOT NULL,
    approval_mode VARCHAR(32) NOT NULL,
    approval_config JSONB NOT NULL,

    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',

    effective_at TIMESTAMPTZ,
    expired_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_ai_approval_policy_tenant
        FOREIGN KEY (tenant_id)
        REFERENCES sys_tenant(id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_approval_policy_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_approval_policy_version
        UNIQUE (
            tenant_id,
            policy_code,
            policy_version
        ),

    CONSTRAINT ck_ai_approval_policy_risk
        CHECK (
            risk_level IN (
                'LOW',
                'MEDIUM',
                'HIGH',
                'CRITICAL'
            )
        ),

    CONSTRAINT ck_ai_approval_policy_mode
        CHECK (
            approval_mode IN (
                'NONE',
                'SINGLE',
                'MULTI',
                'QUORUM'
            )
        ),

    CONSTRAINT ck_ai_approval_policy_status
        CHECK (
            status IN (
                'DRAFT',
                'PUBLISHED',
                'DISABLED',
                'REVOKED'
            )
        ),

    CONSTRAINT ck_ai_approval_policy_config
        CHECK (
            jsonb_typeof(approval_config) = 'object'
        ),

    CONSTRAINT ck_ai_approval_policy_time
        CHECK (
            expired_at IS NULL
            OR effective_at IS NULL
            OR expired_at > effective_at
        )
);

CREATE INDEX idx_ai_approval_policy_status
    ON ai_approval_policy (
        tenant_id,
        policy_code,
        status
    );

CREATE TABLE ai_approval (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    approval_code VARCHAR(100) NOT NULL,

    run_id BIGINT NOT NULL,
    task_id BIGINT,

    requester_user_id BIGINT NOT NULL,

    tool_id BIGINT NOT NULL,
    tool_version_id BIGINT NOT NULL,

    policy_id BIGINT NOT NULL,
    policy_version INTEGER NOT NULL,

    resource_scope JSONB NOT NULL,
    action_code VARCHAR(100) NOT NULL,
    input_hash CHAR(64) NOT NULL,
    request_summary JSONB NOT NULL,

    status VARCHAR(32) NOT NULL DEFAULT 'PENDING',

    expires_at TIMESTAMPTZ NOT NULL,
    approved_at TIMESTAMPTZ,
    rejected_at TIMESTAMPTZ,
    cancelled_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_ai_approval_tenant
        FOREIGN KEY (tenant_id)
        REFERENCES sys_tenant(id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_ai_approval_run
        FOREIGN KEY (tenant_id, run_id)
        REFERENCES platform_run(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_ai_approval_task
        FOREIGN KEY (tenant_id, task_id)
        REFERENCES platform_task(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_ai_approval_policy
        FOREIGN KEY (tenant_id, policy_id)
        REFERENCES ai_approval_policy(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_approval_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_approval_code
        UNIQUE (tenant_id, approval_code),

    CONSTRAINT ck_ai_approval_status
        CHECK (
            status IN (
                'PENDING',
                'APPROVED',
                'REJECTED',
                'EXPIRED',
                'CANCELED',
                'CONSUMED'
            )
        ),

    CONSTRAINT ck_ai_approval_hash
        CHECK (
            input_hash ~ '^[0-9a-f]{64}$'
        ),

    CONSTRAINT ck_ai_approval_scope
        CHECK (
            jsonb_typeof(resource_scope) = 'object'
        ),

    CONSTRAINT ck_ai_approval_summary
        CHECK (
            jsonb_typeof(request_summary) = 'object'
        )
);

CREATE INDEX idx_ai_approval_run
    ON ai_approval (
        tenant_id,
        run_id,
        created_at DESC
    );

CREATE INDEX idx_ai_approval_pending
    ON ai_approval (
        tenant_id,
        status,
        expires_at
    );

CREATE INDEX idx_ai_approval_requester
    ON ai_approval (
        tenant_id,
        requester_user_id,
        created_at DESC
    );

CREATE TABLE ai_approval_decision (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    approval_request_id BIGINT NOT NULL,
    approver_user_id BIGINT NOT NULL,

    decision VARCHAR(32) NOT NULL,
    comment VARCHAR(2000),

    decided_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_ai_approval_decision_request
        FOREIGN KEY (tenant_id, approval_request_id)
        REFERENCES ai_approval(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_approval_decision_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_approval_decision_actor
        UNIQUE (
            tenant_id,
            approval_request_id,
            approver_user_id
        ),

    CONSTRAINT ck_ai_approval_decision_type
        CHECK (
            decision IN (
                'APPROVE',
                'REJECT',
                'ABSTAIN'
            )
        )
);

CREATE INDEX idx_ai_approval_decision_request
    ON ai_approval_decision (
        tenant_id,
        approval_request_id,
        decided_at
    );

CREATE TABLE ai_approval_consumption (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    approval_request_id BIGINT NOT NULL,
    run_id BIGINT NOT NULL,
    tool_version_id BIGINT NOT NULL,

    input_hash CHAR(64) NOT NULL,
    consumption_id VARCHAR(100) NOT NULL,

    consumed_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_ai_approval_consumption_request
        FOREIGN KEY (tenant_id, approval_request_id)
        REFERENCES ai_approval(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_ai_approval_consumption_run
        FOREIGN KEY (tenant_id, run_id)
        REFERENCES platform_run(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_approval_consumption_request
        UNIQUE (tenant_id, approval_request_id),

    CONSTRAINT uk_ai_approval_consumption_code
        UNIQUE (tenant_id, consumption_id),

    CONSTRAINT ck_ai_approval_consumption_hash
        CHECK (
            input_hash ~ '^[0-9a-f]{64}$'
        )
);

CREATE TABLE ai_usage_record (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    usage_code VARCHAR(100) NOT NULL,

    source_system VARCHAR(50) NOT NULL,
    source_event_id VARCHAR(100) NOT NULL,
    source_usage_id VARCHAR(100) NOT NULL,

    run_id BIGINT,
    task_id BIGINT,

    provider_id BIGINT,
    model_id BIGINT,
    model_version_id BIGINT,

    attempt_ref VARCHAR(100),
    call_id VARCHAR(128),
    attempt_no INTEGER,

    usage_type VARCHAR(50) NOT NULL,
    quantity NUMERIC(24,8),
    unit VARCHAR(32) NOT NULL,

    usage_status VARCHAR(32) NOT NULL DEFAULT 'RECEIVED',

    occurred_at TIMESTAMPTZ NOT NULL,
    received_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    raw_usage_hash CHAR(64) NOT NULL,
    metadata_json JSONB NOT NULL DEFAULT '{}'::jsonb,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_ai_usage_record_tenant
        FOREIGN KEY (tenant_id)
        REFERENCES sys_tenant(id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_ai_usage_record_run
        FOREIGN KEY (tenant_id, run_id)
        REFERENCES platform_run(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_ai_usage_record_task
        FOREIGN KEY (tenant_id, task_id)
        REFERENCES platform_task(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_usage_record_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_usage_source
        UNIQUE (
            tenant_id,
            source_system,
            source_usage_id
        ),

    CONSTRAINT uk_ai_usage_call_attempt
        UNIQUE (
            tenant_id,
            call_id,
            attempt_no
        ),

    CONSTRAINT ck_ai_usage_call_pair
        CHECK (
            (call_id IS NULL AND attempt_no IS NULL)
            OR (
                call_id IS NOT NULL
                AND attempt_no IS NOT NULL
                AND attempt_no >= 1
            )
        ),

    CONSTRAINT uk_ai_usage_code
        UNIQUE (tenant_id, usage_code),

    CONSTRAINT ck_ai_usage_quantity
        CHECK (quantity IS NULL OR quantity >= 0),

    CONSTRAINT ck_ai_usage_status
        CHECK (
            usage_status IN (
                'RECEIVED',
                'VALIDATED',
                'POSTED',
                'REJECTED',
                'CORRECTION_REQUIRED'
            )
        ),

    CONSTRAINT ck_ai_usage_hash
        CHECK (
            raw_usage_hash ~ '^[0-9a-f]{64}$'
        ),

    CONSTRAINT ck_ai_usage_metadata
        CHECK (
            jsonb_typeof(metadata_json) = 'object'
        )
);

CREATE INDEX idx_ai_usage_run
    ON ai_usage_record (
        tenant_id,
        run_id,
        occurred_at
    );

CREATE INDEX idx_ai_usage_task
    ON ai_usage_record (
        tenant_id,
        task_id,
        occurred_at
    );

CREATE INDEX idx_ai_usage_type
    ON ai_usage_record (
        tenant_id,
        usage_type,
        occurred_at DESC
    );

CREATE INDEX idx_ai_usage_status
    ON ai_usage_record (
        tenant_id,
        usage_status,
        received_at
    );

CREATE TABLE ai_price_version (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    price_code VARCHAR(100) NOT NULL,

    provider_id BIGINT NOT NULL,
    model_id BIGINT,
    model_version_id BIGINT,

    usage_type VARCHAR(50) NOT NULL,
    unit VARCHAR(32) NOT NULL,

    currency CHAR(3) NOT NULL,
    unit_price NUMERIC(24,10) NOT NULL,

    pricing_mode VARCHAR(32) NOT NULL,

    version INTEGER NOT NULL,

    effective_at TIMESTAMPTZ NOT NULL,
    expired_at TIMESTAMPTZ,

    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_ai_price_version_tenant
        FOREIGN KEY (tenant_id)
        REFERENCES sys_tenant(id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_price_version_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_price_version_code
        UNIQUE (
            tenant_id,
            price_code,
            version
        ),

    CONSTRAINT ck_ai_price_unit_price
        CHECK (unit_price >= 0),

    CONSTRAINT ck_ai_price_mode
        CHECK (
            pricing_mode IN (
                'PER_UNIT',
                'TIERED',
                'FIXED_REQUEST'
            )
        ),

    CONSTRAINT ck_ai_price_status
        CHECK (
            status IN (
                'DRAFT',
                'PUBLISHED',
                'EXPIRED',
                'REVOKED'
            )
        ),

    CONSTRAINT ck_ai_price_currency
        CHECK (currency ~ '^[A-Z]{3}$'),

    CONSTRAINT ck_ai_price_time
        CHECK (
            expired_at IS NULL
            OR expired_at > effective_at
        )
);

CREATE INDEX idx_ai_price_lookup
    ON ai_price_version (
        tenant_id,
        provider_id,
        model_id,
        usage_type,
        effective_at DESC
    );

CREATE TABLE ai_billing_plan (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    plan_code VARCHAR(100) NOT NULL,
    plan_name VARCHAR(200) NOT NULL,

    version INTEGER NOT NULL,

    currency CHAR(3) NOT NULL,
    pricing_config JSONB NOT NULL,

    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',

    effective_at TIMESTAMPTZ NOT NULL,
    expired_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT fk_ai_billing_plan_tenant
        FOREIGN KEY (tenant_id)
        REFERENCES sys_tenant(id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_billing_plan_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_billing_plan_version
        UNIQUE (
            tenant_id,
            plan_code,
            version
        ),

    CONSTRAINT ck_ai_billing_plan_currency
        CHECK (currency ~ '^[A-Z]{3}$'),

    CONSTRAINT ck_ai_billing_plan_status
        CHECK (
            status IN (
                'DRAFT',
                'PUBLISHED',
                'DISABLED',
                'EXPIRED'
            )
        ),

    CONSTRAINT ck_ai_billing_plan_config
        CHECK (
            jsonb_typeof(pricing_config) = 'object'
        ),

    CONSTRAINT ck_ai_billing_plan_time
        CHECK (
            expired_at IS NULL
            OR expired_at > effective_at
        )
);

CREATE INDEX idx_ai_billing_plan_status
    ON ai_billing_plan (
        tenant_id,
        status,
        effective_at
    );

CREATE TABLE ai_billing_charge (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    usage_ledger_id BIGINT NOT NULL,
    price_version_id BIGINT NOT NULL,
    billing_plan_id BIGINT,

    charge_code VARCHAR(100) NOT NULL,
    charge_type VARCHAR(50) NOT NULL,

    quantity NUMERIC(24,8) NOT NULL,
    unit_price NUMERIC(24,10) NOT NULL,

    currency CHAR(3) NOT NULL,

    amount NUMERIC(24,10) NOT NULL,
    discount_amount NUMERIC(24,10) NOT NULL DEFAULT 0,
    final_amount NUMERIC(24,10) NOT NULL,

    calculation_snapshot JSONB NOT NULL,

    status VARCHAR(32) NOT NULL DEFAULT 'CALCULATED',

    calculated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_ai_billing_charge_usage
        FOREIGN KEY (tenant_id, usage_ledger_id)
        REFERENCES ai_usage_record(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_ai_billing_charge_price
        FOREIGN KEY (tenant_id, price_version_id)
        REFERENCES ai_price_version(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_ai_billing_charge_plan
        FOREIGN KEY (tenant_id, billing_plan_id)
        REFERENCES ai_billing_plan(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_billing_charge_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_billing_charge_code
        UNIQUE (tenant_id, charge_code),

    CONSTRAINT ck_ai_billing_charge_amount
        CHECK (
            amount >= 0
            AND discount_amount >= 0
            AND final_amount >= 0
        ),

    CONSTRAINT ck_ai_billing_charge_final
        CHECK (
            final_amount = amount - discount_amount
        ),

    CONSTRAINT ck_ai_billing_charge_snapshot
        CHECK (
            jsonb_typeof(calculation_snapshot) = 'object'
        ),

    CONSTRAINT ck_ai_billing_charge_status
        CHECK (
            status IN (
                'CALCULATED',
                'POSTED',
                'VOIDED',
                'ADJUSTED'
            )
        )
);

CREATE INDEX idx_ai_billing_charge_usage
    ON ai_billing_charge (
        tenant_id,
        usage_ledger_id
    );

CREATE INDEX idx_ai_billing_charge_plan
    ON ai_billing_charge (
        tenant_id,
        billing_plan_id,
        calculated_at DESC
    );

CREATE TABLE ai_billing_adjustment (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    adjustment_code VARCHAR(100) NOT NULL,
    usage_charge_id BIGINT NOT NULL,

    adjustment_type VARCHAR(32) NOT NULL,

    amount NUMERIC(24,10) NOT NULL,
    currency CHAR(3) NOT NULL,

    reason_code VARCHAR(100) NOT NULL,
    reason_description VARCHAR(1000),

    approved_by BIGINT,

    status VARCHAR(32) NOT NULL DEFAULT 'PENDING',

    effective_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_ai_billing_adjustment_charge
        FOREIGN KEY (tenant_id, usage_charge_id)
        REFERENCES ai_billing_charge(tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_billing_adjustment_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_billing_adjustment_code
        UNIQUE (tenant_id, adjustment_code),

    CONSTRAINT ck_ai_billing_adjustment_type
        CHECK (
            adjustment_type IN (
                'CREDIT',
                'DEBIT',
                'REFUND',
                'REVERSAL'
            )
        ),

    CONSTRAINT ck_ai_billing_adjustment_status
        CHECK (
            status IN (
                'PENDING',
                'APPROVED',
                'REJECTED',
                'POSTED',
                'CANCELED'
            )
        ),

    CONSTRAINT ck_ai_billing_adjustment_amount
        CHECK (amount >= 0)
);

CREATE INDEX idx_ai_billing_adjustment_charge
    ON ai_billing_adjustment (
        tenant_id,
        usage_charge_id,
        created_at DESC
    );

CREATE TABLE ai_audit_log (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    audit_code VARCHAR(100) NOT NULL,
    event_type VARCHAR(100) NOT NULL,

    actor_type VARCHAR(32) NOT NULL,
    actor_id BIGINT,

    service_name VARCHAR(100),

    resource_type VARCHAR(100) NOT NULL,
    resource_id VARCHAR(100),

    action_code VARCHAR(100) NOT NULL,
    result VARCHAR(32) NOT NULL,

    request_id VARCHAR(100),
    trace_id VARCHAR(100),
    run_id BIGINT,

    before_snapshot JSONB,
    after_snapshot JSONB,
    metadata_json JSONB NOT NULL DEFAULT '{}'::jsonb,

    occurred_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_ai_audit_log_tenant
        FOREIGN KEY (tenant_id)
        REFERENCES sys_tenant(id)
        ON DELETE RESTRICT,

    CONSTRAINT uk_ai_audit_log_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_audit_log_code
        UNIQUE (tenant_id, audit_code),

    CONSTRAINT ck_ai_audit_log_actor
        CHECK (
            actor_type IN (
                'USER',
                'ADMIN',
                'SERVICE',
                'SYSTEM',
                'API_CLIENT'
            )
        ),

    CONSTRAINT ck_ai_audit_log_result
        CHECK (
            result IN (
                'SUCCESS',
                'FAILED',
                'DENIED',
                'PENDING'
            )
        ),

    CONSTRAINT ck_ai_audit_log_metadata
        CHECK (
            jsonb_typeof(metadata_json) = 'object'
        )
);

CREATE INDEX idx_ai_audit_log_resource
    ON ai_audit_log (
        tenant_id,
        resource_type,
        resource_id,
        occurred_at DESC
    );

CREATE INDEX idx_ai_audit_log_actor
    ON ai_audit_log (
        tenant_id,
        actor_id,
        occurred_at DESC
    );

CREATE INDEX idx_ai_audit_log_run
    ON ai_audit_log (
        tenant_id,
        run_id,
        occurred_at DESC
    );

CREATE INDEX idx_ai_audit_log_type
    ON ai_audit_log (
        tenant_id,
        event_type,
        occurred_at DESC
    );

CREATE TABLE ai_audit_access_record (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    actor_user_id BIGINT NOT NULL,

    access_type VARCHAR(32) NOT NULL,

    query_scope JSONB NOT NULL DEFAULT '{}'::jsonb,
    result_count BIGINT NOT NULL DEFAULT 0,

    request_id VARCHAR(100),

    result VARCHAR(32) NOT NULL,

    occurred_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_ai_audit_access_tenant
        FOREIGN KEY (tenant_id)
        REFERENCES sys_tenant(id)
        ON DELETE RESTRICT,

    CONSTRAINT ck_ai_audit_access_type
        CHECK (
            access_type IN (
                'QUERY',
                'EXPORT',
                'DETAIL',
                'DOWNLOAD'
            )
        ),

    CONSTRAINT ck_ai_audit_access_result
        CHECK (
            result IN (
                'SUCCESS',
                'FAILED',
                'DENIED'
            )
        ),

    CONSTRAINT ck_ai_audit_access_count
        CHECK (result_count >= 0),

    CONSTRAINT ck_ai_audit_access_scope
        CHECK (
            jsonb_typeof(query_scope) = 'object'
        )
);

CREATE INDEX idx_ai_audit_access_actor
    ON ai_audit_access_record (
        tenant_id,
        actor_user_id,
        occurred_at DESC
    );

CREATE TABLE ai_evaluation_dataset (
    id                BIGSERIAL    PRIMARY KEY,
    tenant_id         BIGINT       NOT NULL,
    code              VARCHAR(100) NOT NULL,
    version           INT          NOT NULL,
    sample_object_ref VARCHAR(500),
    source_policy     JSONB,
    acl_policy        JSONB,
    hash              CHAR(64)     NOT NULL,
    status            VARCHAR(32)  NOT NULL,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    row_version       BIGINT       NOT NULL DEFAULT 0,

    CONSTRAINT uk_ai_evaluation_dataset_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uk_ai_evaluation_dataset_code_ver UNIQUE (tenant_id, code, version),
    CONSTRAINT fk_ai_evaluation_dataset_tenant FOREIGN KEY (tenant_id)
        REFERENCES sys_tenant (id),
    CONSTRAINT ck_ai_evaluation_dataset_status
        CHECK (status IN ('DRAFT','ACTIVE','ARCHIVED','DELETING','DELETED')),

    CONSTRAINT ck_ai_evaluation_dataset_hash_hex
        CHECK (hash ~ '^[0-9a-f]{64}$')
);

CREATE TABLE ai_evaluation_job (
    id               BIGSERIAL    PRIMARY KEY,
    tenant_id        BIGINT       NOT NULL,
    task_id          BIGINT       NOT NULL,
    dataset_id       BIGINT       NOT NULL,
    dataset_version  INT          NOT NULL,
    config_json      JSONB        NOT NULL,
    status_projection VARCHAR(32) NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    row_version      BIGINT       NOT NULL DEFAULT 0,

    CONSTRAINT uk_ai_evaluation_job_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT fk_ai_evaluation_job_tenant FOREIGN KEY (tenant_id)
        REFERENCES sys_tenant (id),
    CONSTRAINT fk_ai_evaluation_job_task FOREIGN KEY (tenant_id, task_id)
        REFERENCES platform_task (tenant_id, id),
    CONSTRAINT fk_ai_evaluation_job_dataset FOREIGN KEY (tenant_id, dataset_id)
        REFERENCES ai_evaluation_dataset (tenant_id, id)
);

CREATE INDEX ix_ai_evaluation_job_task ON ai_evaluation_job (tenant_id, task_id);
CREATE INDEX ix_ai_evaluation_job_status ON ai_evaluation_job (tenant_id, status_projection);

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
