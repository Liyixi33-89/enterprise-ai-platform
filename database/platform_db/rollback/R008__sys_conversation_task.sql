-- ======================================================================
-- Rollback for: V008__sys_conversation_task.sql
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
-- DROP INDEX IF EXISTS idx_ai_conversation_owner;
-- DROP INDEX IF EXISTS idx_ai_conversation_status;
-- DROP INDEX IF EXISTS uk_ai_message_client_id;
-- DROP INDEX IF EXISTS idx_ai_message_conversation;
-- DROP INDEX IF EXISTS idx_ai_message_run;
-- DROP INDEX IF EXISTS idx_platform_task_owner;
-- DROP INDEX IF EXISTS idx_platform_task_status;
-- DROP INDEX IF EXISTS idx_platform_task_conversation;
-- DROP INDEX IF EXISTS idx_platform_run_task;
-- DROP INDEX IF EXISTS idx_platform_run_conversation;
-- DROP INDEX IF EXISTS idx_platform_run_owner;
-- DROP INDEX IF EXISTS idx_platform_run_target;
-- DROP INDEX IF EXISTS idx_platform_run_projection_projection_status;

-- 表：按依赖逆序删除
DROP TABLE IF EXISTS platform_run_projection;
DROP TABLE IF EXISTS platform_run;
DROP TABLE IF EXISTS platform_task;
DROP TABLE IF EXISTS ai_message;
DROP TABLE IF EXISTS ai_conversation;

COMMIT;
