# DEC-DB-005 租户创建者与租户类型枚举裁定

| 属性 | 内容 |
|---|---|
| 决策编号 | **DEC-DB-005** |
| 决策主题 | ① 关闭 `TENANT-TYPE-DEFINE-001`（`tenant_type` 枚举回写产品文档）② 关闭 `GAP-TC001-005`（租户创建者 `created_by` 与审计落点） |
| 文档状态 | **`CONFIRMED`** |
| 决策日期 | 2026-12-16 |
| 关联文件 | `PRD-01` §5.1 PRD01-004 / §12.1 PRD01-024、`DB-001` §6.1、`DB-008` §18 `ai_audit_log`、`DEC-DB-004` §5、`database/platform_db/ddl/01_sys_identity.sql`、`database/platform_db/migrations/V002__sys_identity.sql`、`database/platform_db/seeds/01_dictionary.sql`、`docs/10-测试与验收/测试用例/TC-001-租户管理.yaml` |
| 阻塞范围 | `TENANT-TYPE-DEFINE-001`、`GAP-TC001-005`；TC-001-004 / TC-001-022 两条用例 |

---

# 0. 为什么要裁

`DEC-DB-004` 收口时留下两项（`DEC-DB-004` §5）：

| 编号 | 内容 |
|---|---|
| `TENANT-TYPE-DEFINE-001` | `tenant_type` 枚举未在产品文档定义（本次只给最小集 `ENTERPRISE/TEAM/TRIAL`） |
| `GAP-TC001-005` | 租户创建者（`created_by`）在 `sys_tenant` 无列，审计落库位置未定 |

两项都是「已落 DDL、但权威口径没写清」的状态——不改，下游（接口/审计/前端）会各按各的理解实现。

---

# 1. 事实核查

## 1.1 `TENANT-TYPE-DEFINE-001`

- `PRD-01` §5.1 PRD01-004 只写「租户类型 | 租户业务类型 | 是」，**未给枚举值**（全仓库检索仅此 1 行）。
- `DEC-DB-004` §2.2 已取最小初始集 `ENTERPRISE` / `TEAM` / `TRIAL`，并在 DDL 落了 `ck_sys_tenant_type`。
- `PRD-01` §5.1 PRD01-004 业务规则与验收标准均未提枚举。

**判定**：枚举**已在 DDL 冻结**，只需把该口径**回写 PRD-01**（产品文档是需求真源，不写则后续 PRD 评审会把它当「未定义」重新发明）。

## 1.2 `GAP-TC001-005`

`PRD-01` §5.1 PRD01-004：

- 业务规则 2：「租户创建必须记录**创建者**和创建时间」。
- 验收标准：「创建操作能够**追溯操作者**」。

现状：

| 位置 | 现状 |
|---|---|
| `sys_tenant` | 有 `created_at`，**无 `created_by`** |
| `DB-001` §6.1 | 「状态变更必须记录审计信息，审计表由 DB-008 负责」——只说状态变更，**没说租户创建** |
| `DB-008` §18 `ai_audit_log` | 有 `actor_type`/`actor_id`/`resource_type`/`resource_id`/`action_code`/`result`/`request_id`/`trace_id`/`occurred_at`；`actor_type` 枚举含 `USER`/`ADMIN`/`SERVICE`/`SYSTEM`/`API_CLIENT` |
| `sys_resource_acl` / `api_client` / `ops_incident` 等 | 大量表有 `created_by BIGINT NOT NULL` 列（但不一定建 FK） |
| 全仓库 | 无 `action_code='tenant:create'` 的落库定义（只在 `AUTH-SPEC-001` 动作表里有 `tenant:create`） |

**判定**：`PRD-01` 的「记录创建者」有两层含义：
1. **租户表上的 `created_by` 列**（主数据，可直接索引/查询）。
2. **`ai_audit_log` 的审计事件**（who/when/what，可追溯）。

两者都需要，但**主数据列是必要的**（「创建操作能够追溯操作者」的最直接落点，且与库内其它表 `created_by` 命名一致）。

---

# 2. 裁定

## 2.1 裁定一（`TENANT-TYPE-DEFINE-001`）：`tenant_type` 枚举回写 PRD-01

**枚举值**：`ENTERPRISE` / `TEAM` / `TRIAL`（与 `DEC-DB-004` §2.2 / DDL `ck_sys_tenant_type` 一致）。

**回写位置**：`PRD-01` §5.1 PRD01-004 的字段说明列。

| 字段 | 说明 | 是否必填 |
|---|---|---|
| 租户类型 | 租户业务类型：`ENTERPRISE`（企业）/ `TEAM`（团队）/ `TRIAL`（试用） | 是 |

