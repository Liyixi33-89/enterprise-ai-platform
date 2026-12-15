-- ======================================================================
-- Flyway Repeatable migration: R__seed_dictionary.sql
-- 目标库: ai_engine_db
-- 来源: ai_engine_db/seeds/01_dictionary.sql
--
-- Repeatable（R__）：内容变更时 Flyway 会重新执行。
-- 必须幂等（INSERT ... ON CONFLICT DO NOTHING）。
-- 禁止包含 ai_*_version 业务配置记录（ADR-205 版本不可变）。
-- ======================================================================
DO $$
BEGIN
    RAISE NOTICE 'ai_engine_db seeds: dictionary placeholder (see file header)';
END $$;
