-- ======================================================================
-- platform_db / seeds / 01_dictionary.sql
-- L1 字典种子：系统租户 + 统一 Action Registry（DB-013 §5.3）
--
-- 来源：docs/01-产品需求/AUTH-SPEC-001 §14.1~§14.7（脚本机械生成）
-- 生成时间：2026-12-15
-- 动作总数：136   资源类型：31
--
-- ⚠️ 本文件由脚本生成，禁止手工编辑。修改须先改 AUTH-SPEC-001 §14 后重新生成。
-- ⚠️ §14.8「统一动作的边界」为说明性内容，已排除。
-- ⚠️ 只登记「第 1 列为动作码」的表格行；备注列中的码是别名说明，不注册。
-- ⚠️ 只登记动作码存在性，不授予任何角色或 ACL。
-- ⚠️ 幂等：全部 ON CONFLICT DO NOTHING。
-- ======================================================================

BEGIN;

-- ---------- 系统租户（id=0，承载平台内置动作模板） ----------
-- 为什么需要：sys_permission.tenant_id NOT NULL 且 FK -> sys_tenant(id)。
-- 平台内置动作共享给全租户，必须以某个 tenant 行承载，约定 id = 0。
INSERT INTO sys_tenant (
    id, code, name, contact_name, contact_email,
    tenant_type, default_timezone, created_by, status, policy_json
)
VALUES (
    0, '__SYSTEM__', 'Platform Builtin', 'Platform', 'platform@internal.local',
    'ENTERPRISE', 'UTC', 0, 'ACTIVE', '{}'::jsonb
)
ON CONFLICT (id) DO NOTHING;

-- 对齐 IDENTITY 序列，避免后续正常租户插入撞 0 之后的主键
SELECT setval(pg_get_serial_sequence('sys_tenant', 'id'),
              GREATEST((SELECT COALESCE(MAX(id), 0) FROM sys_tenant), 1), true)
WHERE EXISTS (SELECT 1 FROM sys_tenant WHERE id = 0);

-- ---------- platform（1 个） ----------
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'platform:view', '查看平台信息', 'view', 'platform', 'LOW', '查看平台信息', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;

-- ---------- tenant（5 个） ----------
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'tenant:view', '查看租户', 'view', 'tenant', 'LOW', '查看租户', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'tenant:create', '创建租户', 'create', 'tenant', 'HIGH', '创建租户', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'tenant:update', '修改租户', 'update', 'tenant', 'HIGH', '修改租户', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'tenant:disable', '停用租户', 'disable', 'tenant', 'HIGH', '停用租户', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'tenant:delete', '删除租户', 'delete', 'tenant', 'CRITICAL', '删除租户', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;

-- ---------- user（4 个） ----------
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'user:view', '查看用户', 'view', 'user', 'LOW', '查看用户', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'user:create', '创建用户', 'create', 'user', 'MEDIUM', '创建用户', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'user:update', '修改用户', 'update', 'user', 'MEDIUM', '修改用户', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'user:disable', '停用用户', 'disable', 'user', 'HIGH', '停用用户', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;

-- ---------- member（4 个） ----------
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'member:view', '查看租户成员', 'view', 'member', 'LOW', '查看租户成员', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'member:invite', '邀请租户成员', 'invite', 'member', 'HIGH', '邀请租户成员', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'member:disable', '停用租户成员', 'disable', 'member', 'HIGH', '停用租户成员', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'member:remove', '移除租户成员', 'remove', 'member', 'HIGH', '移除租户成员', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;

-- ---------- role（5 个） ----------
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'role:view', '查看角色', 'view', 'role', 'LOW', '查看角色', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'role:create', '创建角色', 'create', 'role', 'HIGH', '创建角色', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'role:update', '修改角色', 'update', 'role', 'HIGH', '修改角色', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'role:grant', '授予角色', 'grant', 'role', 'CRITICAL', '授予角色', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'role:revoke', '撤销角色', 'revoke', 'role', 'HIGH', '撤销角色', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;

-- ---------- permission（2 个） ----------
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'permission:grant', '授予权限', 'grant', 'permission', 'CRITICAL', '授予权限', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'permission:revoke', '撤销权限', 'revoke', 'permission', 'HIGH', '撤销权限', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;

-- ---------- audit（2 个） ----------
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'audit:view', '查看审计', 'view', 'audit', 'MEDIUM', '查看审计', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'audit:export', '导出审计数据', 'export', 'audit', 'HIGH', '导出审计数据', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;

