# DEC-DB-004 租户创建必填字段裁定

| 属性 | 内容 |
|---|---|
| 决策编号 | **DEC-DB-004** |
| 决策主题 | PRD01-004 创建租户必填字段在 `sys_tenant` 无列（GAP-TC001-003） |
| 文档状态 | **`CONFIRMED`** |
| 决策日期 | 2026-12-16 |
| 关联文件 | `PRD-01` §5.1 PRD01-004 / §5.3 PRD01-006、`DB-001` §6.1、`database/platform_db/ddl/01_sys_identity.sql`、`database/platform_db/migrations/V002__sys_identity.sql`、`database/platform_db/seeds/01_dictionary.sql`、`docs/10-测试与验收/测试用例/TC-001-租户管理.yaml` |
| 阻塞范围 | TC-001-001 / TC-001-003 / TC-001-021 三条用例；`sys_tenant` 缺 4 个 PRD01-004 必填字段 |

---

# 0. 为什么要裁

`PRD-01` §5.1 PRD01-004「创建信息至少包括」列出 8 个字段，其中 4 个是 **必填**：

| PRD 字段 | 必填 | `sys_tenant` 现状 |
|---|---|---|
| 租户名称 | 是 | ✅ `name` |
| 租户标识 | 是 | ✅ `code` |
| **联系人** | **是** | ❌ 无列 |
| **联系邮箱** | **是** | ❌ 无列 |
| **租户类型** | **是** | ❌ 无列 |
| **默认时区** | **是** | ❌ 无列 |
| 状态 | 系统控制 | ✅ `status`（PENDING） |
| 配额策略 | 可选 | ⚠️ 现落 `policy_json` |

`sys_tenant` 现有列：`code` / `name` / `status` / `policy_json` / `authorization_epoch` / `created_at` / `updated_at` / `row_version`。

**若不定裁**：创建租户接口的 4 个必填字段无落库位置，要么被迫丢弃（违反 PRD），要么各自塞进 `policy_json`（无结构约束、不可索引）。

---

# 1. 事实核查

## 1.1 `PRD-01` §5.1 PRD01-004 的字段要求

| 字段 | 说明 | 是否必填 |
|---|---|---|
| 租户名称 | 企业或组织名称 | 是 |
| 租户标识 | 平台唯一标识 | 是 |
| 联系人 | 租户管理联系人 | 是 |
| 联系邮箱 | 管理联系邮箱 | 是 |
| 租户类型 | 租户业务类型 | 是 |
| 默认时区 | 租户展示和业务时区 | 是 |
| 状态 | 初始状态 | 系统控制 |
| 配额策略 | 模型调用、存储等配额策略 | 可选 |

**业务规则 2**：「租户创建必须记录创建者和创建时间」——创建者问题另见 `GAP-TC001-005`（本次不裁）。
**§5.3 PRD01-006** 还把「默认时区」「默认语言」「成员加入策略」「默认角色策略」列为租户基础配置。

## 1.2 现有落点

| PRD 字段 | 现有落点 | 结论 |
|---|---|---|
| 租户名称 | `sys_tenant.name` | 已有 |
| 租户标识 | `sys_tenant.code` | 已有（`uk_sys_tenant_code`） |
| 联系人 | 无 | **缺** |
| 联系邮箱 | 无 | **缺** |
| 租户类型 | 无 | **缺** |
| 默认时区 | 无 | **缺** |
| 状态 | `sys_tenant.status` | 已有 |
| 配额策略 | `policy_json`（或 `ai_billing_plan`，DB-008） | 已有（可选） |

## 1.3 为什么不能全部塞 `policy_json`

`policy_json` 是「租户基础策略」的自由 JSON（仅 CHECK `jsonb_typeof = 'object'`）。

- **无结构约束** → 必填字段不填也能通过 DB。
- **不可索引** → 「按租户类型筛选」「按默认时区分组」要全表 JSON 提取。
- **不可校验** → 租户类型枚举、时区格式都无法在 DB 层约束。

PRD-01 把这 4 个字段列为「创建信息至少包括」，属于**租户主数据**，应有一等列。

## 1.4 其他文档的口径

- `PRD-01` §5.3 PRD01-006 明列「默认时区」为租户基础配置（企业管理员可修改）。
- `ARCH-004` §7 / `API契约`：服务端时间统一 UTC 传输；租户**默认时区**是展示/业务时区，不改变存储 UTC。
- `数据字典` `sys_tenant` 行只列 `code/name/status/policy_json/authorization_epoch`——**需同步补登**。
- 全仓库无 `tenant_type` 枚举定义（未冻结）。

