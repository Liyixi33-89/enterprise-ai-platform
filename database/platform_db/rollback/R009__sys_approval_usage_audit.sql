-- ======================================================================
-- Rollback for: V009__sys_approval_usage_audit.sql
-- 目标库: platform_db
-- 回滚档位: R-可逆
--
-- ⚠️ 手工执行，不由 Flyway 自动运行（Community 版无 U__，DEC-DB-001 §1.5）。
-- ⚠️ 不使用 CASCADE：依赖顺序若有误，DROP 会显式失败而非静默级联删除。
-- ⚠️ 本脚本只回滚「结构」。已写入的业务数据不可恢复（DB-013 §7.1）。
-- ======================================================================

BEGIN;

-- 扩展回滚（platform_db 当前未安装任何扩展，此段为占位）
-- DROP EXTENSION IF EXISTS pgcrypto;
-- DROP EXTENSION IF EXISTS pg_trgm;

-- 索引随表一并删除；显式列出便于审阅
-- DROP INDEX IF EXISTS idx_ai_approval_policy_status;
-- DROP INDEX IF EXISTS idx_ai_approval_run;
-- DROP INDEX IF EXISTS idx_ai_approval_pending;
-- DROP INDEX IF EXISTS idx_ai_approval_requester;
-- DROP INDEX IF EXISTS idx_ai_approval_decision_request;
-- DROP INDEX IF EXISTS idx_ai_usage_run;
-- DROP INDEX IF EXISTS idx_ai_usage_task;
-- DROP INDEX IF EXISTS idx_ai_usage_type;
-- DROP INDEX IF EXISTS idx_ai_usage_status;
-- DROP INDEX IF EXISTS idx_ai_price_lookup;
-- DROP INDEX IF EXISTS idx_ai_billing_plan_status;
-- DROP INDEX IF EXISTS idx_ai_billing_charge_usage;
-- DROP INDEX IF EXISTS idx_ai_billing_charge_plan;
-- DROP INDEX IF EXISTS idx_ai_billing_adjustment_charge;
-- DROP INDEX IF EXISTS idx_ai_audit_log_resource;
-- DROP INDEX IF EXISTS idx_ai_audit_log_actor;
-- DROP INDEX IF EXISTS idx_ai_audit_log_run;
-- DROP INDEX IF EXISTS idx_ai_audit_log_type;
-- DROP INDEX IF EXISTS idx_ai_audit_access_actor;
-- DROP INDEX IF EXISTS ix_ai_evaluation_job_task;
-- DROP INDEX IF EXISTS ix_ai_evaluation_job_status;

-- 表：按依赖逆序删除
DROP TABLE IF EXISTS ai_evaluation_job;
DROP TABLE IF EXISTS ai_evaluation_dataset;
DROP TABLE IF EXISTS ai_audit_access_record;
DROP TABLE IF EXISTS ai_audit_log;
DROP TABLE IF EXISTS ai_billing_adjustment;
DROP TABLE IF EXISTS ai_billing_charge;
DROP TABLE IF EXISTS ai_billing_plan;
DROP TABLE IF EXISTS ai_price_version;
DROP TABLE IF EXISTS ai_usage_record;
DROP TABLE IF EXISTS ai_approval_consumption;
DROP TABLE IF EXISTS ai_approval_decision;
DROP TABLE IF EXISTS ai_approval;
DROP TABLE IF EXISTS ai_approval_policy;

COMMIT;
