-- ======================================================================
-- Rollback for: V016__create_roles_and_grants.sql
-- 目标库: platform_db（角色为 PostgreSQL 集群级对象）
-- 回滚档位: R-可逆（仅权限与角色；不含业务数据）
--
-- ⚠️ 手工执行，不由 Flyway 自动运行（Community 版无 U__，DEC-DB-001 §1.5）。
-- ⚠️ 角色可能被其他库复用，DROP ROLE 前先确认无依赖（DEFAULT PRIVILEGES / 权限）。
-- ======================================================================

BEGIN;

-- 1) 撤销默认权限（避免残留 ALTER DEFAULT PRIVILEGES）
ALTER DEFAULT PRIVILEGES FOR ROLE platform_owner_role IN SCHEMA public
    REVOKE SELECT, INSERT, UPDATE, DELETE ON TABLES FROM platform_app_role;
ALTER DEFAULT PRIVILEGES FOR ROLE platform_owner_role IN SCHEMA public
    REVOKE USAGE, SELECT ON SEQUENCES FROM platform_app_role;
ALTER DEFAULT PRIVILEGES FOR ROLE platform_owner_role IN SCHEMA public
    REVOKE SELECT ON TABLES FROM platform_readonly_role;
ALTER DEFAULT PRIVILEGES FOR ROLE platform_owner_role IN SCHEMA public
    REVOKE SELECT ON SEQUENCES FROM platform_readonly_role;

-- 2) 撤销对象权限
REVOKE ALL ON ALL TABLES IN SCHEMA public FROM platform_app_role;
REVOKE ALL ON ALL SEQUENCES IN SCHEMA public FROM platform_app_role;
REVOKE ALL ON ALL TABLES IN SCHEMA public FROM platform_readonly_role;
REVOKE ALL ON ALL SEQUENCES IN SCHEMA public FROM platform_readonly_role;
REVOKE USAGE ON SCHEMA public FROM platform_app_role;
REVOKE USAGE ON SCHEMA public FROM platform_readonly_role;

-- 3) 恢复 schema 默认状态（PUBLIC 有 CREATE 权，PostgreSQL 默认）
GRANT CREATE ON SCHEMA public TO PUBLIC;
GRANT USAGE ON SCHEMA public TO PUBLIC;
ALTER SCHEMA public OWNER TO postgres;

-- 4) 撤销 CONNECT 授权
REVOKE CONNECT ON DATABASE platform_db FROM platform_app_role;
REVOKE CONNECT ON DATABASE platform_db FROM platform_readonly_role;
GRANT CONNECT ON DATABASE platform_db TO PUBLIC;

-- 5) 删除角色（先确认无对象依赖）
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'platform_app_role') THEN
        DROP ROLE platform_app_role;
    END IF;
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'platform_readonly_role') THEN
        DROP ROLE platform_readonly_role;
    END IF;
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'platform_owner_role') THEN
        DROP ROLE platform_owner_role;
    END IF;
END $$;

COMMIT;