---

# 2. 裁定

## 2.1 裁定一：`sys_tenant` 新增 4 列（全部 NOT NULL）

| 列名 | 类型 | 约束 | 说明 |
|---|---|---|---|
| `contact_name` | `VARCHAR(128)` | NOT NULL + `ck_sys_tenant_contact_name` CHECK `length(btrim(contact_name)) > 0` | 租户管理联系人 |
| `contact_email` | `VARCHAR(320)` | NOT NULL + `ck_sys_tenant_contact_email` CHECK `contact_email ~ '^[^@[:space:]]+@[^@[:space:]]+\.[^@[:space:]]+$'` | 管理联系邮箱 |
| `tenant_type` | `VARCHAR(32)` | NOT NULL + `ck_sys_tenant_type` CHECK `tenant_type IN ('ENTERPRISE','TEAM','TRIAL')` | 租户业务类型 |
| `default_timezone` | `VARCHAR(64)` | NOT NULL DEFAULT `'UTC'` + `ck_sys_tenant_timezone` CHECK `length(btrim(default_timezone)) > 0` | 租户展示/业务时区（IANA 名，如 `Asia/Shanghai`） |

## 2.2 裁定二：`tenant_type` 枚举取最小三值，标注「仅初始集」

**为什么是 `ENTERPRISE` / `TEAM` / `TRIAL`**：
- `PRD-01` 只说「租户业务类型」，**未枚举值**。
- `DEC-PRD-003` / `PRD-01` §3.1 的语境是「企业租户」→ `ENTERPRISE` 为默认主值。
- `TEAM`（团队/小组织）与 `TRIAL`（试用）是常见最小补充。
- ⚠️ **这是本次裁定的最小初始集，不是终版**：`TENANT-TYPE-DEFINE-001` 登记待产品评审确认；新增类型只需放宽 CHECK（属兼容变更，`DEC-API-003` §5.1）。

## 2.3 裁定三：`default_timezone` 默认 `'UTC'`，不校验 IANA 合法性

- `DEFAULT 'UTC'`：创建时未显式指定则取 UTC（与 `API契约` 时间统一 UTC 一致）。
- CHECK 只做**非空**校验（`length(btrim(...)) > 0`），**不在 DB 校验 IANA 名合法性**——应用层负责校验（同 `org_type` 等其它枚举的做法：DB 只做枚举/格式基础约束，语义由应用层）。
- ⚠️ 不建 `pg_timezone_names` 外键——那会把 PG 时区库耦合进表结构，且 `pg_timezone_names` 不是可引用对象。

## 2.4 裁定四：系统租户 `id=0` 的 seed 补 4 列值

`R__seed_dictionary.sql` / `01_dictionary.sql` 的 `INSERT INTO sys_tenant (id, code, name, status, policy_json)` 需补：

- `contact_name = 'Platform'`
- `contact_email = 'platform@internal.local'`
- `tenant_type = 'ENTERPRISE'`
- `default_timezone = 'UTC'`

**为什么改 seed**：新列全部 `NOT NULL`，seed 不补则 `INSERT` 直接违反 NOT NULL。系统租户是平台内置行（承载 `sys_permission` 动作模板），必须能建出来。

## 2.5 裁定五：`policy_json` 保留、配额策略继续走它

- `policy_json` 保持现状（`租户基础策略`，自由 JSON）。
- PRD01-004 的「配额策略（可选）」不新增列——仍可放 `policy_json`（或后续接 `ai_billing_plan`，DB-008）。
- 本次只把「必填的 4 个主数据字段」升为一等列。

---

# 3. 对既有文件的修改

