-- ======================================================================
-- Rollback for: V002__sys_identity.sql
-- 目标库: platform_db
-- 回滚档位: R-可逆
--
-- ⚠️ 手工执行，不由 Flyway 自动运行（Community 版无 U__，DEC-DB-001 §1.5）。
-- ⚠️ 不使用 CASCADE：依赖顺序若有误，DROP 会显式失败而非静默级联删除。
-- ⚠️ 本脚本只回滚「结构」。已写入的业务数据不可恢复（DB-013 §7.1）。
-- ======================================================================

BEGIN;

-- 扩展回滚（platform_db 当前未安装任何扩展，此段为占位）
-- DROP EXTENSION IF EXISTS pgcrypto;
-- DROP EXTENSION IF EXISTS pg_trgm;

-- 索引随表一并删除；显式列出便于审阅
-- DROP INDEX IF EXISTS uk_sys_user_username;
-- DROP INDEX IF EXISTS idx_sys_user_status;
-- DROP INDEX IF EXISTS idx_sys_user_created_at;
-- DROP INDEX IF EXISTS uk_sys_organization_tenant_code;
-- DROP INDEX IF EXISTS idx_sys_organization_parent;
-- DROP INDEX IF EXISTS idx_sys_organization_tenant_status;
-- DROP INDEX IF EXISTS uk_sys_user_organization_membership;
-- DROP INDEX IF EXISTS uk_sys_user_primary_organization;
-- DROP INDEX IF EXISTS idx_sys_user_organization_org;
-- DROP INDEX IF EXISTS uk_sys_role_tenant_code;
-- DROP INDEX IF EXISTS idx_sys_role_tenant_status;
-- DROP INDEX IF EXISTS ix_sys_permission_resource;
-- DROP INDEX IF EXISTS idx_sys_permission_resource_action;
-- DROP INDEX IF EXISTS idx_sys_permission_tenant_status;
-- DROP INDEX IF EXISTS uk_sys_user_role_membership;
-- DROP INDEX IF EXISTS idx_sys_user_role_role;
-- DROP INDEX IF EXISTS uk_sys_role_permission_binding;
-- DROP INDEX IF EXISTS idx_sys_role_permission_permission;

-- DROP INDEX IF EXISTS uk_sys_user_email;
-- DROP INDEX IF EXISTS idx_sys_tenant_member_user;
-- DROP INDEX IF EXISTS idx_sys_tenant_member_tenant_status;
-- DROP INDEX IF EXISTS uk_sys_member_invitation_pending_email;
-- DROP INDEX IF EXISTS idx_sys_member_invitation_tenant_status;
-- DROP INDEX IF EXISTS idx_sys_member_invitation_expires;

-- 表：按依赖逆序删除
DROP TABLE IF EXISTS sys_role_permission;
DROP TABLE IF EXISTS sys_user_role;
DROP TABLE IF EXISTS sys_permission;
DROP TABLE IF EXISTS sys_role;
DROP TABLE IF EXISTS sys_user_organization;
DROP TABLE IF EXISTS sys_member_invitation;
DROP TABLE IF EXISTS sys_tenant_member;
DROP TABLE IF EXISTS sys_organization;
DROP TABLE IF EXISTS sys_user;
DROP TABLE IF EXISTS sys_tenant;

COMMIT;