**性质**：这是**把已冻结的 DDL 枚举回写需求文档**，不是新裁定新枚举。`DEC-DB-004` §2.2 的「最小初始集」措辞同步升级为「已回写 PRD-01」。

**扩展口径**：新增类型只需放宽 `ck_sys_tenant_type`（兼容变更，`DEC-API-003` §5.1 / `DEC-DB-004` §4.2）。

## 2.2 裁定二（`GAP-TC001-005`）：`sys_tenant` 新增 `created_by` 列

| 列名 | 类型 | 约束 | 说明 |
|---|---|---|---|
| `created_by` | `BIGINT` | **NOT NULL**，`fk_sys_tenant_created_by` → `sys_user (id)`，`ON DELETE RESTRICT` | 创建者（平台管理员 `sys_user.id`） |

**为什么 NOT NULL**：PRD01-004 规则 2「必须记录创建者」是硬要求；可空会让「追溯操作者」在缺值时静默失败。

**为什么 FK 是单列（不是 `(tenant_id, created_by)` 复合）**：`sys_user` 是**全局身份**（`DEC-DB-003` 已去掉 `tenant_id`），无法构成复合 FK。创建者是平台管理员，其身份是全局 `sys_user.id`；「该管理员是否属于目标租户」不是 `sys_tenant.created_by` 要表达的关系。

**为什么 `ON DELETE RESTRICT`**：创建者记录不能被物理删除（`sys_user` 用状态管理，不物理删；`RESTRICT` 与库内其它 FK 一致）。

## 2.3 裁定三：审计落点 = `ai_audit_log`，租户创建/启停/删除必须落该表

| 项 | 裁定 |
|---|---|
| 表 | **`ai_audit_log`**（`DB-008` §18） |
| `action_code` | 取 `AUTH-SPEC-001` §14.1 的动作码：`tenant:create` / `tenant:update` / `tenant:disable` / `tenant:delete` |
| `resource_type` | `'TENANT'` |
| `resource_id` | 目标租户 `id` 的字符串形式（`ai_audit_log.resource_id` 是 `VARCHAR(100)`） |
| `actor_type` | `'ADMIN'`（平台管理员操作）或 `'USER'`；具体由实现按调用者身份填 |
| `actor_id` | 操作者 `sys_user.id` |
| `result` | `SUCCESS` / `FAILED` / `DENIED`（`DB-008` §18.4 枚举） |

**为什么落 `ai_audit_log` 而不是新建表**：`DB-008` §18 已定义平台业务审计事件表，`PRD-01` §12.1「租户创建、启用、停用和删除」都在「必须生成审计记录」清单内；`DB-001` §6.1 也已指向 DB-008。

**与 `sys_tenant.created_by` 的关系**（两层都要）：
- `sys_tenant.created_by`：**主数据**列——谁建的户（直接查表、可索引）。
- `ai_audit_log`：**审计事件**——创建/启用/停用/删除全过程（可追溯、含 trace）。

## 2.4 裁定四：seed 的 `created_by` 取系统租户自身

`R__seed_dictionary.sql` / `01_dictionary.sql` 的 `INSERT INTO sys_tenant` 新增 `created_by` 列。

**为什么取 `0`（= `__SYSTEM__` 系统租户）**：seed 是平台初始化，没有真实管理员；`created_by=0` 表达「系统初始化」。

⚠️ **顺序依赖**：`fk_sys_tenant_created_by` → `sys_user (id)`，而 seed 的 `INSERT INTO sys_tenant` 在 `sys_user` 之前执行（同一 seed 文件内）——**必须保证被引用的 `sys_user` 行先存在**。

处置：**`created_by` 改为不带 FK 的单列**（只 NOT NULL），或 seed 先插系统用户。**本裁定取「不带 FK」**——理由：

1. 库内其它 `created_by` 列（`api_client` / `ops_alert_rule` / `integration_connection` 等）**大多不建 FK**（已核查：只有 `sys_resource_acl.created_by` 建了 FK）。
2. `created_by` 是**审计性归属**，允许指向历史用户（用户可能被停用/移除，但记录仍需保留）；建 FK + RESTRICT 会阻止用户清理。
3. 避免 seed 顺序耦合。

> ⚠️ 所以 `sys_tenant.created_by` 是 **`BIGINT NOT NULL`（无 FK）**——与 `api_client.created_by` 等保持一致。

---

# 3. 对既有文件的修改

