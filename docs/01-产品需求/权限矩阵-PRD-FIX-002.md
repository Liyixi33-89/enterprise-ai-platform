# PRD-FIX-002 用户角色与权限矩阵

> **本文件定位（2026-12-14 更新）**：作为 [`PRD-01-平台基础与租户管理需求.md`](PRD-01-平台基础与租户管理需求.md) 的**附录**。
> PRD-01 §12 给出权限矩阵「初版」，本文件提供 7 角色 × 4 层的**详细展开**。
> 冲突时以 PRD-01 的规则为准；本文件负责矩阵细节。
> 角色代码已统一为 PRD-01 的命名（`KNOWLEDGE_ADMIN`）。

- 关联问题：`PRD-FIX-002`（DOC-003）
- 决策依据：`DEC-PRD-001`（TR 唯一编号）、`DEC-PRD-002`（权限模型）
- 文档状态：`PROPOSED`（PRD-01 附录）
- 版本：V1.1（2026-12-14）
- 上游依据：`01-产品需求/PRD.md` §2、§4、§55；`02-系统架构/Java-Python职责边界.md` §1；`06-数据库设计/数据字典.md` §2；`09-安全设计/安全设计.md` §1–§2

> 本文件是 **PRD 的下游补充件**，不是新的需求真源。角色与权限的最终定义仍以 PRD §2 为准。

---

## 0. V1.0 相对 V0.1 的变化

按 `DEC-PRD-002` 落地六项决策：

| 决策 | V0.1 | V1.0 |
|---|---|---|
| ① 角色拆分 | `OPS` / `SEC_AUDITOR` | **`OPS_OPERATOR` / `SECURITY_AUDITOR`**，职责明确分离 |
| ② 运维不读正文 | 已有规则，未列全 | 补 §3.3 完整 10 项数据类型清单 |
| ③ 跨租户访问 | 仅标 `△` | **新增 §4 Break-glass 临时访问流程** |
| ④ Python 不感知角色 | 仅有倾向 | **正式写入 §5**，含 Delegation 字段 |
| ⑤ L3 独立表 | 标为缺口 | **指定 `sys_data_access_grant`**（见 §6） |
| ⑥ action 枚举 | 未定义 | **已迁移到 `AUTH-SPEC-001` §4/§14**（`resource_type:operation`，16 个全大写动作已废弃） |

---

## 1. 角色定义（7 个）

PRD-01 §7 PB-ROLE-001 定义 7 个内置角色，与本文一致。

| 角色代码 | 角色 | 管理范围 | 关键限制 |
|---|---|---|---|
| `PLATFORM_ADMIN` | 平台管理员 | 平台配置、租户、全局政策 | 跨租户业务数据须 Break-glass（§4） |
| `TENANT_ADMIN` | 企业管理员 | 本企业用户/角色/资源/配额 | **不自动拥有员工私有会话读取权** |
| `AI_DEVELOPER` | AI 开发者 | Agent/Tool/Prompt/Workflow | 只能操作被授权资源；不得自审批 |
| `KNOWLEDGE_ADMIN` | 知识管理员 | 知识库/文档/索引 | 不能绕过文档 ACL |
| `EMPLOYEE` | 普通员工 | 已发布应用、私有会话 | 不得访问未授权应用与知识库 |
| `OPS_OPERATOR` | 运维人员 | 监控、告警、恢复、死信重放 | **不读取任何业务正文**（§3.3） |
| `SECURITY_AUDITOR` | 安全审计人员 | 审计记录、安全事件、合规检查 | 读敏感内容需独立授权；默认只读元数据 |

**两者职责差异**：

| 维度 | OPS_OPERATOR 关心 | SECURITY_AUDITOR 关心 |
|---|---|---|
| 服务是否正常 | ✓ | — |
| 任务是否积压 | ✓ | — |
| Worker 是否异常 | ✓ | — |
| 请求耗时/错误率 | ✓ | — |
| 消息是否投递失败 | ✓ | — |
| 谁执行了什么操作 | — | ✓ |
| 是否发生越权访问 | — | ✓ |
| 是否密钥泄露 | — | ✓ |
| 权限是否异常提升 | — | ✓ |
| 数据访问是否合规 | — | ✓ |

---

## 2. 四层权限模型

