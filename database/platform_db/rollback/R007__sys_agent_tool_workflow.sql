-- ======================================================================
-- Rollback for: V007__sys_agent_tool_workflow.sql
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
-- DROP INDEX IF EXISTS idx_agent_tool_binding_tool;
-- DROP INDEX IF EXISTS idx_ai_workflow_node_version;
-- DROP INDEX IF EXISTS idx_ai_workflow_edge_source;
-- DROP INDEX IF EXISTS idx_ai_workflow_edge_target;
-- DROP INDEX IF EXISTS ix_ai_agent_knowledge_kb;

-- 表：按依赖逆序删除
DROP TABLE IF EXISTS ai_agent_knowledge;
DROP TABLE IF EXISTS ai_workflow_edge;
DROP TABLE IF EXISTS ai_workflow_node;
DROP TABLE IF EXISTS ai_workflow_version;
DROP TABLE IF EXISTS ai_workflow_config;
DROP TABLE IF EXISTS ai_agent_tool;
DROP TABLE IF EXISTS ai_tool_version;
DROP TABLE IF EXISTS ai_tool_config;
DROP TABLE IF EXISTS ai_agent_version;
DROP TABLE IF EXISTS ai_agent_config;

COMMIT;
