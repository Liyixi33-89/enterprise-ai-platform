-- ======================================================================
-- ai_engine_db / seeds / 01_dictionary.sql
-- L1 字典与枚举种子（DB-013 §5.3）
--
-- 幂等：INSERT ... ON CONFLICT DO NOTHING
-- ======================================================================

-- ⚠️ 本文件当前**不含数据**。原因：
--   1. engine 侧状态枚举由表 CHECK 约束表达，无独立字典表。
--   2. Execution 类型（AGENT_RUN/WORKFLOW_RUN/DOCUMENT_PROCESSING/INDEX_BUILD/
--      INDEX_DELETE/EVALUATION_RUN）见 ARCH-003 §5.3，由 CHECK 承载。
--
-- 待补（M2 阶段）：
--   - 如有 Runtime Capability 版本表，在此初始化基线版本

DO $$
BEGIN
    RAISE NOTICE 'ai_engine_db seeds: dictionary placeholder (see file header)';
END $$;