| 层 | 代码 | 问题 | 权威载体 |
|---|---|---|---|
| L1 功能权限 | `FUNC` | 能否进入某管理功能 | `sys_role_permission` |
| L2 资源权限 | `RESOURCE` | 能否访问指定 Agent/KB/Workflow | `sys_resource_acl` |
| L3 数据权限 | `DATA` | 能否读取会话/文档/执行内容 | `sys_data_access_grant`（§6） |
| L4 操作权限 | `OPERATE` | 能否发布/删除/审批/恢复/撤权 | Java 状态机 + ADR-207 |

**每层独立授权、独立校验、独立审计，不合并成一个角色名。**

---

## 3. 权限矩阵

标记：`✓` 默认允许 · `△` 需额外授权 · `✗` 不允许 · `—` 不适用

### 3.1 L1 功能权限

| 功能 | PLATFORM_ADMIN | TENANT_ADMIN | AI_DEVELOPER | KNOWLEDGE_ADMIN | EMPLOYEE | OPS_OPERATOR | SECURITY_AUDITOR |
|---|---|---|---|---|---|---|---|
| 租户管理 | ✓ | ✗ | ✗ | ✗ | ✗ | ✗ | ✗ |
| 用户/角色管理 | △ | ✓ | ✗ | ✗ | ✗ | ✗ | ✗ |
| Provider/Model/Key | ✓ | △ | ✗ | ✗ | ✗ | ✗ | ✗ |
| Prompt 管理 | ✗ | △ | ✓ | ✗ | ✗ | ✗ | ✗ |
| 知识库管理 | ✗ | △ | ✗ | ✓ | ✗ | ✗ | ✗ |
| Agent/Tool 管理 | ✗ | △ | ✓ | ✗ | ✗ | ✗ | ✗ |
| Workflow 管理 | ✗ | △ | ✓ | ✗ | ✗ | ✗ | ✗ |
| 任务/运行查看 | △ | ✓ | ✓ | ✗ | 仅自己 | ✓ | △ |
| 费用/账本 | ✓ | ✓ | ✗ | ✗ | ✗ | ✗ | △ |
| 审计日志 | △ | △ | ✗ | ✗ | ✗ | △ | ✓ |
| 评估管理 | ✗ | △ | ✓ | △ | ✗ | ✗ | ✗ |
| 发布/上线操作 | ✗ | ✓ | △ | △ | ✗ | ✗ | ✗ |
| 员工工作区 | ✗ | ✗ | ✗ | ✗ | ✓ | ✗ | ✗ |
| **死信重放** | ✗ | ✗ | ✗ | ✗ | ✗ | ✓ | ✗ |

### 3.2 L2 资源权限

| 资源类型 | PLATFORM_ADMIN | TENANT_ADMIN | AI_DEVELOPER | KNOWLEDGE_ADMIN | EMPLOYEE | OPS_OPERATOR | SECURITY_AUDITOR |
|---|---|---|---|---|---|---|---|
| Agent（未发布） | △ | △ | 仅被授权 | ✗ | ✗ | ✗ | ✗ |
| Agent（已发布） | △ | ✓ | ✓ | ✗ | 仅被授权 | ✗ | ✗ |
| Tool | △ | ✓ | 仅被授权 | ✗ | ✗ | ✗ | ✗ |
| Prompt | △ | △ | 仅被授权 | ✗ | ✗ | ✗ | ✗ |
| Workflow 定义 | △ | △ | 仅被授权 | ✗ | ✗ | ✗ | ✗ |
| 知识库 | △ | ✓ | 仅被授权 | 仅被授权 | 仅被授权 | ✗ | ✗ |
| 文档（原始对象） | ✗ | △ | ✗ | 仅被授权 | ✗ | ✗ | △ |
| Provider/Key | ✓ | △ | ✗ | ✗ | ✗ | ✗ | ✗ |

**关键约束**：`PLATFORM_ADMIN` 在所有业务资源上都是 `△` 而非 `✓`——不天然拥有租户业务数据访问权。

### 3.3 L3 数据权限

**这是权限矩阵最敏感的一层。**

