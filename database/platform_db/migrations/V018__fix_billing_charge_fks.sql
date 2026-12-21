-- ======================================================================
-- Flyway migration: V018__fix_billing_charge_fks.sql
-- 目标库: platform_db
-- 依据: DB-008 §15/§16；PRD-16 FR-16-004/005
--
-- 1) ai_billing_charge.fk_ai_billing_charge_usage 原自指 ai_billing_charge → 改指 ai_usage_record
-- 2) ai_billing_charge.billing_plan_id 改为可空（按价格版本计价时可不绑定租户计费方案）
-- 3) ai_billing_adjustment.fk_ai_billing_adjustment_charge 原指 ai_usage_record → 改指 ai_billing_charge
--    （usage_charge_id 语义为「原费用记录」，见 DB-008 §16.2）
-- ======================================================================

ALTER TABLE ai_billing_charge DROP CONSTRAINT fk_ai_billing_charge_usage;
ALTER TABLE ai_billing_charge ADD CONSTRAINT fk_ai_billing_charge_usage
    FOREIGN KEY (tenant_id, usage_ledger_id)
    REFERENCES ai_usage_record(tenant_id, id)
    ON DELETE RESTRICT;

ALTER TABLE ai_billing_charge ALTER COLUMN billing_plan_id DROP NOT NULL;

ALTER TABLE ai_billing_adjustment DROP CONSTRAINT fk_ai_billing_adjustment_charge;
ALTER TABLE ai_billing_adjustment ADD CONSTRAINT fk_ai_billing_adjustment_charge
    FOREIGN KEY (tenant_id, usage_charge_id)
    REFERENCES ai_billing_charge(tenant_id, id)
    ON DELETE RESTRICT;