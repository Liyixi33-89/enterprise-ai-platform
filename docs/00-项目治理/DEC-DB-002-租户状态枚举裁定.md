# DEC-DB-002 租户状态枚举裁定

| 属性 | 内容 |
|---|---|
| 决策编号 | **DEC-DB-002** |
| 决策主题 | `sys_tenant.status` 状态枚举真源与 DDL CHECK 收敛（GAP-TC001-001） |
| 文档状态 | **`CONFIRMED`** |
| 决策日期 | 2026-12-16 |
| 关联文件 | `PRD-01` §5.2 PRD01-005、`ARCH-006` §3.3/§19.1、`DB-001` §6.1、`database/platform_db/ddl/01_sys_identity.sql`、`database/platform_db/migrations/V002__sys_identity.sql`、`docs/10-测试与验收/测试用例/TC-001-租户管理.yaml` |
| 阻塞范围 | `sys_tenant.status` 的 DDL 约束与 PRD-01 状态机不一致；TC-001 中 8 条用例引用了 GAP-TC001-001 |

---

# 0. 为什么要裁

在编写 `TC-001 租户管理` 用例集时发现租户状态枚举存在三方不一致（`GAP-TC001-001`）：

| 来源 | 状态集 |
|---|---|
| **`PRD-01` PRD01-005（业务需求真源）** | `PENDING` / `ACTIVE` / `SUSPENDED` / `DELETING` / `DELETED`（5 态） |
| `ARCH-006` §3.3 / §19.1 | 已按 PRD-01 修正为同样的 5 态（并注明「用户稿 `DISABLED` 不存在于 PRD-01」） |
| **`DB-001` §6.1 / `ddl/01_sys_identity.sql` 的 `ck_sys_tenant_status`** | `ACTIVE` / `SUSPENDED` / `DEACTIVATED`（3 态） |

`DB-001` 的 3 态与 PRD-01 的 5 态**互不包含**：
- 缺 `PENDING` / `DELETING` / `DELETED` → 租户初始化与删除流程无状态可表达（PRD-01 §5.2 的状态转换规则 `PENDING→ACTIVE`、`*→DELETING→DELETED` 无法落库）。
- 多出 `DEACTIVATED` → 与 PRD-01 的 `SUSPENDED` 语义重叠，会让「停用」出现两种叫法（ARCH-006 §19.1 已点名）。

**若不裁定，后果**：
- 应用按 PRD-01 写入 `PENDING`/`DELETING`/`DELETED` → 被 DDL CHECK 拒绝。
- 应用按 DDL 写 `DEACTIVATED` → 与 PRD-01 的停用语义 `SUSPENDED` 分裂。
- TC-001 中 8 条用例无法通过。

---

# 1. 事实核查

## 1.1 需求真源：`PRD-01` §5.2 PRD01-005

| 状态 | 含义 | 允许操作 |
|---|---|---|
| `PENDING` | 待初始化或待启用 | 初始化、配置 |
| `ACTIVE` | 正常使用 | 按权限使用平台功能 |
| `SUSPENDED` | 已停用 | 查询必要管理信息、恢复 |
| `DELETING` | 删除处理中 | 撤销新访问、执行清理 |
| `DELETED` | 已删除 | 按保留政策查询删除记录 |

**状态转换规则**（PRD-01 §5.2）：

- `PENDING` → `ACTIVE`：初始化完成并通过启用检查。
- `ACTIVE` → `SUSPENDED`：管理员执行停用。
- `SUSPENDED` → `ACTIVE`：授权管理员恢复。
- `ACTIVE` / `SUSPENDED` → `DELETING`：符合删除条件并完成必要审批。
- `DELETING` → `DELETED`：关联数据清理和必要确认完成。

PRD-01 §5.1 规则 3 还明确「新租户创建后进入**待初始化或待启用**状态」——即初始态是 `PENDING`，不是 `ACTIVE`。

## 1.2 架构文档：`ARCH-006` §3.3 / §19.1 已按 PRD-01 修正

`ARCH-006` §3.3 明确标注：

> **租户状态（唯一真源：`PRD-01` PRD01-006 + `SPEC-STATE-001`）**：`PENDING` / `ACTIVE` / `SUSPENDED` / `DELETING` / `DELETED`
>
> ❌ **用户稿的 `DISABLED` 状态不存在于 PRD-01**。租户停用统一用 `SUSPENDED`。

`ARCH-006` §19.1 同样记录：`PRD-01` 为真源，缺 3 态会使「租户初始化与删除流程无状态可表达」。

> ⚠️ 注：ARCH-006 §3.3 引用的编号 `PRD01-006` 实为笔误——PRD-01 中租户状态管理是 **`PRD01-005`**（`PRD01-006` 是「租户基础配置」）。本次裁定一并登记该编号笔误为 `GAP-DEC-DB-002-001`（见 §5），不在本次擅自改 ARCH-006 正文需求编号。

## 1.3 数据库设计：`DB-001` §6.1 与 DDL 仍是 3 态（落后）

`DB-001` §6.1「状态定义」表：