-- ---------- provider（5 个） ----------
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'provider:view', '查看 Provider', 'view', 'provider', 'LOW', '查看 Provider', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'provider:create', '创建 Provider', 'create', 'provider', 'HIGH', '创建 Provider', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'provider:update', '修改 Provider', 'update', 'provider', 'HIGH', '修改 Provider', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'provider:disable', '停用 Provider', 'disable', 'provider', 'HIGH', '停用 Provider', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'provider:manage_secret', '管理 Provider 凭据', 'manage_secret', 'provider', 'CRITICAL', '管理 Provider 凭据', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;

-- ---------- model（4 个） ----------
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'model:view', '查看模型', 'view', 'model', 'LOW', '查看模型', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'model:create', '创建模型', 'create', 'model', 'MEDIUM', '创建模型', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'model:update', '修改模型', 'update', 'model', 'MEDIUM', '修改模型', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'model:use', '使用模型', 'use', 'model', 'MEDIUM', '使用模型', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;

-- ---------- model_version（2 个） ----------
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'model_version:publish', '发布模型版本', 'publish', 'model_version', 'HIGH', '发布模型版本', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'model_version:disable', '停用模型版本', 'disable', 'model_version', 'HIGH', '停用模型版本', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;

-- ---------- prompt（13 个） ----------
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'prompt:view', '查看 Prompt 元数据', 'view', 'prompt', 'LOW', '查看 Prompt 元数据', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'prompt:view_content', '查看模板正文', 'view_content', 'prompt', 'MEDIUM', '查看模板正文', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'prompt:create', '创建 Prompt', 'create', 'prompt', 'LOW', '创建 Prompt', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'prompt:update', '修改草稿', 'update', 'prompt', 'MEDIUM', '修改草稿', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'prompt:copy', '复制 Prompt', 'copy', 'prompt', 'LOW', '复制 Prompt', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'prompt:test', '测试 Prompt', 'test', 'prompt', 'MEDIUM', '测试 Prompt', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'prompt:publish', '发布 Prompt Version', 'publish', 'prompt', 'HIGH', '发布 Prompt Version', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'prompt:disable', '停用 Prompt', 'disable', 'prompt', 'HIGH', '停用 Prompt', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'prompt:rollback', '回滚发布引用', 'rollback', 'prompt', 'HIGH', '回滚发布引用', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'prompt:use', '生产运行使用', 'use', 'prompt', 'MEDIUM', '生产运行使用', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'prompt:archive', '归档 Prompt', 'archive', 'prompt', 'LOW', '归档 Prompt', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'prompt:delete', '删除允许删除的草稿', 'delete', 'prompt', 'HIGH', '删除允许删除的草稿', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'prompt:view_trace', '查看 Prompt 调用 Trace', 'view_trace', 'prompt', 'MEDIUM', '查看 Prompt 调用 Trace', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;

-- ---------- knowledge_base（6 个） ----------
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'knowledge_base:view', '查看知识库', 'view', 'knowledge_base', 'LOW', '查看知识库', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'knowledge_base:create', '创建知识库', 'create', 'knowledge_base', 'LOW', '创建知识库', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'knowledge_base:update', '修改知识库', 'update', 'knowledge_base', 'MEDIUM', '修改知识库', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'knowledge_base:disable', '停用知识库', 'disable', 'knowledge_base', 'HIGH', '停用知识库', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'knowledge_base:delete', '删除知识库', 'delete', 'knowledge_base', 'CRITICAL', '删除知识库', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'knowledge_base:manage_acl', '管理知识库 ACL', 'manage_acl', 'knowledge_base', 'HIGH', '管理知识库 ACL', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;

-- ---------- document（7 个） ----------
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'document:view', '查看文档元数据和允许展示的内容', 'view', 'document', 'LOW', '查看文档元数据和允许展示的内容', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'document:upload', '上传文档', 'upload', 'document', 'LOW', '上传文档', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'document:update', '创建文档新版本', 'update', 'document', 'MEDIUM', '创建文档新版本', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'document:delete', '删除文档', 'delete', 'document', 'HIGH', '删除文档', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'document:download', '下载原始文件', 'download', 'document', 'MEDIUM', '下载原始文件', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'document:reprocess', '重新处理文档', 'reprocess', 'document', 'MEDIUM', '重新处理文档', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'document:view_content', '查看完整文档内容', 'view_content', 'document', 'MEDIUM', '查看完整文档内容', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;

-- ---------- generation（6 个） ----------
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'generation:view', '查看 Generation', 'view', 'generation', 'LOW', '查看 Generation', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'generation:build', '构建 Generation', 'build', 'generation', 'MEDIUM', '构建 Generation', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'generation:validate', '验证 Generation', 'validate', 'generation', 'MEDIUM', '验证 Generation', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'generation:publish', '发布 Generation', 'publish', 'generation', 'HIGH', '发布 Generation', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'generation:rollback', '回滚 Generation', 'rollback', 'generation', 'HIGH', '回滚 Generation', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'generation:delete', '清理 Generation', 'delete', 'generation', 'HIGH', '清理 Generation', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;

