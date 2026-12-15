-- ======================================================================
-- Rollback for: R__seed_system_defaults.sql
-- 目标库: platform_db
-- 回滚档位: R-可逆（仅删除种子行，不删表）
--
-- ⚠️ 手工执行。执行前确认无租户已引用这些内置角色。
-- ⚠️ sys_role_permission / sys_user_role 若有引用，须先清理（FK RESTRICT）。
-- ======================================================================

BEGIN;

-- 仅删除平台内置角色（tenant_id = 0 且 is_system = TRUE），
-- 不触碰任何租户自定义角色。
DELETE FROM sys_role
WHERE tenant_id = 0
  AND is_system = TRUE
  AND code IN (
    'PLATFORM_ADMIN',
    'TENANT_ADMIN',
    'AI_DEVELOPER',
    'KNOWLEDGE_ADMIN',
    'EMPLOYEE',
    'OPS_OPERATOR',
    'SECURITY_AUDITOR'
  );

COMMIT;

-- 校验：SELECT count(*) FROM sys_role WHERE tenant_id = 0 AND is_system;  -- 期望 0