| 文件 | 改动 |
|---|---|
| `database/platform_db/ddl/01_sys_identity.sql` | `sys_tenant` 新增 4 列 + 4 条 CHECK；补 COMMENT |
| `database/platform_db/migrations/V002__sys_identity.sql` | 同 DDL（迁移文件与 ddl 逐字一致） |
| `database/platform_db/seeds/01_dictionary.sql` | 系统租户 INSERT 补 4 列 |
| `database/platform_db/migrations/R__seed_dictionary.sql` | 同 seed（R__ 是 seeds 的 Flyway 形态） |
| `docs/06-数据库设计/DB-001` §6.1 | 字段表补 4 行；状态定义不变；约束区补 4 条 |
| `docs/06-数据库设计/DB-001` §7.1 | DDL 块同步（C3 要求逐字一致） |
| `docs/06-数据库设计/DB-001` §14.1/§15.1 | 验收表 + 初始化测试 SQL 同步（`INSERT INTO sys_tenant` 需带 4 列） |
| `docs/06-数据库设计/数据字典.md` | `sys_tenant` 行补 4 个字段 |
| `database/scripts/check_ddl.py` | 新增 §3.8 租户必填字段门禁（4 列存在 + CHECK 存在 + NOT NULL） |
| `docs/10-测试与验收/测试用例/TC-001-租户管理.yaml` | `GAP-TC001-003` 标 `RESOLVED`/`resolvedBy: DEC-DB-004`；3 条用例移除 gap 引用 |
| `docs/00-项目治理/DOC-001` | 登记 `DEC-DB-004` |

---

# 4. 后果

## 4.1 正面

- `PRD01-004` 的 6 个必填字段（含已有 2 个）全部在 `sys_tenant` 有一等列与 DB 约束。
- 租户类型可枚举、时区可索引、联系邮箱可格式校验——不再全靠 `policy_json`。
- TC-001-001 / 003 / 021 解除 `GAP-TC001-003` 阻塞。

## 4.2 接受的代价

- `tenant_type` 枚举值是本次**最小初始集**，产品若要求更多类型需放宽 CHECK（兼容变更）。
- 已有 `sys_tenant` 行（若有）新增 NOT NULL 列需回填——本仓库尚无任何环境执行过 migration（无库、Java 工程未创建），不涉及回填。
- `contact_email` 用正则做 DB 层格式校验（非 RFC 5322 完整校验）——足够拦住明显错误，精确校验在应用层。

## 4.3 明确不承诺

- 不承诺 `tenant_type` 枚举已冻结（见 §2.2 与 §5）。
- 不承诺 DB 校验 `default_timezone` 的 IANA 合法性（见 §2.3）。
- 不承诺创建者（`created_by`）问题——属 `GAP-TC001-005`，本次不裁。

---

# 5. 遗留登记（不在本次范围）

| 编号 | 内容 | 建议 |
|---|---|---|
| `TENANT-TYPE-DEFINE-001` | `tenant_type` 枚举未在产品文档定义（本次最小集 `ENTERPRISE/TEAM/TRIAL`） | 产品评审确认后回写 PRD-01 / 本裁定 |
| `GAP-TC001-005` | 租户创建者（`created_by`）在 `sys_tenant` 无列，审计落库位置未定 | 下一轮裁定（DEC-DB-005） |
| `DB001-DEC-002`（既有待确认） | 用户名规范化规则（`LOWER(username)`）仍待确认 | 沿用既有登记 |

---

# 6. 验收

| 编号 | 验收项 | 通过条件 |
|---|---|---|
| DDB4-001 | 4 列存在且 NOT NULL | `sys_tenant` 含 `contact_name`/`contact_email`/`tenant_type`/`default_timezone` 且均 NOT NULL |
| DDB4-002 | 4 条 CHECK 存在 | `ck_sys_tenant_contact_name` / `_contact_email` / `_type` / `_timezone` |
| DDB4-003 | `tenant_type` 枚举 3 值 | CHECK 含 `ENTERPRISE`/`TEAM`/`TRIAL` |
| DDB4-004 | `default_timezone` 默认 `UTC` | 列 DEFAULT 为 `'UTC'` |
| DDB4-005 | seed 可执行 | seed 的 `INSERT INTO sys_tenant` 带 4 列 |
| DDB4-006 | 文档↔DDL 一致 | `check_ddl.py` C3 通过 |
| DDB4-007 | 用例解除阻塞 | TC-001 中 `GAP-TC001-003` 标 RESOLVED |

---

# 7. 修订历史

| 版本 | 日期 | 内容 | 状态 |
|---|---|---|---|
| V1.0 | 2026-12-16 | 建立；裁定 `sys_tenant` 新增 `contact_name`/`contact_email`/`tenant_type`/`default_timezone` 4 列及 CHECK；`tenant_type` 最小集 `ENTERPRISE/TEAM/TRIAL`；`default_timezone` 默认 `UTC`；seed 同步；登记 3 项遗留 | `CONFIRMED` |