-- ---------- retrieval（3 个） ----------
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'retrieval:test', '测试检索', 'test', 'retrieval', 'MEDIUM', '测试检索', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'retrieval:execute', '执行生产检索', 'execute', 'retrieval', 'MEDIUM', '执行生产检索', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'retrieval:view_trace', '查看检索 Trace', 'view_trace', 'retrieval', 'MEDIUM', '查看检索 Trace', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;

-- ---------- run（6 个） ----------
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'run:view', '查看运行元数据', 'view', 'run', 'LOW', '查看运行元数据', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'run:create', '发起运行', 'create', 'run', 'MEDIUM', '发起运行', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'run:cancel', '请求取消运行', 'cancel', 'run', 'MEDIUM', '请求取消运行', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'run:resume', '恢复运行', 'resume', 'run', 'HIGH', '恢复运行', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'run:view_trace', '查看运行 Trace', 'view_trace', 'run', 'MEDIUM', '查看运行 Trace', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'run:replay', '死信重放', 'replay', 'run', 'CRITICAL', '死信重放', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;

-- ---------- task（6 个） ----------
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'task:view', '查看平台任务', 'view', 'task', 'LOW', '查看平台任务', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'task:create', '创建平台任务', 'create', 'task', 'MEDIUM', '创建平台任务', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'task:cancel', '请求取消任务', 'cancel', 'task', 'MEDIUM', '请求取消任务', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'task:retry', '人工重试任务', 'retry', 'task', 'HIGH', '人工重试任务', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'task:resume', '恢复任务', 'resume', 'task', 'HIGH', '恢复任务', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'task:view_trace', '查看任务事件与链路', 'view_trace', 'task', 'MEDIUM', '查看任务事件与链路', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;

-- ---------- evaluation（8 个） ----------
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'evaluation:view', '查看评估运行与结果', 'view', 'evaluation', 'LOW', '查看评估运行与结果', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'evaluation:create', '创建评估运行', 'create', 'evaluation', 'MEDIUM', '创建评估运行', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'evaluation:cancel', '取消评估运行', 'cancel', 'evaluation', 'MEDIUM', '取消评估运行', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'evaluation:manage_dataset', '管理数据集与版本', 'manage_dataset', 'evaluation', 'HIGH', '管理数据集与版本', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'evaluation:manage_evaluator', '管理评估器与版本', 'manage_evaluator', 'evaluation', 'HIGH', '管理评估器与版本', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'evaluation:annotate', '执行人工标注', 'annotate', 'evaluation', 'MEDIUM', '执行人工标注', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'evaluation:review', '复核标注与仲裁', 'review', 'evaluation', 'HIGH', '复核标注与仲裁', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'evaluation:gate', '配置与豁免质量门禁', 'gate', 'evaluation', 'CRITICAL', '配置与豁免质量门禁', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;

-- ---------- alert（4 个） ----------
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'alert:view', '查看告警', 'view', 'alert', 'LOW', '查看告警', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'alert:manage_rule', '管理告警规则', 'manage_rule', 'alert', 'HIGH', '管理告警规则', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'alert:acknowledge', '确认/关闭告警', 'acknowledge', 'alert', 'MEDIUM', '确认/关闭告警', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'alert:silence', '告警静默', 'silence', 'alert', 'HIGH', '告警静默', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;

-- ---------- incident（2 个） ----------
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'incident:view', '查看故障事件', 'view', 'incident', 'LOW', '查看故障事件', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'incident:manage', '创建/分派/关闭 Incident', 'manage', 'incident', 'MEDIUM', '创建/分派/关闭 Incident', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;

-- ---------- slo（2 个） ----------
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'slo:view', '查看 SLO', 'view', 'slo', 'LOW', '查看 SLO', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'slo:manage', '管理 SLO 与错误预算', 'manage', 'slo', 'HIGH', '管理 SLO 与错误预算', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;

-- ---------- retention（2 个） ----------
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'retention:view', '查看保留策略', 'view', 'retention', 'LOW', '查看保留策略', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'retention:manage', '管理数据保留与清理', 'manage', 'retention', 'CRITICAL', '管理数据保留与清理', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;

-- ---------- monitor（1 个） ----------
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'monitor:query', '查询监控数据', 'query', 'monitor', 'MEDIUM', '查询监控数据', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;

-- ---------- notification（1 个） ----------
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'notification:manage', '管理通知渠道与策略', 'manage', 'notification', 'HIGH', '管理通知渠道与策略', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;


