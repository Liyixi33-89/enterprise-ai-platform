-- ======================================================================
-- Rollback for: V004__sys_config_model.sql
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
-- DROP INDEX IF EXISTS idx_ai_provider_status;
-- DROP INDEX IF EXISTS idx_ai_api_key_provider_status;
-- DROP INDEX IF EXISTS idx_ai_api_key_expiration;
-- DROP INDEX IF EXISTS idx_ai_model_config_provider;
-- DROP INDEX IF EXISTS idx_ai_model_config_type;
-- DROP INDEX IF EXISTS idx_ai_model_version_status;
-- DROP INDEX IF EXISTS idx_ai_model_route_status;

-- 表：按依赖逆序删除
DROP TABLE IF EXISTS ai_model_route;
DROP TABLE IF EXISTS ai_model_version;
DROP TABLE IF EXISTS ai_model_config;
DROP TABLE IF EXISTS ai_api_key;
DROP TABLE IF EXISTS ai_provider_config;

COMMIT;
