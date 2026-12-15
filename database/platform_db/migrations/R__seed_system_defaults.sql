-- ======================================================================
-- Flyway Repeatable migration: R__seed_system_defaults.sql
-- 目标库: platform_db
-- 来源: platform_db/seeds/02_system_defaults.sql
--
-- Repeatable（R__）：内容变更时 Flyway 会重新执行。
-- 必须幂等（INSERT ... ON CONFLICT DO NOTHING）。
-- 不得包含 ai_*_version 业务配置记录（ADR-205 版本不可变）。
-- ======================================================================

BEGIN;

-- ---------- 7 个内置角色（tenant_id = 0 平台模板） ----------
-- 角色代码与名称严格取自 权限矩阵-PRD-FIX-002 §1 表格。

INSERT INTO sys_role (tenant_id, code, name, description, is_system, status)
VALUES
    (0, 'PLATFORM_ADMIN', '平台管理员',
     '平台配置、租户、全局政策；跨租户业务数据须 Break-glass', TRUE, 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;

INSERT INTO sys_role (tenant_id, code, name, description, is_system, status)
VALUES
    (0, 'TENANT_ADMIN', '企业管理员',
     '本企业用户/角色/资源/配额；不自动拥有员工私有会话读取权', TRUE, 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;

INSERT INTO sys_role (tenant_id, code, name, description, is_system, status)
VALUES
    (0, 'AI_DEVELOPER', 'AI 开发者',
     'Agent/Tool/Prompt/Workflow；只能操作被授权资源，不得自审批', TRUE, 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;

INSERT INTO sys_role (tenant_id, code, name, description, is_system, status)
VALUES
    (0, 'KNOWLEDGE_ADMIN', '知识管理员',
     '知识库/文档/索引；不能绕过文档 ACL', TRUE, 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;

INSERT INTO sys_role (tenant_id, code, name, description, is_system, status)
VALUES
    (0, 'EMPLOYEE', '普通员工',
     '已发布应用、私有会话；不得访问未授权应用与知识库', TRUE, 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;

INSERT INTO sys_role (tenant_id, code, name, description, is_system, status)
VALUES
    (0, 'OPS_OPERATOR', '运维人员',
     '监控、告警、恢复、死信重放；不读取任何业务正文', TRUE, 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;

INSERT INTO sys_role (tenant_id, code, name, description, is_system, status)
VALUES
    (0, 'SECURITY_AUDITOR', '安全审计人员',
     '审计记录、安全事件、合规检查；默认只读元数据', TRUE, 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;

COMMIT;