| 数据类型 | PLATFORM_ADMIN | TENANT_ADMIN | AI_DEVELOPER | KNOWLEDGE_ADMIN | EMPLOYEE | OPS_OPERATOR | SECURITY_AUDITOR |
|---|---|---|---|---|---|---|---|
| 自己的私有会话 | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| 他人私有会话 | △ 仅Break-glass | **✗** | ✗ | ✗ | ✗ | **✗** | △ 调查期 |
| 文档正文 | ✗ | △ | ✗ | 仅被授权库 | 仅检索片段 | **✗** | △ |
| 执行 Trace（脱敏） | △ | ✓ | 仅自己创建 | ✗ | 仅自己运行 | ✓ | ✓ |
| 执行 Trace（含正文） | ✗ | △ | ✗ | ✗ | ✗ | **✗** | △ |
| Provider Key 明文 | **✗** | ✗ | ✗ | ✗ | ✗ | ✗ | ✗ |
| 用量明细 | △ | ✓ | ✗ | ✗ | 仅自己 | △ | △ |
| 审计元数据 | △ | △ | ✗ | ✗ | ✗ | △ | ✓ |
| 审计正文 | ✗ | ✗ | ✗ | ✗ | ✗ | ✗ | △ |

#### 运维人员的 10 项数据边界（决策②）

| 数据类型 | OPS_OPERATOR |
|---|---|
| CPU / 内存 / 磁盘指标 | ✓ |
| 请求耗时 / 错误率 | ✓ |
| Run / Task 状态 | ✓ |
| Trace ID | ✓ |
| 脱敏错误摘要 | ✓ |
| 死信消息元数据 | ✓ |
| 用户 Prompt 正文 | ✗ |
| 模型完整响应 | ✗ |
| 私有会话正文 | ✗ |
| 原始知识文档 | ✗ |
| Provider Key 明文 | ✗ |

**即使是故障排查，也不能通过运维角色直接读取业务正文。** 确需调查时走 Break-glass（§4）。

#### 三条硬规则

1. **他人私有会话对 `TENANT_ADMIN` 是 `✗`**——落实 PRD §2「私有会话不能因管理员菜单权限被任意读取」。
2. **Provider Key 明文对所有角色 `✗`**——含平台管理员。
3. **含正文 Trace 对 `OPS_OPERATOR` 是 `✗`**。

### 3.4 L4 操作权限

| 操作 | PLATFORM_ADMIN | TENANT_ADMIN | AI_DEVELOPER | KNOWLEDGE_ADMIN | EMPLOYEE | OPS_OPERATOR | SECURITY_AUDITOR |
|---|---|---|---|---|---|---|---|
| 创建/编辑配置 | 平台级 | 本租户 | 被授权资源 | 被授权库 | ✗ | ✗ | ✗ |
| 发布 | ✗ | ✓ | △ | △ | ✗ | ✗ | ✗ |
| 删除资源 | △ | ✓ | ✗ | 文档 | 自己的会话 | ✗ | ✗ |
| 撤销授权 | ✓ | ✓ | ✗ | 文档 ACL | ✗ | ✗ | ✗ |
| 审批高风险操作 | ✗ | ✓ | **✗（禁止自审批）** | ✗ | ✗ | ✗ | ✗ |
| 取消/恢复运行 | △ | ✓ | 自己创建 | ✗ | 自己的 | ✓ | ✗ |
| 死信重放 | ✗ | ✗ | ✗ | ✗ | ✗ | ✓ | ✗ |
| 跨租户操作 | △ Break-glass | ✗ | ✗ | ✗ | ✗ | ✗ | ✗ |

---

## 4. Break-glass 临时访问流程（决策③）

平台管理员**不天然拥有**租户业务数据访问权。所有跨租户或敏感内容访问必须走此流程。

### 4.1 流程

```text
① 申请
   平台管理员提交：目标租户 / 资源范围 / 操作类型 / 目的 / 关联工单号
        ↓
② 审批
   独立授权主体审批（非申请人）
   敏感内容（会话正文/文档正文/含正文Trace）→ 需二次审批
        ↓
③ 签发
   Java 生成 sys_data_access_grant 记录：
   限时、限资源、限操作、绑工单
        ↓
④ 使用
   每次访问经 Java 校验 grant 有效性
   全程记录审计（谁、何时、访问了什么）
        ↓
⑤ 失效
   到期自动失效；支持提前撤销
```

### 4.2 默认限制（硬约束）