| 文件 | 改动 |
|---|---|
| `docs/01-产品需求/PRD-01-平台基础与租户管理需求.md` | §5.1 PRD01-004 字段表「租户类型」说明补枚举 `ENTERPRISE/TEAM/TRIAL`；变更记录追加 V1.3 |
| `database/platform_db/ddl/01_sys_identity.sql` | `sys_tenant` 新增 `created_by BIGINT NOT NULL`；补 COMMENT |
| `database/platform_db/migrations/V002__sys_identity.sql` | 同 DDL |
| `database/platform_db/seeds/01_dictionary.sql` | 系统租户 INSERT 补 `created_by = 0` |
| `database/platform_db/migrations/R__seed_dictionary.sql` | 同 seed |
| `docs/06-数据库设计/DB-001` §6.1 | 字段表补 `created_by` 行；约束区补「创建者非空」；审计口径说明 |
| `docs/06-数据库设计/DB-001` §7.1 | DDL 块同步（C3 逐字一致） |
| `docs/06-数据库设计/DB-001` §15.1 | 测试 SQL 的 `INSERT INTO sys_tenant` 补 `created_by` 列 |
| `docs/06-数据库设计/数据字典.md` | `sys_tenant` 行补 `created_by` |
| `database/scripts/check_ddl.py` | §3.8 门禁扩：`sys_tenant.created_by` 存在且 NOT NULL |
| `docs/00-项目治理/DEC-DB-004-租户创建必填字段裁定.md` | §5 两项遗留标 `RESOLVED`（指向本裁定） |
| `docs/10-测试与验收/测试用例/TC-001-租户管理.yaml` | `GAP-TC001-005` 标 `RESOLVED`/`resolvedBy: DEC-DB-005`；2 条用例移除 gap 引用 |
| `docs/00-项目治理/DOC-001` | 登记 `DEC-DB-005` |

---

# 4. 后果

## 4.1 正面

- `TENANT-TYPE-DEFINE-001` 关闭：`tenant_type` 枚举在 PRD-01 有原文，不再是「DDL 单方面冻结」。
- `GAP-TC001-005` 关闭：租户创建者有两层落点（`sys_tenant.created_by` 主数据 + `ai_audit_log` 审计事件），`PRD01-004` 规则 2 可被验证。
- TC-001-004 / TC-001-022 解除阻塞。

## 4.2 接受的代价

- `sys_tenant.created_by` 无 FK → 无法在 DB 层保证指向存在的 `sys_user`（应用层负责）。
  - 与 `api_client.created_by` 等既有列一致（它们也无 FK）。
- `created_by` NOT NULL → 任何 `INSERT INTO sys_tenant` 必须带该列（含 seed 与测试 SQL，均已同步）。

## 4.3 明确不承诺

- 不承诺 `created_by` 的 FK 约束（见 §2.4）。
- 不承诺 `tenant_type` 枚举为终版（见 §2.1 扩展口径）。

---

# 5. 遗留登记

| 编号 | 内容 | 处置 |
|---|---|---|
| `TENANT-TYPE-DEFINE-001` | ✅ 已关闭（§2.1 回写 PRD-01） | `RESOLVED` |
| `GAP-TC001-005` | ✅ 已关闭（§2.2/§2.3 `created_by` + `ai_audit_log`） | `RESOLVED` |

剩余：`GAP-TC001-004`（租户管理错误码未注册）——不在本次范围。

---

# 6. 验收

| 编号 | 验收项 | 通过条件 |
|---|---|---|
| DDB5-001 | PRD-01 含枚举 | `PRD-01` §5.1「租户类型」行含 `ENTERPRISE`/`TEAM`/`TRIAL` |
| DDB5-002 | `created_by` 列存在 | `sys_tenant.created_by BIGINT NOT NULL` |
| DDB5-003 | seed 带 `created_by` | seed 的 `INSERT INTO sys_tenant` 含 `created_by` |
| DDB5-004 | 文档↔DDL 一致 | `check_ddl.py` C3 通过 |
| DDB5-005 | 门禁覆盖 | `check_ddl.py` §3.8 校验 `created_by` 存在且 NOT NULL |
| DDB5-006 | 用例解除阻塞 | TC-001 中 `GAP-TC001-005` 标 RESOLVED |

---

# 7. 修订历史

| 版本 | 日期 | 内容 | 状态 |
|---|---|---|---|
| V1.0 | 2026-12-16 | 建立；①`tenant_type` 枚举回写 PRD-01（关闭 `TENANT-TYPE-DEFINE-001`）②`sys_tenant` 新增 `created_by BIGINT NOT NULL`（无 FK，同既有列）③审计落点定为 `ai_audit_log`（`action_code=tenant:*`、`resource_type=TENANT`）④seed 补 `created_by=0` | `CONFIRMED` |