```
| ACTIVE | 正常使用 |
| SUSPENDED | 暂停使用 |
| DEACTIVATED | 已停用 |
```

`DB-001` §7.1 的 `sys_tenant` DDL 与权威源 `database/platform_db/ddl/01_sys_identity.sql`（以及 `V002__sys_identity.sql`）的约束：

```sql
CONSTRAINT ck_sys_tenant_status
    CHECK (status IN (
        'ACTIVE',
        'SUSPENDED',
        'DEACTIVATED'
    ))
```

## 1.4 其他位置核查

| 位置 | 现状 | 是否需改 |
|---|---|---|
| `database/platform_db/ddl/01_sys_identity.sql` | `ck_sys_tenant_status` 3 态；`status` 默认 `'ACTIVE'` | ✅ 改 |
| `database/platform_db/migrations/V002__sys_identity.sql` | 与 DDL 相同 | ✅ 改 |
| `docs/06-数据库设计/DB-001` §6.1 状态定义 + §7.1 DDL 块 | 3 态；默认 `ACTIVE` | ✅ 改（C3 文档↔DDL 一致性要求） |
| `database/platform_db/rollback/R002` | 只含 DROP 语句，不含状态约束 | 不改 |
| `database/platform_db/migrations/R__seed_dictionary.sql` | 系统租户 `id=0` 的 seed 用 `status='ACTIVE'` | 不改（系统租户按约定是 ACTIVE） |
| `database/platform_db/migrations/R__seed_system_defaults.sql` | 只涉及 `sys_role` 的 `status='ACTIVE'`，与租户无关 | 不改 |
| `python-ai` / `frontend` | 无 `sys_tenant` 或租户状态引用（代码尚未实现） | 不改 |
| `docs/10-测试与验收/测试用例/TC-001` | 引用 `GAP-TC001-001` | ✅ 改（gaps 收敛登记 + 8 条用例去掉 gap 引用） |
| `docs/00-项目治理/SPEC-STATE-001` §4.1 状态机总表 | 22 项中**没有**租户状态机 | ⚠️ 不改（本次裁定范围仅 `sys_tenant.status` 枚举；租户状态机入总表属规范补登，另登记见 §5） |

## 1.5 判定

`DB-001` / DDL 的 3 态是**未跟上 PRD-01 修订的落后稿**，与 ARCH-006 §19.1 已记载的「以 PRD-01 为准」相矛盾。`DOC-002` `DEP-ARCH-020` 虽标 `CLOSED`（称已修正），但当时只核对了 `ARCH-006` 与用户稿，未核对 `DB-001` / DDL。

**裁定：以 PRD-01 PRD01-005 的 5 态为唯一真源，DDL / 迁移 / DB-001 收敛到 5 态。**

---

# 2. 裁定

## 2.1 裁定一：`sys_tenant.status` 枚举 = PRD-01 的 5 态

| 项 | 裁定 |
|---|---|
| 合法状态集 | `PENDING` / `ACTIVE` / `SUSPENDED` / `DELETING` / `DELETED` |
| 唯一真源 | `docs/01-产品需求/PRD-01-平台基础与租户管理需求.md` §5.2 PRD01-005（语义与转换规则）；本裁定确认 DDL 约束对齐 |
| `DEACTIVATED` | **废弃**，不再作为合法状态（PRD-01 无此状态；停用统一用 `SUSPENDED`） |

## 2.2 裁定二：新租户初始态 = `PENDING`，列默认值同步改

`sys_tenant.status` 列默认值由 `'ACTIVE'` 改为 `'PENDING'`，与 PRD-01 §5.1 规则 3「新租户创建后进入待初始化或待启用状态」一致。

**为什么改默认值**：若保留 `DEFAULT 'ACTIVE'`，任何漏传 status 的 INSERT 都会把新租户直接置为可用，绕过 `PENDING→ACTIVE` 的启用检查（PRD-01 §5.2）。默认值应与「创建后的初始状态」一致。

> ⚠️ 系统租户 `id=0`（`R__seed_dictionary.sql` 显式 `VALUES (..., 'ACTIVE', ...)`）不受默认值影响，保持 `ACTIVE`。

## 2.3 裁定三：状态转换合法边（仅登记，不在 DDL 强制）

PRD-01 §5.2 的 5 条转换边：

```
PENDING → ACTIVE
ACTIVE → SUSPENDED
SUSPENDED → ACTIVE
ACTIVE | SUSPENDED → DELETING
DELETING → DELETED
```

**不在 DDL 用触发器强制转换**（保持与其它实体的做法一致：DB 只做枚举 CHECK，转换合法性由领域层/应用层校验）。`DELETED` 不可通过普通恢复回到 `ACTIVE`（PRD-01 §5.2 规则 6）由应用层拒绝。

## 2.4 裁定四：`PENDING` 是「未启用」，所有受保护业务操作必须拒绝

`PENDING` 租户与 `SUSPENDED` 一样不允许创建受保护业务操作（PRD-01 §5.1 规则 4「租户未启用前，不能创建正式 AI 运行任务」）。

---

# 3. 对既有文件的修改

