-- ======================================================================
-- Rollback for: V019__add_budget_bill_correction_tables.sql
-- 目标库: platform_db
-- 回滚档位: R-可逆（新增表结构可逆；已有业务数据随表删除）
-- ======================================================================

DROP INDEX IF EXISTS idx_ai_bill_reconciliation_open;
DROP INDEX IF EXISTS idx_ai_bill_reconciliation_import;
DROP TABLE IF EXISTS ai_bill_reconciliation;

DROP INDEX IF EXISTS idx_ai_bill_record_occurred;
DROP INDEX IF EXISTS idx_ai_bill_record_import;
DROP TABLE IF EXISTS ai_bill_record;

DROP INDEX IF EXISTS idx_ai_bill_import_provider;
DROP TABLE IF EXISTS ai_bill_import;

DROP INDEX IF EXISTS idx_ai_usage_correction_usage;
DROP TABLE IF EXISTS ai_usage_correction;

DROP INDEX IF EXISTS idx_ai_budget_settlement_usage;
DROP TABLE IF EXISTS ai_budget_settlement;

DROP INDEX IF EXISTS idx_ai_budget_reservation_account;
DROP INDEX IF EXISTS idx_ai_budget_reservation_run;
DROP TABLE IF EXISTS ai_budget_reservation;

DROP INDEX IF EXISTS idx_ai_budget_account_scope;
DROP TABLE IF EXISTS ai_budget_account;