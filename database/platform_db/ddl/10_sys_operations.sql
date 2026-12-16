-- ======================================================================
-- platform_db / 10_sys_operations.sql
-- 运营监控、告警与通知（DB-015）
-- 表数: 11 — ops_service_metadata, ops_sli_definition, ops_slo_definition, ops_alert_rule, ops_alert_rule_version, ops_alert_instance, ops_alert_event, ops_incident, ops_incident_alert_link, ops_notification_policy, ops_notification_delivery
--
-- 权威源：本文件。DB 文档中的 DDL 为参考实现，须与本文件逐字一致（DB-013 §9 C3）。
-- 生成：2026-12-15 自 docs/06-数据库设计/DB-001~016
-- ======================================================================

CREATE TABLE IF NOT EXISTS ops_service_metadata (
    id                BIGSERIAL    PRIMARY KEY,
    tenant_id         BIGINT       NOT NULL,
    service_key       VARCHAR(100) NOT NULL,
    service_name      VARCHAR(300) NOT NULL,
    service_type      VARCHAR(32)  NOT NULL,
    health_status     VARCHAR(32)  NOT NULL DEFAULT 'UNKNOWN',
    last_heartbeat_at TIMESTAMPTZ,
    version           VARCHAR(100),
    metadata          JSONB,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    row_version       BIGINT       NOT NULL DEFAULT 0,

    CONSTRAINT uk_ops_service_metadata_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uk_ops_service_metadata_key       UNIQUE (tenant_id, service_key),
    CONSTRAINT ck_ops_service_metadata_type      CHECK (service_type IN
        ('JAVA','PYTHON','FRONTEND','INFRA')),
    CONSTRAINT ck_ops_service_metadata_health    CHECK (health_status IN
        ('HEALTHY','DEGRADED','UNHEALTHY','UNKNOWN'))
);

CREATE TABLE IF NOT EXISTS ops_sli_definition (
    id              BIGSERIAL    PRIMARY KEY,
    tenant_id       BIGINT       NOT NULL,
    service_id      BIGINT       NOT NULL,
    code            VARCHAR(100) NOT NULL,
    sli_type        VARCHAR(32)  NOT NULL,
    definition_json JSONB        NOT NULL,
    exclusion_rules JSONB,
    status          VARCHAR(32)  NOT NULL DEFAULT 'ACTIVE',
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    row_version     BIGINT       NOT NULL DEFAULT 0,

    CONSTRAINT uk_ops_sli_definition_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uk_ops_sli_definition_code      UNIQUE (tenant_id, code),
    CONSTRAINT fk_ops_sli_definition_service   FOREIGN KEY (tenant_id, service_id)
        REFERENCES ops_service_metadata (tenant_id, id),
    CONSTRAINT ck_ops_sli_definition_type      CHECK (sli_type IN
        ('AVAILABILITY','LATENCY','ERROR_RATE','CUSTOM')),
    CONSTRAINT ck_ops_sli_definition_status    CHECK (status IN ('ACTIVE','DISABLED'))
);

CREATE TABLE IF NOT EXISTS ops_slo_definition (
    id                 BIGSERIAL     PRIMARY KEY,
    tenant_id          BIGINT        NOT NULL,
    sli_id             BIGINT        NOT NULL,
    version            INT           NOT NULL,
    target_percent     NUMERIC(6,3)  NOT NULL,
    window_type        VARCHAR(32)   NOT NULL,
    error_budget_policy JSONB,
    effective_from     TIMESTAMPTZ   NOT NULL,
    effective_to       TIMESTAMPTZ,
    status             VARCHAR(32)   NOT NULL DEFAULT 'DRAFT',
    created_at         TIMESTAMPTZ   NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_ops_slo_definition_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uk_ops_slo_definition_version   UNIQUE (tenant_id, sli_id, version),
    CONSTRAINT fk_ops_slo_definition_sli       FOREIGN KEY (tenant_id, sli_id)
        REFERENCES ops_sli_definition (tenant_id, id),
    CONSTRAINT ck_ops_slo_definition_target    CHECK (target_percent > 0 AND target_percent <= 100),
    CONSTRAINT ck_ops_slo_definition_window    CHECK (window_type IN
        ('ROLLING_7D','ROLLING_30D','CALENDAR_MONTH')),
    CONSTRAINT ck_ops_slo_definition_status    CHECK (status IN ('DRAFT','ACTIVE','RETIRED'))
);