| 文件 | 改动 |
|---|---|
| `database/platform_db/ddl/01_sys_identity.sql` | `sys_tenant.status` 默认值 `'ACTIVE'` → `'PENDING'`；`ck_sys_tenant_status` 3 态 → 5 态（含 `PENDING`/`DELETING`/`DELETED`，去 `DEACTIVATED`） |
| `database/platform_db/migrations/V002__sys_identity.sql` | 与 DDL 同步（同上两处） |
| `docs/06-数据库设计/DB-001` §6.1 | 「字段设计」默认值 `ACTIVE` → `PENDING`；「状态定义」表改 5 态；状态说明改 PRD-01 语义 |
| `docs/06-数据库设计/DB-001` §7.1 | DDL 块同步（默认值 + 5 态 CHECK），保持 C3 文档↔DDL 一致 |
| `docs/10-测试与验收/测试用例/TC-001-租户管理.yaml` | `GAP-TC001-001` 标记为已收敛（保留历史记录）；8 条用例的 `gaps` 引用移除 |
| `docs/00-项目治理/DOC-001` | 决策清单登记 `DEC-DB-002` |

---

# 4. 后果

## 4.1 正面

- DDL CHECK 与 PRD-01 状态机一致，`PENDING`/`DELETING`/`DELETED` 可落库。
- 初始态 `PENDING` + 列默认值 `PENDING`，新租户不会被漏传 status 直接置为可用。
- `DEACTIVATED` 清除，停用语义统一为 `SUSPENDED`，消除「停用两种叫法」。
- TC-001 的 8 条用例（TC-001-001/006/007/010/011/012/013/025）不再被枚举阻塞。

## 4.2 接受的代价

- `V002__sys_identity.sql` 是**已存在的迁移文件**。DB-013 §4.4.2 写明「已执行不可修改（Flyway checksum）」。
  - **本仓库现状**：尚无数据库环境执行过 migration（无生产/测试库，Java 工程未创建），因此改 `V002` 不产生 checksum 冲突。若未来已有环境执行过 V002，则必须改为新增 `V016__...` 迁移而不是改 V002。
  - 处置：本次按「尚未执行、直接改 V002」处理，并在提交说明中标注该前提。
- 不新增「状态机入 `SPEC-STATE-001` 总表」——本次只收敛枚举；登记为后续（§5）。

## 4.3 明确不承诺

- **不承诺** DDL 会强制状态转换合法性（仅枚举 CHECK，转换由应用层校验）。
- **不承诺** `ARCH-006` 的 `PRD01-006` 编号笔误在本裁定修正（仅登记）。

---

# 5. 遗留登记（不在本次范围）

| 编号 | 内容 | 建议 |
|---|---|---|
| `GAP-DEC-DB-002-001` | `ARCH-006` §3.3 / §19.1 把租户状态管理的需求编号写成 `PRD01-006`，PRD-01 中实际是 `PRD01-005`（`PRD01-006` = 租户基础配置） | 单独修正 ARCH-006 的编号引用（不影响本次 DDL 收敛） |
| `GAP-DEC-DB-002-002` | `SPEC-STATE-001` §4.1 状态机总表 22 项**不含租户状态机**，违反该规范 §4.4「不允许新增状态机时不登记到本表」 | 把「租户状态机（5 态）」补登进 SPEC-STATE-001（另开一次文档同步） |
| `GAP-DEC-DB-002-003` | `DOC-002` `DEP-ARCH-020` 标 `CLOSED`，但当时未核对 `DB-001`/DDL，导致本次不一致漏检 | 在 DOC-002 补注或更新该条 |

---

# 6. 验收

| 编号 | 验收项 | 通过条件 |
|---|---|---|
| DDB2-001 | DDL 枚举 5 态 | `ddl/01_sys_identity.sql` 的 `ck_sys_tenant_status` 为 `PENDING`/`ACTIVE`/`SUSPENDED`/`DELETING`/`DELETED` |
| DDB2-002 | `DEACTIVATED` 清除 | 全仓库 `.sql` 不再出现 `DEACTIVATED`（除本裁定历史说明） |
| DDB2-003 | 默认值对齐 | `sys_tenant.status` 默认值为 `PENDING` |
| DDB2-004 | 迁移同步 | `V002__sys_identity.sql` 与 ddl 一致 |
| DDB2-005 | 文档↔DDL 一致 | `check_ddl.py` C3 通过；DB-001 §6.1 与 §7.1 同 5 态 |
| DDB2-006 | 用例侧解除阻塞 | TC-001 中不再有 `GAP-TC001-001` 活跃引用（改标 resolved） |

---

# 7. 修订历史

| 版本 | 日期 | 内容 | 状态 |
|---|---|---|---|
| V1.0 | 2026-12-16 | 建立；裁定 `sys_tenant.status` 以 PRD-01 PRD01-005 的 5 态为唯一真源，DDL/迁移/DB-001 收敛（去 `DEACTIVATED`，加 `PENDING`/`DELETING`/`DELETED`），默认值改为 `PENDING`；登记 3 项遗留 | `CONFIRMED` |