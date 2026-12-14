# DEC-PRD-002 权限模型决策

- 决策编号：DEC-PRD-002
- 决策主题：角色拆分、四层权限、Break-glass、动作词汇表、L3 授权实体
- 文档状态：`CONFIRMED`
- 决策日期：2026-12-14
- 关联问题：`PRD-FIX-002`、`PRD-FIX-011`（DOC-003）
- 落地文件：`01-产品需求/权限矩阵-PRD-FIX-002.md` V1.0

---

## 1. 六项决策

### 决策① 角色拆分：确定拆分

`OPS` → `OPS_OPERATOR` + `SECURITY_AUDITOR`

| 角色 | 职责 | 默认权限 |
|---|---|---|
| `OPS_OPERATOR` | 运行维护、监控、告警、恢复 | 不读取业务正文 |
| `SECURITY_AUDITOR` | 安全审计、合规检查、事件调查 | 读审计元数据，不默认读业务正文 |

**理由**：两者关注点不同。运维关心「服务是否正常」（积压、耗时、错误率、投递失败）；审计关心「谁做了什么」（越权、泄密、权限异常提升、访问合规）。不应默认拥有相同数据权限。

### 决策② 运维默认不读取业务正文：采纳

**硬性安全原则**，即使故障排查也不得通过运维角色读取业务正文；确需调查走 Break-glass。

10 项数据边界见权限矩阵 §3.3。

### 决策③ 平台管理员跨租户访问：Break-glass 临时授权

平台管理员**不天然拥有**租户业务数据访问权。

**流程五步**：申请（含工单）→ 审批（敏感内容二次审批）→ 签发限时授权 → 使用（每次校验+审计）→ 失效（到期或撤销）。

**七条默认限制**（权限矩阵 §4.2）：
1. 只读优先
2. 只允许指定租户与资源
3. **不允许读取 Provider Key 明文**（Break-glass 也不例外）
4. **不允许绕过 RAG ACL**
5. 不允许自动扩展到其他租户
6. 每次敏感访问可追溯
7. `TENANT_ADMIN` 不得自行提升为平台级授权

### 决策④ Python 不感知角色：确定不需要

**角色到权限的映射全部在 Java 完成，Python 只验证 Delegation。**

Python 不需要知道：RBAC 角色、菜单权限、是否管理员、角色继承关系。

Python 必须知道：`subject_id`、`tenant_id`、`actions`、`resource_scope`。

**限制**：Python 不能把 Delegation 当作跳过自身安全检查的通行证。

### 决策⑤ L3 数据权限：建立独立实体 `sys_data_access_grant`

现有 `sys_role`/`sys_permission`/`sys_resource_acl` 无法表达临时、限时、限资源、绑工单的数据访问授权。

14 个逻辑字段见权限矩阵 §6.1。

**六条约束**（权限矩阵 §6.2），其中两条最关键：

- **不能只依靠 `expires_at`**——每次敏感访问必须验证 `status` 与 `revoked_at`
- **必须绑定 `ticket_id`**，无工单不得创建

### 决策⑥ `sys_permission.action`：受控动作词汇表

**16 个动作**：`VIEW` / `CREATE` / `UPDATE` / `DELETE` / `USE` / `PUBLISH` / `EXECUTE` / `CANCEL` / `APPROVE` / `REVOKE` / `RESTORE` / `EXPORT` / `READ_CONTENT` / `READ_SENSITIVE_CONTENT` / `READ_TRACE_CONTENT` / `MANAGE`

**两条关键限制**：
1. `MANAGE` 不能隐式包含三种 `READ_*`
2. `VIEW` 不能隐式代表 `READ_CONTENT`

> **能管理 ≠ 能读内容** —— 这是整个权限模型的安全底线。

**存储**：不建议用 PostgreSQL 原生 `ENUM`，建议 `VARCHAR` + 应用层校验 + 契约 CI 校验词表，便于扩展与迁移。

**`subject_type` 建议值**：`USER` / `ROLE` / `DEPARTMENT` / `GROUP` / `SERVICE`（支持类型 ≠ 已实现能力）。

---

## 2. 四层权限模型

