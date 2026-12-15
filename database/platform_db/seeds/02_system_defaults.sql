-- ======================================================================
-- platform_db / seeds / 02_system_defaults.sql
-- L2 平台默认种子（DB-013 §5.3）
--
-- 依据：
--   权限矩阵-PRD-FIX-002 §1「角色定义（7 个）」
--   → 该文明确「PRD-01 §7 PB-ROLE-001 定义 7 个内置角色，与本文一致」
--   DB-001 §6.5 sys_role.is_system 字段语义：「是否为平台初始化的系统内置角色」
--
-- ⚠️ 只登记「角色存在性」，不授予任何权限。
--    授权关系（sys_role_permission）由租户按需配置，禁止 seed 预置——
--    否则等于凭空固化一套权限矩阵，与 AUTH-SPEC-001 §8.4「默认拒绝」冲突。
--
-- ⚠️ 幂等：全部 ON CONFLICT DO NOTHING。
-- ⚠️ 不含 ai_*_version 记录（DB-013 §5.3 L4 禁止）。
--
-- ⚠️ 执行顺序：必须在 01_dictionary.sql **之后**执行。
--    本脚本依赖 01_dictionary.sql 创建的 sys_tenant(id = 0, code = '__SYSTEM__')
--    （sys_role.tenant_id 有 FK -> sys_tenant.id）。
--    Flyway 按文件名排序执行 R__ 脚本，dictionary < system_defaults，顺序天然正确。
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

-- 校验：
--   SELECT count(*) FROM sys_role WHERE tenant_id = 0 AND is_system;
--   期望：7
--   SELECT code FROM sys_role WHERE tenant_id = 0 ORDER BY code;
--   期望：AI_DEVELOPER, EMPLOYEE, KNOWLEDGE_ADMIN, OPS_OPERATOR,
--         PLATFORM_ADMIN, SECURITY_AUDITOR, TENANT_ADMIN