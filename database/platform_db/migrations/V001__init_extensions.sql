-- ======================================================================
-- Flyway migration: V001__init_extensions.sql
-- 目标库: platform_db
-- 来源: platform_db/ddl/00_extensions.sql
--
-- ⚠️ Flyway 引擎版本待 M0.1 兼容验证后锁定（DB13-DEC-002）。
-- ======================================================================
DO $$
BEGIN
    RAISE NOTICE 'platform_db: no extensions required at this stage';
END $$;