| # | 限制 |
|---|---|
| 1 | 只读优先，写操作需额外审批 |
| 2 | 只允许指定租户与指定资源 |
| 3 | **不允许读取 Provider Key 明文**（Break-glass 也不例外） |
| 4 | **不允许绕过 RAG ACL** |
| 5 | 不允许自动扩展为其他租户权限 |
| 6 | 每次敏感访问可追溯到工单 |
| 7 | `TENANT_ADMIN` 不得自行提升为平台级授权 |

### 4.3 与普通管理权限的区分

| 能力 | 普通权限 | Break-glass |
|---|---|---|
| 管理租户配置 | ✓ 直接 | — |
| 读取租户内部会话 | ✗ | 需审批 + 限时 |
| 读取租户文档正文 | ✗ | 需审批 + 限时 |
| 读取含正文 Trace | ✗ | 需二次审批 |

---

## 5. Python 不需要感知角色（决策④）

**角色到权限的映射全部在 Java 完成，Python 只验证 Delegation。**

```text
【Java Platform】
用户身份认证 → 角色映射 → 资源权限计算 → 签发 Delegation
                        ↓
              受签名保护的短期 Delegation
                        ↓
【Python AI Engine】
校验：签名 / iss / aud / exp / tenant_id / sub / actions / resources
      / auth_epoch / permission_epoch / jti
```

### 5.1 Python 不需要知道

- 用户属于哪个 RBAC 角色
- 用户拥有哪个管理菜单权限
- 用户是否为管理员
- Java 内部的角色继承关系
- Break-glass 的具体审批链

### 5.2 Python 必须知道

- 经授权的主体上下文（`sub`、`tenant_id`）
- 允许的动作集合（`actions`）
- 允许的资源授权数组（`resources[]`，含类型与 ID）
- **授权版本（`auth_epoch` / `permission_epoch`）**

### 5.3 Delegation 字段（以 ADR-206 §8.1 为唯一真源）

> ✅ **2026-12-14 已收敛（`DEC-AUTH-001`）**：本节此前与 ADR-206 命名不一致的问题**已解决**。
> **Delegation 字段唯一真源 = ADR-206 §8.1。** 本表仅为语义等价说明，**不得作为字段定义使用**。

**语义映射表**：

| 本文件旧称（已废弃） | ADR-206 正式字段 | 说明 |
|---|---|---|
| `delegation_id` | `jti` | 凭证唯一 ID |
| `issuer` | `iss` | 签发方 |
| `subject_id` | `sub` | 用户主体 |
| `audience` | `aud` | 目标服务 |
| `issued_at` | `iat` | 签发时间 |
| `expires_at` | `exp` | 过期时间 |
| `resource_scope` | `resources[]` | **不再是一个字符串范围**，改为资源授权数组 |
| `tenant_id` | `tenant_id` | 同名 |
| `actions` | `actions` | 同名 |
| `manifest_hash` | `manifest_hash` | 同名 |
| —（本文件缺失） | `auth_epoch` | **授权版本**（ACL 变更递增） |
| —（本文件缺失） | `permission_epoch` | **权限版本**（主体权限变更递增） |

**本次收敛发现的两处实质缺口**（不是命名问题，是安全问题）：

1. **缺 `auth_epoch` / `permission_epoch`**：没有它们，撤权后签名有效的 Delegation 仍会通过校验——**越权窗口**。已在 ADR-206 补入并标为「必须」。
2. **`resource_scope` 单值表达力不足**：RAG 检索需同时授权 KB + Generation + 可达文档集合，单值无法表达。已改为 `resources[]` 数组。

**Python 校验清单（以 ADR-206 为准）**：签名 / `iss` / `aud` / `exp` / `tenant_id` / `sub` / `actions` / `resources` / **`auth_epoch`** / **`permission_epoch`** / `jti` / `run_id`（若绑定）。

### 5.4 重要限制

**Python 不能把 Delegation 当作跳过自身安全检查的通行证。** 高风险操作仍需 Python 侧的执行期策略检查（PRD §8、Agent设计 §3）。

> **Epoch 一致 ≠ 授权有效**：epoch 只说明「授权版本没变」，不代表该主体对**该具体资源**有权限。资源级 ACL 仍须按 `resources[]` 逐项校验。

---

## 6. L3 授权实体 `sys_data_access_grant`（决策⑤）

