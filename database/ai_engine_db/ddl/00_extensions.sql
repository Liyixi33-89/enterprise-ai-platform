-- ======================================================================
-- ai_engine_db / 00_extensions.sql
-- 扩展安装（必须最先执行）
--
-- 依据：ADR-203「pgvector 只装在 engine 库」
--      DB-013 §5.2 初始化顺序第 3 步
--      ARCH-003 §9 Embedding / Retrieval / RAG
-- ======================================================================

-- pgvector：向量存储与 ANN 检索（ARCH-003 §2.1 技术选型）
-- ⚠️ 若部署环境不提供 pgvector，此步失败 → 必须 FAIL 而非跳过
CREATE EXTENSION IF NOT EXISTS vector;

-- uuid 类型为 PostgreSQL 内置（无需扩展）。

DO $$
BEGIN
    RAISE NOTICE 'ai_engine_db: pgvector (vector) installed';
END $$;

-- 校验（C1 检查项之一）
-- SELECT extname, extversion FROM pg_extension WHERE extname = 'vector';