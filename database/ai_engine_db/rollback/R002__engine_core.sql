-- ======================================================================
-- Rollback for: V002__engine_core.sql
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

-- 表：按依赖逆序删除
DROP TABLE IF EXISTS engine_event;
DROP TABLE IF EXISTS engine_checkpoint;
DROP TABLE IF EXISTS engine_attempt;
DROP TABLE IF EXISTS engine_step;
DROP TABLE IF EXISTS engine_execution;

COMMIT;
