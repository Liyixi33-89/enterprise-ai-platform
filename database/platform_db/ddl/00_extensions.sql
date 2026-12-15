-- ======================================================================
-- platform_db / 00_extensions.sql
-- 扩展安装（必须最先执行）
--
-- 依据：ADR-203「pgvector 只装在 engine 库」
--      DB-013 §5.2 初始化顺序第 3 步
-- ======================================================================

-- platform_db 当前 106 表 DDL 未使用 vector 类型，故不安装 pgvector。
-- 若后续需要（如平台侧做轻量语义检索），在此新增，并同步更新 DB-013。

-- uuid 类型为 PostgreSQL 内置（无需扩展），DDL 中 UUID 列可直接使用。

-- 仅安装通用工具扩展（按需启用，注释保持默认关闭）：
-- CREATE EXTENSION IF NOT EXISTS "pgcrypto";   -- gen_random_uuid() 等
-- CREATE EXTENSION IF NOT EXISTS "pg_trgm";    -- 模糊搜索/ILIKE 加速

DO $$
BEGIN
    RAISE NOTICE 'platform_db: no extensions required at this stage';
END $$;