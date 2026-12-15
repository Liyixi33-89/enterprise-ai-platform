-- ======================================================================
-- Flyway migration: V001__init_extensions.sql
-- 目标库: ai_engine_db
-- 来源: ai_engine_db/ddl/00_extensions.sql
--
-- ⚠️ Flyway 引擎版本待 M0.1 兼容验证后锁定（DB13-DEC-002）。
-- ======================================================================
CREATE EXTENSION IF NOT EXISTS vector;

-- uuid 类型为 PostgreSQL 内置（无需扩展）。

DO $$
BEGIN
    RAISE NOTICE 'ai_engine_db: pgvector (vector) installed';
END $$;

-- 校验（C1 检查项之一）
-- SELECT extname, extversion FROM pg_extension WHERE extname = 'vector';
