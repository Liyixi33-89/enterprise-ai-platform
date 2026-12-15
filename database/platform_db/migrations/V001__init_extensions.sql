-- ======================================================================
-- Flyway migration: V001__init_extensions.sql
-- 目标库: platform_db
-- 来源: platform_db/ddl/00_extensions.sql
-- 
--
-- ⚠️ 本脚本不含 IF NOT EXISTS（DB-013 §6.4：迁移失败必须暴露）。
--   例外：CREATE EXTENSION IF NOT EXISTS 保留（扩展无序号，且可能被 DBA 预装）。
-- ⚠️ Flyway 引擎版本待 M0.1 兼容验证后锁定（DB13-DEC-002）。
--    脚本内容不受引擎版本影响。
-- ======================================================================
DO $$
BEGIN
    RAISE NOTICE 'platform_db: no extensions required at this stage';
END $$;
