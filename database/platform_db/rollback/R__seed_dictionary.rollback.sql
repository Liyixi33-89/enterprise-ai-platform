-- ======================================================================
-- Rollback for: R__seed_dictionary.sql
-- 目标库: platform_db
-- 回滚档位: R-可逆（仅删除种子行，不删表）
--
-- ⚠️ 手工执行。执行前确认无租户已引用这些动作码。
-- ⚠️ sys_permission 有 FK 到 sys_tenant，须先删子表记录再删系统租户。
-- ======================================================================

BEGIN;

-- 1. 删除平台内置动作（tenant_id = 0）
DELETE FROM sys_permission WHERE tenant_id = 0;

-- 2. 删除系统租户
--    仅当无其他表引用 tenant_id = 0 时才可执行；否则先清理引用。
DELETE FROM sys_tenant WHERE id = 0 AND code = '__SYSTEM__';

COMMIT;

-- 校验：SELECT count(*) FROM sys_permission WHERE tenant_id = 0;  -- 期望 0