CREATE TABLE IF NOT EXISTS ops_alert_rule (
    id                BIGSERIAL    PRIMARY KEY,
    tenant_id         BIGINT       NOT NULL,
    code              VARCHAR(100) NOT NULL,
    name              VARCHAR(300) NOT NULL,
    service_id        BIGINT,
    active_version_id BIGINT,
    status            VARCHAR(32)  NOT NULL DEFAULT 'DISABLED',
    created_by        BIGINT       NOT NULL,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    row_version       BIGINT       NOT NULL DEFAULT 0,

    CONSTRAINT uk_ops_alert_rule_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uk_ops_alert_rule_code      UNIQUE (tenant_id, code),
    CONSTRAINT fk_ops_alert_rule_service   FOREIGN KEY (tenant_id, service_id)
        REFERENCES ops_service_metadata (tenant_id, id),
    CONSTRAINT ck_ops_alert_rule_status    CHECK (status IN ('ENABLED','DISABLED','DELETED'))
);

CREATE TABLE IF NOT EXISTS ops_alert_rule_version (
    id                BIGSERIAL    PRIMARY KEY,
    tenant_id         BIGINT       NOT NULL,
    rule_id           BIGINT       NOT NULL,
    version           INT          NOT NULL,
    metric_expression VARCHAR(1000) NOT NULL,
    threshold_json    JSONB        NOT NULL,
    duration_seconds  INT          NOT NULL,
    severity          VARCHAR(16)  NOT NULL,
    labels            JSONB,
    silence_windows   JSONB,
    inhibit_rules     JSONB,
    created_by        BIGINT       NOT NULL,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_ops_alert_rule_version_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uk_ops_alert_rule_version_ver       UNIQUE (tenant_id, rule_id, version),
    CONSTRAINT fk_ops_alert_rule_version_rule      FOREIGN KEY (tenant_id, rule_id)
        REFERENCES ops_alert_rule (tenant_id, id),
    CONSTRAINT ck_ops_alert_rule_version_severity  CHECK (severity IN
        ('INFO','WARNING','ERROR','CRITICAL')),
    CONSTRAINT ck_ops_alert_rule_version_duration  CHECK (duration_seconds >= 0)
);

CREATE TABLE IF NOT EXISTS ops_alert_instance (
    id                BIGSERIAL    PRIMARY KEY,
    tenant_id         BIGINT       NOT NULL,
    rule_id           BIGINT       NOT NULL,
    rule_version_id   BIGINT       NOT NULL,
    instance_key      VARCHAR(200) NOT NULL,
    severity          VARCHAR(16)  NOT NULL,
    status            VARCHAR(32)  NOT NULL DEFAULT 'PENDING',
    fired_at          TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    acknowledged_at   TIMESTAMPTZ,
    acknowledged_by   BIGINT,
    resolved_at       TIMESTAMPTZ,
    closed_at         TIMESTAMPTZ,
    closed_by         BIGINT,
    close_reason      VARCHAR(500),
    suppressed_until  TIMESTAMPTZ,
    summary           VARCHAR(1000),
    labels            JSONB,
    trace_id          VARCHAR(64),
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    row_version       BIGINT       NOT NULL DEFAULT 0,

    CONSTRAINT uk_ops_alert_instance_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT fk_ops_alert_instance_rule      FOREIGN KEY (tenant_id, rule_id)
        REFERENCES ops_alert_rule (tenant_id, id),
    CONSTRAINT fk_ops_alert_instance_rule_ver  FOREIGN KEY (tenant_id, rule_version_id)
        REFERENCES ops_alert_rule_version (tenant_id, id),
    CONSTRAINT ck_ops_alert_instance_status    CHECK (status IN
        ('PENDING','FIRING','ACKNOWLEDGED','RESOLVED','CLOSED','SUPPRESSED')),
    CONSTRAINT ck_ops_alert_instance_severity  CHECK (severity IN
        ('INFO','WARNING','ERROR','CRITICAL')),
    CONSTRAINT ck_ops_alert_instance_closed    CHECK (
        status <> 'CLOSED' OR (closed_at IS NOT NULL AND close_reason IS NOT NULL)),
    CONSTRAINT ck_ops_alert_instance_ack       CHECK (
        status <> 'ACKNOWLEDGED' OR acknowledged_at IS NOT NULL)
);

