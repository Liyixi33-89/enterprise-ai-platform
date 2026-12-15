-- ======================================================================
-- Rollback for: V014__sys_file_object.sql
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
-- DROP INDEX IF EXISTS idx_platform_file_tenant_status;
-- DROP INDEX IF EXISTS idx_platform_file_tenant_category;
-- DROP INDEX IF EXISTS idx_platform_file_retention;
-- DROP INDEX IF EXISTS idx_file_version_file;
-- DROP INDEX IF EXISTS uk_storage_object_location;
-- DROP INDEX IF EXISTS idx_storage_object_version;
-- DROP INDEX IF EXISTS idx_upload_session_expire;
-- DROP INDEX IF EXISTS idx_storage_policy_category;

-- 表：按依赖逆序删除
DROP TABLE IF EXISTS platform_storage_policy;
DROP TABLE IF EXISTS platform_file_upload_session;
DROP TABLE IF EXISTS platform_storage_object;
DROP TABLE IF EXISTS platform_file_version;
DROP TABLE IF EXISTS platform_file;

COMMIT;
