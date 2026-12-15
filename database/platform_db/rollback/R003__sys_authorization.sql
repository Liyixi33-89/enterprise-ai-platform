-- ======================================================================
-- Rollback for: V003__sys_authorization.sql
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
-- DROP INDEX IF EXISTS idx_auth_session_user_status;
-- DROP INDEX IF EXISTS idx_auth_session_expiry;
-- DROP INDEX IF EXISTS idx_auth_session_last_active;
-- DROP INDEX IF EXISTS uk_auth_refresh_token_one_active_per_session;
-- DROP INDEX IF EXISTS idx_auth_refresh_token_family;
-- DROP INDEX IF EXISTS idx_auth_refresh_token_session;
-- DROP INDEX IF EXISTS idx_auth_refresh_token_expiry;
-- DROP INDEX IF EXISTS uk_sys_resource_acl_binding;
-- DROP INDEX IF EXISTS idx_sys_resource_acl_resource;
-- DROP INDEX IF EXISTS idx_sys_resource_acl_subject;
-- DROP INDEX IF EXISTS idx_sys_resource_acl_permission;
-- DROP INDEX IF EXISTS idx_auth_delegation_user;
-- DROP INDEX IF EXISTS idx_auth_delegation_run;
-- DROP INDEX IF EXISTS idx_auth_delegation_expiry;
-- DROP INDEX IF EXISTS idx_auth_delegation_revocation_retention;

-- 表：按依赖逆序删除
DROP TABLE IF EXISTS auth_delegation_revocation;
DROP TABLE IF EXISTS auth_delegation_issuance;
DROP TABLE IF EXISTS sys_resource_acl;
DROP TABLE IF EXISTS auth_refresh_token;
DROP TABLE IF EXISTS auth_session;

COMMIT;