-- ---------- AUTH-SPEC §15 后续业务模块建议动作（agent 8 / tool 8 / workflow 10） ----------
-- ---------- agent（8 个） ----------
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'agent:view', '查看 Agent', 'view', 'agent', 'LOW', '查看 Agent', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'agent:create', '创建 Agent', 'create', 'agent', 'LOW', '创建 Agent', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'agent:update', '修改 Agent', 'update', 'agent', 'MEDIUM', '修改 Agent', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'agent:publish', '发布 Agent', 'publish', 'agent', 'HIGH', '发布 Agent', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'agent:disable', '停用 Agent', 'disable', 'agent', 'HIGH', '停用 Agent', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'agent:rollback', '回滚 Agent 发布引用', 'rollback', 'agent', 'HIGH', '回滚 Agent 发布引用', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'agent:execute', '执行 Agent', 'execute', 'agent', 'MEDIUM', '执行 Agent', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'agent:view_trace', '查看 Agent 调用 Trace', 'view_trace', 'agent', 'MEDIUM', '查看 Agent 调用 Trace', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
-- ---------- tool（8 个） ----------
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'tool:view', '查看 Tool', 'view', 'tool', 'LOW', '查看 Tool', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'tool:create', '创建 Tool', 'create', 'tool', 'MEDIUM', '创建 Tool', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'tool:update', '修改 Tool', 'update', 'tool', 'MEDIUM', '修改 Tool', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'tool:publish', '发布 Tool', 'publish', 'tool', 'HIGH', '发布 Tool', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'tool:disable', '停用 Tool', 'disable', 'tool', 'HIGH', '停用 Tool', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'tool:execute', '执行 Tool', 'execute', 'tool', 'HIGH', '执行 Tool', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'tool:approve', '审批 Tool 高风险操作', 'approve', 'tool', 'HIGH', '审批 Tool 高风险操作', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'tool:view_trace', '查看 Tool 调用 Trace', 'view_trace', 'tool', 'MEDIUM', '查看 Tool 调用 Trace', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
-- ---------- workflow（10 个） ----------
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'workflow:view', '查看 Workflow', 'view', 'workflow', 'LOW', '查看 Workflow', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'workflow:create', '创建 Workflow', 'create', 'workflow', 'LOW', '创建 Workflow', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'workflow:update', '修改 Workflow', 'update', 'workflow', 'MEDIUM', '修改 Workflow', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'workflow:validate', '校验 Workflow', 'validate', 'workflow', 'MEDIUM', '校验 Workflow', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'workflow:publish', '发布 Workflow', 'publish', 'workflow', 'HIGH', '发布 Workflow', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'workflow:disable', '停用 Workflow', 'disable', 'workflow', 'HIGH', '停用 Workflow', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'workflow:execute', '执行 Workflow', 'execute', 'workflow', 'MEDIUM', '执行 Workflow', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'workflow:cancel', '取消 Workflow 运行', 'cancel', 'workflow', 'MEDIUM', '取消 Workflow 运行', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'workflow:resume', '恢复 Workflow 运行', 'resume', 'workflow', 'HIGH', '恢复 Workflow 运行', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'workflow:view_trace', '查看 Workflow 调用 Trace', 'view_trace', 'workflow', 'MEDIUM', '查看 Workflow 调用 Trace', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;

-- ---------- usage（1 个） + price（2 个） ----------
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'usage:view', '查看 usage 账本与用量汇总', 'view', 'usage', 'LOW', '查看 usage 账本与用量汇总', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'price:view', '查看模型价格版本', 'view', 'price', 'LOW', '查看模型价格版本', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'price:manage', '管理模型价格版本', 'manage', 'price', 'CRITICAL', '管理模型价格版本（改价影响后续账单）', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;

-- ---------- budget（2 个） + bill（3 个） + usage:correct（1 个） ----------
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'budget:view', '查看预算账户与预留', 'view', 'budget', 'LOW', '查看预算账户、预留与结算', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'budget:manage', '管理预算账户与预留', 'manage', 'budget', 'HIGH', '管理预算账户、预留、结算与释放', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'bill:view', '查看供应商账单与核对结果', 'view', 'bill', 'LOW', '查看账单导入批次与核对结果', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'bill:import', '导入供应商账单', 'import', 'bill', 'HIGH', '导入供应商账单并触发核对', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'bill:reconcile', '处理账单差异', 'reconcile', 'bill', 'HIGH', '处理供应商账单差异（不覆盖正式账本）', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;
INSERT INTO sys_permission
    (tenant_id, code, name, action, resource_type, risk_level, description, status)
VALUES (0, 'usage:correct', '人工修正 Usage 账本', 'correct', 'usage', 'CRITICAL', '人工更正账本（append-only + 审计；需评审权限）', 'ACTIVE')
ON CONFLICT (tenant_id, code) DO NOTHING;

COMMIT;

-- 校验：SELECT count(*) FROM sys_permission WHERE tenant_id = 0;  -- 期望 136
