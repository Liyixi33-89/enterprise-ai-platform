-- ======================================================================
-- Rollback for: V010__sys_integration.sql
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
-- DROP INDEX IF EXISTS ix_api_client_status;
-- DROP INDEX IF EXISTS ix_api_client_cred_client;
-- DROP INDEX IF EXISTS ix_api_client_cred_expiry;
-- DROP INDEX IF EXISTS ix_api_permission_scope_client;
-- DROP INDEX IF EXISTS ix_integration_connection_status;
-- DROP INDEX IF EXISTS ix_mcp_discovered_tool_review;
-- DROP INDEX IF EXISTS ix_external_call_record_time;
-- DROP INDEX IF EXISTS ix_external_call_record_client;
-- DROP INDEX IF EXISTS ix_external_call_record_run;
-- DROP INDEX IF EXISTS ix_external_call_record_unknown;

-- 表：按依赖逆序删除
DROP TABLE IF EXISTS external_call_record;
DROP TABLE IF EXISTS mcp_discovered_tool;
DROP TABLE IF EXISTS mcp_server_connection;
DROP TABLE IF EXISTS integration_connection_version;
DROP TABLE IF EXISTS integration_connection;
DROP TABLE IF EXISTS api_permission_scope;
DROP TABLE IF EXISTS api_client_credential;
DROP TABLE IF EXISTS api_client;

COMMIT;