CREATE INDEX ix_ops_alert_instance_status ON ops_alert_instance (tenant_id, status, fired_at DESC);
CREATE INDEX ix_ops_alert_instance_firing ON ops_alert_instance (tenant_id, fired_at DESC)
    WHERE status IN ('FIRING','ACKNOWLEDGED');
-- 去重：同规则同 key 的活跃实例
CREATE UNIQUE INDEX uk_ops_alert_instance_active
    ON ops_alert_instance (tenant_id, rule_id, instance_key)
    WHERE status IN ('PENDING','FIRING','ACKNOWLEDGED');

CREATE TABLE IF NOT EXISTS ops_alert_event (
    id                BIGSERIAL   PRIMARY KEY,
    tenant_id         BIGINT      NOT NULL,
    alert_instance_id BIGINT      NOT NULL,
    event_seq         BIGINT      NOT NULL,
    event_type        VARCHAR(64) NOT NULL,
    from_status       VARCHAR(32),
    to_status         VARCHAR(32),
    actor_id          BIGINT,
    detail            JSONB,
    occurred_at       TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_ops_alert_event_tenant_id  UNIQUE (tenant_id, id),
    CONSTRAINT uk_ops_alert_event_seq        UNIQUE (tenant_id, alert_instance_id, event_seq),
    CONSTRAINT fk_ops_alert_event_instance   FOREIGN KEY (tenant_id, alert_instance_id)
        REFERENCES ops_alert_instance (tenant_id, id),
    CONSTRAINT ck_ops_alert_event_type       CHECK (event_type IN
        ('FIRED','ACKNOWLEDGED','RESOLVED','CLOSED','REOPENED','SUPPRESSED','ESCALATED','COMMENTED'))
);

CREATE TABLE IF NOT EXISTS ops_incident (
    id               BIGSERIAL     PRIMARY KEY,
    tenant_id        BIGINT        NOT NULL,
    incident_code    VARCHAR(100)  NOT NULL,
    title            VARCHAR(500)  NOT NULL,
    severity         VARCHAR(16)   NOT NULL,
    status           VARCHAR(32)   NOT NULL DEFAULT 'OPEN',
    commander_id     BIGINT,
    opened_at        TIMESTAMPTZ   NOT NULL DEFAULT NOW(),
    acknowledged_at  TIMESTAMPTZ,
    mitigated_at     TIMESTAMPTZ,
    resolved_at      TIMESTAMPTZ,
    closed_at        TIMESTAMPTZ,
    root_cause       VARCHAR(2000),
    resolution       VARCHAR(2000),
    created_at       TIMESTAMPTZ   NOT NULL DEFAULT NOW(),
    updated_at       TIMESTAMPTZ   NOT NULL DEFAULT NOW(),
    row_version      BIGINT        NOT NULL DEFAULT 0,

    CONSTRAINT uk_ops_incident_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uk_ops_incident_code      UNIQUE (tenant_id, incident_code),
    CONSTRAINT fk_ops_incident_commander FOREIGN KEY (tenant_id, commander_id)
        REFERENCES sys_tenant_member (tenant_id, user_id),
    CONSTRAINT ck_ops_incident_status    CHECK (status IN
        ('OPEN','ACKNOWLEDGED','INVESTIGATING','MITIGATED','RESOLVED','CLOSED')),
    CONSTRAINT ck_ops_incident_severity  CHECK (severity IN
        ('INFO','WARNING','ERROR','CRITICAL'))
);

CREATE INDEX ix_ops_incident_status ON ops_incident (tenant_id, status, opened_at DESC);

