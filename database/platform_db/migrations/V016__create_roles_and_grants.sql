-- ======================================================================
-- Flyway migration: V016__create_roles_and_grants.sql
-- 目标库: platform_db
-- 依据: ADR-203 §5.1/§5.2/§5.3 + DB-013 §5.2（初始化顺序第 1-2 步）
--
-- ⚠️ 说明：账号/角色创建在 PostgreSQL 中是**集群级**（CREATE ROLE），
--    Flyway 只在 platform_db 上执行本脚本；角色是幂等的（IF NOT EXISTS）。
--    本脚本只创建 platform_db 侧角色；ai_engine_db 侧角色由 Python Alembic /
--    运维脚本创建（M6 归属，见 DB-013 §5.2 的 engine_owner_role 等）。
--
--    库名用 current_database() 动态取（CI/IT 库名可能不同，如 platform_it_db）。
--
-- 角色（ADR-203 §5.1）:
--   platform_owner_role  - platform_db 对象管理与迁移（NOLOGIN，不得作为应用账号）
--   platform_app_role    - Java 应用运行（LOGIN，DML，无 DDL）
--   platform_readonly_role - 受控只读运维/分析（LOGIN，SELECT）
--
-- 硬约束（ADR-203 §5.2）:
--   - 应用账号不得是超级用户
--   - 应用账号不得拥有 ai_engine_db 的 CONNECT 权限
--   - 迁移账号不得作为长期运行账号使用
--   - 密码不得硬编码（本脚本不设密码，由秘密管理系统/部署时 ALTER ROLE ... PASSWORD 设置）
-- ======================================================================

-- 1) 角色（集群级，幂等）
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'platform_owner_role') THEN
        CREATE ROLE platform_owner_role NOLOGIN;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'platform_app_role') THEN
        CREATE ROLE platform_app_role LOGIN;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'platform_readonly_role') THEN
        CREATE ROLE platform_readonly_role LOGIN;
    END IF;
END $$;

-- 2) 对象所有权（owner 角色拥有 schema 内对象；应用账号只做 DML）
--    注意：owner 角色 NOLOGIN，用于对象归属标记（迁移由平台管理员执行）。
--    public schema 的 CREATE 权收回 PUBLIC，避免应用账号建表（ADR-203 §5.2）。
REVOKE CREATE ON SCHEMA public FROM PUBLIC;

ALTER SCHEMA public OWNER TO platform_owner_role;

-- 3) 连接权限（ADR-203 §5.2：应用账号不得拥有对方 Database 的 CONNECT）
DO $$
DECLARE
    db text := current_database();
BEGIN
    EXECUTE format('REVOKE CONNECT ON DATABASE %I FROM PUBLIC', db);
    EXECUTE format('REVOKE CONNECT ON DATABASE %I FROM platform_app_role', db);
    EXECUTE format('REVOKE CONNECT ON DATABASE %I FROM platform_readonly_role', db);
    EXECUTE format('GRANT CONNECT ON DATABASE %I TO platform_app_role', db);
    EXECUTE format('GRANT CONNECT ON DATABASE %I TO platform_readonly_role', db);
END $$;

-- 4) schema 使用权
GRANT USAGE ON SCHEMA public TO platform_app_role;
GRANT USAGE ON SCHEMA public TO platform_readonly_role;

-- 5) 对象权限（DML 无 DDL；只读仅 SELECT）
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO platform_app_role;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO platform_app_role;
GRANT SELECT ON ALL TABLES IN SCHEMA public TO platform_readonly_role;
GRANT SELECT ON ALL SEQUENCES IN SCHEMA public TO platform_readonly_role;

-- 6) 未来新增表/序列的默认权限（ALTER DEFAULT PRIVILEGES）
ALTER DEFAULT PRIVILEGES FOR ROLE platform_owner_role IN SCHEMA public
    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO platform_app_role;
ALTER DEFAULT PRIVILEGES FOR ROLE platform_owner_role IN SCHEMA public
    GRANT USAGE, SELECT ON SEQUENCES TO platform_app_role;
ALTER DEFAULT PRIVILEGES FOR ROLE platform_owner_role IN SCHEMA public
    GRANT SELECT ON TABLES TO platform_readonly_role;
ALTER DEFAULT PRIVILEGES FOR ROLE platform_owner_role IN SCHEMA public
    GRANT SELECT ON SEQUENCES TO platform_readonly_role;