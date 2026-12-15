-- ======================================================================
-- Rollback for: V011__sys_operations.sql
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
-- DROP INDEX IF EXISTS ix_ops_alert_instance_status;
-- DROP INDEX IF EXISTS ix_ops_alert_instance_firing;
-- DROP INDEX IF EXISTS uk_ops_alert_instance_active;
-- DROP INDEX IF EXISTS ix_ops_incident_status;
-- DROP INDEX IF EXISTS ix_ops_notification_delivery_pending;

-- 表：按依赖逆序删除
DROP TABLE IF EXISTS ops_notification_delivery;
DROP TABLE IF EXISTS ops_notification_policy;
DROP TABLE IF EXISTS ops_incident_alert_link;
DROP TABLE IF EXISTS ops_incident;
DROP TABLE IF EXISTS ops_alert_event;
DROP TABLE IF EXISTS ops_alert_instance;
DROP TABLE IF EXISTS ops_alert_rule_version;
DROP TABLE IF EXISTS ops_alert_rule;
DROP TABLE IF EXISTS ops_slo_definition;
DROP TABLE IF EXISTS ops_sli_definition;
DROP TABLE IF EXISTS ops_service_metadata;

COMMIT;