现有 `sys_role`/`sys_permission`/`sys_resource_acl` 无法表达**临时、限时、限资源、绑工单**的数据访问授权。

### 6.1 逻辑字段（**非冻结 DDL**）

| 字段 | 含义 |
|---|---|
| `id` | 授权记录 ID |
| `tenant_id` | 目标租户 |
| `subject_id` | 被授权主体（平台管理员 ID） |
| `resource_type` | 资源类型 |
| `resource_scope` | 授权资源范围 |
| `actions` | 被允许的操作（取自 §7 词汇表） |
| `purpose` | 授权目的 |
| `ticket_id` | 关联工单 |
| `requested_by` | 申请人 |
| `approved_by` | 审批人 |
| `valid_from` | 生效时间 |
| `expires_at` | 失效时间 |
| `revoked_at` | 撤销时间 |
| `status` | 授权状态 |

### 6.2 约束

| # | 约束 |
|---|---|
| 1 | 这是逻辑模型建议，**不是已冻结 DDL** |
| 2 | 审批、授权、撤销、审计必须有明确事务边界 |
| 3 | **不能只依靠 `expires_at`**——每次敏感访问都必须验证授权有效性（含 `revoked_at`、`status`） |
| 4 | 需明确是否允许多级审批及紧急授权 |
| 5 | 授权记录不能被 `TENANT_ADMIN` 自行提升为平台级授权 |
| 6 | 必须绑定 `ticket_id`，无工单不得创建 |

### 6.3 与 `sys_resource_acl` 的区别

| 维度 | `sys_resource_acl` | `sys_data_access_grant` |
|---|---|---|
| 用途 | 常规资源授权 | 临时敏感数据访问 |
| 有效期 | 长期（随资源） | 短期限时 |
| 是否需审批 | 否（有权限即可） | **是** |
| 是否绑工单 | 否 | **是** |
| 典型主体 | 租户内用户/角色 | 平台管理员 |

---

## 7. 动作词汇表（决策⑥，已于 2026-12-14 修订）

### 7.1 已废弃：16 个全大写通用动作

> ⚠️ **本节原内容已废弃，不再作为动作定义使用。**
>
> 原 16 个动作（`VIEW` / `CREATE` / `UPDATE` / `DELETE` / `USE` / `PUBLISH` / `EXECUTE` / `CANCEL` / `APPROVE` / `REVOKE` / `RESTORE` / `EXPORT` / `READ_CONTENT` / `READ_SENSITIVE_CONTENT` / `READ_TRACE_CONTENT` / `MANAGE`）存在三个问题：
>
> 1. **与资源类型解耦**——`VIEW` 无法表达「查看 prompt」还是「查看 document」。
> 2. **`MANAGE` 语义笼统**——无法判断是否隐含删除、发布或授权。
> 3. **各业务 PRD 因此各自造了专用前缀**（`PROMPT_*`、`KB_*`、`DOC_*`），造成命名体系扩散。
>
> **统一动作定义已迁移到 [`AUTH-SPEC-001`](AUTH-SPEC-001-统一权限动作与授权模型规范.md) §4 与 §14。**

### 7.2 现行动作模型（引用 AUTH-SPEC-001）

**命名格式**：`resource_type:operation`

**示例**：

```text
prompt:view         vs  prompt:view_content      ← 元数据 / 正文分离
document:view       vs  document:download        ← 查看 / 下载分离
generation:build    vs  generation:publish       ← 构建 / 发布分离
retrieval:test      vs  retrieval:execute        ← 测试 / 生产分离
```

**本矩阵「L4 操作权限」列的动作对应关系**：

| 原 L4 表述 | 现行动作示例 |
|---|---|
| 创建/编辑配置 | `prompt:create` / `knowledge_base:update` / `agent:update` … |
| 发布 | `prompt:publish` / `generation:publish` / `agent:publish` … |
| 删除资源 | `document:delete` / `knowledge_base:delete` … |
| 撤销授权 | `knowledge_base:manage_acl` / `role:revoke` / `permission:revoke` |
| 审批高风险操作 | 不属 Action，由 **Approval Ticket** 承载（AUTH-SPEC-001 §10.3） |
| 取消/恢复运行 | `workflow:cancel` / `workflow:resume` |
| 死信重放 | `run:*` 系列（待 PRD-08 定义） |

### 7.3 两条关键限制（保留，语义不变）