CREATE TABLE IF NOT EXISTS ops_incident_alert_link (
    id                BIGSERIAL   PRIMARY KEY,
    tenant_id         BIGINT      NOT NULL,
    incident_id       BIGINT      NOT NULL,
    alert_instance_id BIGINT      NOT NULL,
    linked_at         TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    linked_by         BIGINT,

    CONSTRAINT uk_ops_incident_alert_link_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uk_ops_incident_alert_link_unique    UNIQUE (tenant_id, incident_id, alert_instance_id),
    CONSTRAINT fk_ops_incident_alert_link_incident  FOREIGN KEY (tenant_id, incident_id)
        REFERENCES ops_incident (tenant_id, id),
    CONSTRAINT fk_ops_incident_alert_link_alert     FOREIGN KEY (tenant_id, alert_instance_id)
        REFERENCES ops_alert_instance (tenant_id, id)
);

CREATE TABLE IF NOT EXISTS ops_notification_policy (
    id                    BIGSERIAL    PRIMARY KEY,
    tenant_id             BIGINT       NOT NULL,
    code                  VARCHAR(100) NOT NULL,
    version               INT          NOT NULL,
    match_rules           JSONB        NOT NULL,
    channel_type          VARCHAR(32)  NOT NULL,
    channel_secret_ref    VARCHAR(200),
    template_id           VARCHAR(100),
    retry_policy          JSONB,
    dedup_window_seconds  INT,
    status                VARCHAR(32)  NOT NULL DEFAULT 'ACTIVE',
    created_at            TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at            TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    row_version           BIGINT       NOT NULL DEFAULT 0,

    CONSTRAINT uk_ops_notification_policy_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uk_ops_notification_policy_code      UNIQUE (tenant_id, code, version),
    CONSTRAINT ck_ops_notification_policy_channel   CHECK (channel_type IN
        ('IN_APP','EMAIL','WEBHOOK')),
    CONSTRAINT ck_ops_notification_policy_status    CHECK (status IN ('ACTIVE','DISABLED'))
);

CREATE TABLE IF NOT EXISTS ops_notification_delivery (
    id                BIGSERIAL    PRIMARY KEY,
    tenant_id         BIGINT       NOT NULL,
    policy_id         BIGINT       NOT NULL,
    alert_instance_id BIGINT,
    incident_id       BIGINT,
    channel_type      VARCHAR(32)  NOT NULL,
    recipient_ref     VARCHAR(300) NOT NULL,
    dedup_key         VARCHAR(200) NOT NULL,
    delivery_status   VARCHAR(32)  NOT NULL DEFAULT 'PENDING',
    attempt_count     SMALLINT     NOT NULL DEFAULT 0,
    last_error        VARCHAR(1000),
    sent_at           TIMESTAMPTZ,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_ops_notification_delivery_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uk_ops_notification_delivery_dedup     UNIQUE (tenant_id, dedup_key),
    CONSTRAINT fk_ops_notification_delivery_policy    FOREIGN KEY (tenant_id, policy_id)
        REFERENCES ops_notification_policy (tenant_id, id),
    CONSTRAINT fk_ops_notification_delivery_alert     FOREIGN KEY (tenant_id, alert_instance_id)
        REFERENCES ops_alert_instance (tenant_id, id),
    CONSTRAINT fk_ops_notification_delivery_incident  FOREIGN KEY (tenant_id, incident_id)
        REFERENCES ops_incident (tenant_id, id),
    CONSTRAINT ck_ops_notification_delivery_status    CHECK (delivery_status IN
        ('PENDING','SENT','FAILED','UNKNOWN')),
    CONSTRAINT ck_ops_notification_delivery_attempts  CHECK (attempt_count >= 0),
    CONSTRAINT ck_ops_notification_delivery_source    CHECK (
        alert_instance_id IS NOT NULL OR incident_id IS NOT NULL)
);

CREATE INDEX ix_ops_notification_delivery_pending ON ops_notification_delivery (tenant_id, created_at)
    WHERE delivery_status IN ('PENDING','FAILED');
