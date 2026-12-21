-- ======================================================================
-- Rollback for: V018__fix_billing_charge_fks.sql
-- 目标库: platform_db
-- 回滚档位: R-可逆（结构可逆；已写入的 NULL billing_plan_id 行会在 SET NOT NULL 失败，需先清理）
-- ======================================================================

ALTER TABLE ai_billing_adjustment DROP CONSTRAINT fk_ai_billing_adjustment_charge;
ALTER TABLE ai_billing_adjustment ADD CONSTRAINT fk_ai_billing_adjustment_charge
    FOREIGN KEY (tenant_id, usage_charge_id)
    REFERENCES ai_usage_record(tenant_id, id)
    ON DELETE RESTRICT;

UPDATE ai_billing_charge SET billing_plan_id = 0 WHERE billing_plan_id IS NULL;
ALTER TABLE ai_billing_charge ALTER COLUMN billing_plan_id SET NOT NULL;

ALTER TABLE ai_billing_charge DROP CONSTRAINT fk_ai_billing_charge_usage;
ALTER TABLE ai_billing_charge ADD CONSTRAINT fk_ai_billing_charge_usage
    FOREIGN KEY (tenant_id, usage_ledger_id)
    REFERENCES ai_billing_charge(tenant_id, id)
    ON DELETE RESTRICT;