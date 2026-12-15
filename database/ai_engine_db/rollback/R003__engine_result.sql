-- ======================================================================
-- Rollback for: V003__engine_result.sql
-- 目标库: ai_engine_db
-- 回滚档位: R-可逆
--
-- ⚠️ 手工执行，不由迁移工具自动运行（DEC-DB-001 §1.5）。
-- ⚠️ 不使用 CASCADE：依赖顺序有误时应显式失败，而非静默级联删除。
-- ⚠️ 只回滚「结构」，已写入的业务数据不可恢复（DB-013 §7.1）。
-- ======================================================================

BEGIN;

-- pgvector 扩展：通常由 DBA 统一管理，默认不随迁移删除。
-- 如需彻底清理，取消下一行注释（会影响同实例其他库）。
-- DROP EXTENSION IF EXISTS vector;

-- 索引随表删除；列出便于审阅
-- DROP INDEX IF EXISTS ix_agent_execution_step_tool;
-- DROP INDEX IF EXISTS ix_evaluation_result_job;
-- DROP INDEX IF EXISTS ix_evaluation_result_metric;

-- 表：按依赖逆序删除
DROP TABLE IF EXISTS evaluation_result;
DROP TABLE IF EXISTS agent_execution_step;
DROP TABLE IF EXISTS workflow_node_execution;
DROP TABLE IF EXISTS workflow_execution;
DROP TABLE IF EXISTS tool_execution;
DROP TABLE IF EXISTS agent_execution;

COMMIT;