1. **管理类动作不能隐式包含读取类动作**——如 `knowledge_base:update` 不含 `document:view_content`。
2. **元数据查看不代表正文读取**——`prompt:view` ≠ `prompt:view_content`；`document:view` ≠ `document:view_content`。

> 这两条是整个权限模型的安全底线：**能管理 ≠ 能读内容**。

### 7.4 存储建议

- 词汇表由 **AUTH-SPEC-001 Action Registry 统一维护**，不散落在代码里，也不由各业务 PRD 自行定义。
- 数据库**不建议**用 PostgreSQL 原生 `ENUM` 固化，以便后续扩展与迁移。
- 建议存为 `VARCHAR` + 应用层校验 + 契约 CI 校验词表。
- 动作注册信息需含 `risk_level` / `requires_audit` / `requires_approval` / `delegation_allowed`（AUTH-SPEC-001 §5.1）。

### 7.5 `sys_resource_acl.subject_type` 建议支持

`USER` / `ROLE` / `DEPARTMENT` / `GROUP` / `SERVICE`

> **支持类型 ≠ 已实现能力**。当前只有 `USER`/`ROLE` 有明确计算路径；`DEPARTMENT`/`GROUP`/`SERVICE` 需在实现时确认，并在本文标注实现状态。

---

## 8. 必须冻结的安全原则

| # | 原则 | 依据 |
|---|---|---|
| 1 | Java 是平台身份与授权唯一权威 | PRD §2、ADR-201 |
| 2 | Python 不信任客户端传入的角色或租户 Header | PRD §2、ADR-206 §4.2 |
| 3 | Delegation 不得扩大原始用户权限 | ADR-206 §7.3 |
| 4 | Tool 权限 = 用户 ∩ AgentVersion 绑定 ∩ Tool 策略 ∩ 资源范围 | PRD §8 |
| 5 | 私有会话所有权不被普通管理权限覆盖 | PRD §2 |
| 6 | 管理员跨租户操作须 Break-glass + 审计 | 本文件 §4 |
| 7 | 撤权后下一次受保护操作必须重新验证 | PRD §11、ADR-206 §13 |
| 8 | 审批一次性、参数绑定、CAS | ADR-207 §9 |
| 9 | 高风险操作在审批链路验证前禁用 | PRD §55 |
| 10 | 运维默认不具备业务内容读取权限 | 本文件 §3.3 |

---

## 9. 对下游文档的影响

| 文档 | 需同步内容 |
|---|---|
| `04-Java后端架构` | 四层校验点落位；Break-glass 实现；`sys_data_access_grant` 接入 |
| `05-Python-AI架构` | **Python 不感知角色**（§5）；仅校验 Delegation |
| `06-数据库设计` | 新增 `sys_data_access_grant`；`sys_permission.action` 用 §7 词汇表；`subject_type` 取值 |
| `07-接口与事件契约` | `403` 需区分四层；`auth/me` 权限结构；Break-glass 申请/审批接口 |
| `09-安全设计` | 权限负例测试（7 角色 × 4 层）；Break-glass 审计要求 |
| `02-系统架构` | Delegation 字段命名统一（§5.3 已指出 ADR-206 命名差异） |

---

## 10. 待确认（3 项，已从 7 项收敛）

| # | 事项 | 需谁确认 |
|---|---|---|
| 1 | Delegation 字段命名以 ADR-206 还是本文件为准 | 架构 |
| 2 | `DEPARTMENT`/`GROUP`/`SERVICE` 主体类型是否 P0 需要 | 数据库 + 产品 |
| 3 | Break-glass 是否需多级审批（当前设计为二次审批） | 安全 |

---

## 11. 变更记录

| 版本 | 日期 | 变更 |
|---|---|---|
| V0.1 | 2026-12-14 | 建立；7 角色 × 4 层初稿 |
| V1.0 | 2026-12-14 | 按 DEC-PRD-002 落地六项决策：角色改名、Break-glass 流程、Python 不感知角色、`sys_data_access_grant`、16 动作词汇表、OPS 10 项数据边界 |
| V1.2 | 2026-12-14 | **动作词汇表迁移到 AUTH-SPEC-001**：16 个全大写通用动作废弃，改用 `resource_type:operation`；L4 操作权限列补动作映射；决策⑥摘要同步 |