> 说明：PRD-01 V1.1/1.2 将权限层次扩展为**五层**（新增「敏感内容权限」）。
> 本决策的「四层」指 L1–L4 基础层；第五层属敏感内容细化，见 PRD-01 §3.4。
> 本决策与 `DEC-PRD-003`（多租户模型）**不冲突**：租户数量不影响角色与权限层次。

| 层 | 代码 | 问题 | 权威载体 |
|---|---|---|---|
| L1 功能 | `FUNC` | 能否进入某功能 | `sys_role_permission` |
| L2 资源 | `RESOURCE` | 能否访问指定资源 | `sys_resource_acl` |
| L3 数据 | `DATA` | 能否读内容 | `sys_data_access_grant` + 常规所有权 |
| L4 操作 | `OPERATE` | 能否发布/删除/审批/恢复 | Java 状态机 + ADR-207 |

**每层独立授权、独立校验、独立审计，不合并成一个角色名。**

---

## 3. 三条安全底线

| # | 规则 |
|---|---|
| 1 | 他人私有会话对 `TENANT_ADMIN` 为 `✗` |
| 2 | Provider Key 明文对所有角色为 `✗`（含平台管理员、含 Break-glass） |
| 3 | 含正文 Trace 对 `OPS_OPERATOR` 为 `✗` |

---

## 4. 已落地位置

| 文件 | 落地内容 | 状态 |
|---|---|---|
| `01-产品需求/权限矩阵-PRD-FIX-002.md` | V1.0 全部六项决策 | ✅ |

## 5. 待落地位置

| 文件 | 待落地内容 |
|---|---|
| `06-数据库设计/数据字典.md` | `sys_data_access_grant` 表；`action` 用 16 词表；`subject_type` 取值 |
| `02-系统架构/系统设计` | Delegation 字段命名统一（本文件与 ADR-206 §8.1 命名不一致） |
| `04-Java后端架构` | 四层校验点落位；Break-glass 实现 |
| `05-Python-AI架构` | 明确「Python 不感知角色」 |
| `07-接口与事件契约` | `403` 四层区分；`auth/me` 权限结构；Break-glass 接口 |
| `09-安全设计` | 7 角色 × 4 层负例测试清单 |

---

## 6. 已解决的一致性问题

### 6.1 Delegation 字段命名冲突 —— ✅ 已解决（`DEC-AUTH-001`，2026-12-14）

**原冲突**：

| 来源 | 字段集 |
|---|---|
| 本决策（权限矩阵 §5.3） | `delegation_id` / `issuer` / `subject_id` / `tenant_id` / `audience` / `actions` / `resource_scope` / `issued_at` / `expires_at` / `jti` / `manifest_hash` |
| ADR-206 §8.1 | `iss` / `sub` / `aud` / `jti` / `iat` / `nbf` / `exp` / `tenant_id` / `actor_service` / `resource_type` / `resource_id` / `actions` / `run_id` / `platform_task_id` / `manifest_hash` / `approval_ref` / `scope` / `trace_id` |

**裁定（`DEC-AUTH-001`）**：

- **唯一真源 = ADR-206 §8.1**（正式 ADR、引用最多、JWT 标准声明）。
- 权限矩阵 §5.3 改为**语义映射表**，标注「不得作为字段定义使用」。
- **收敛时发现 ADR-206 有两处实质缺口并已补入**：
  1. 缺 `auth_epoch` / `permission_epoch` → 撤权后旧 Delegation 仍可用（**越权窗口**）
  2. `resource_type`+`resource_id` 单资源 → 无法表达 RAG 多资源授权，改为 `resources[]`
- 另补 `delegation_depth` / `parent_jti` 防委托链滥用。

### 6.2 仍未解决（`DEC-AUTH-002`）

**`sub` 能否为服务身份？** ADR-206 定义 `sub` = 用户主体，但纯服务调用的场景未定义。已在 `DEC-AUTH-001` §5 登记三个候选方案，**本决策不裁定**。

---

## 7. 本轮未做

- ❌ 未修改数据字典（`sys_data_access_grant` 未建表）
- ❌ 未修改 Java/Python/API/安全设计四份下游文档
- ❌ 未建立权限负例测试用例
- ❌ 未裁定 Delegation 字段命名冲突

---

## 8. 变更记录

| 版本 | 日期 | 变更 |
|---|---|---|
| V1.0 | 2026-12-14 | 建立；确认六项决策并落地到权限矩阵 V1.0 |