# DEC-DB-003 租户成员关系拆分裁定

| 属性 | 内容 |
|---|---|
| 决策编号 | **DEC-DB-003** |
| 决策主题 | `sys_user` 全局身份与 `sys_tenant_member` 租户成员关系拆表（GAP-TC001-002） |
| 文档状态 | **`CONFIRMED`** |
| 决策日期 | 2026-12-16 |
| 关联文件 | `PRD-01` §3.2 / §6.2-§6.4 / §19.1.1、`DEC-PRD-003`（方案 B）、`ARCH-002` §7.2、`DB-001`、`DB-002`、`DB-014`、`DB-015`、`DB-016`、`database/platform_db/ddl/*.sql` |
| 阻塞范围 | `sys_user` 仍带单一 `tenant_id`，与 DEC-PRD-003「必须拆表」冲突；8 个复合外键指向 `sys_user(tenant_id, id)`；TC-001 的 TC-001-015 / TC-001-018 依赖成员表 |

---

# 0. 为什么要裁

在编写 `TC-001 租户管理` 用例集时发现（`GAP-TC001-002`）：

| 来源 | 现状 |
|---|---|
| **`DEC-PRD-003` §3（`CONFIRMED` 方案 B）** | 「`sys_user`（全局身份）与租户成员关系**必须拆表**」「不能在 `sys_user` 上挂单一 `tenant_id`」「成员表含 `tenant_id`/`user_id`/`status`/加入时间」 |
| `PRD-01` §19.1.1 | 同口径：「`sys_user`（全局身份）与租户成员关系**必须拆表**」 |
| `ARCH-002` §7.2 | Tenant 域核心表已列 `sys_tenant_member` |
| **`DB-001` / `ddl/01_sys_identity.sql`** | `sys_user` 带 `tenant_id BIGINT NOT NULL`，**没有**成员表 |
| 8 个复合外键 | 跨 5 个 DDL 文件引用 `sys_user (tenant_id, id)`：`sys_user_organization`、`sys_user_role`、`auth_session`、`sys_resource_acl`、`auth_delegation_issuance`、`api_client`、`ops_incident`、`ai_validation_receipt` |

**若不定裁**：
- 一个用户无法属于多个租户（`sys_user.tenant_id` 是单值）。
- 用户切换租户、单租户成员移除、全局停用账号三者无法区分。
- `sys_user_role` 的复合外键把「角色分配」绑死在「用户所属租户」上，无法表达「同一用户在租户 A 是管理员、在租户 B 是员工」。

---

# 1. 事实核查

## 1.1 `DEC-PRD-003` §3 已裁定（`CONFIRMED`）

| 方面 | 要求 |
|---|---|
| 数据模型 | `sys_user`（全局身份）与租户成员关系**必须拆表**，不能在 `sys_user` 上挂单一 `tenant_id` |
| 成员表 | 需独立的 `user_tenant_membership`（**或等价**），含 `tenant_id` / `user_id` / `status` / 加入时间 |
| 登录 token | 需承载「当前活跃租户」或拆分「身份令牌」与「租户上下文」 |
| 租户切换 | 必须重新验证成员关系 + 租户状态 |
| 邮箱唯一性 | **全局唯一**（跨租户不可重复），因同一邮箱对应同一全局用户 |
| 权限计算 | 按「用户 × 租户 → 成员角色 → 权限」，不跨租户继承 |
| 邀请 | 邀请绑定「用户 + 租户」 |
| 授权撤销 | 单租户移除影响该租户；全局停用影响全部租户（两级语义） |

## 1.2 `ARCH-002` §7.2 已有表名锚点

> | Tenant | `sys_tenant`、`sys_organization`、`sys_tenant_member` |

## 1.3 DDL 现状

`sys_user`（`01_sys_identity.sql`）：
- 有 `tenant_id BIGINT NOT NULL`、`uk_sys_user_tenant_id UNIQUE (tenant_id, id)`、`fk_sys_user_tenant`。
- 用户名为「租户内唯一」（`uk_sys_user_tenant_username ON (tenant_id, LOWER(username))`），与「全局唯一」冲突。
- 无成员表。

8 个 `(tenant_id, user_id) → sys_user(tenant_id, id)` 复合外键（跨 5 文件）：
`sys_user_organization`、`sys_user_role`、`auth_session`、`sys_resource_acl`（created_by）、`auth_delegation_issuance`、`api_client`（owner_user_id）、`ops_incident`（commander_id）、`ai_validation_receipt`（consumed_by）。

## 1.4 判定

DDL/DB-001 是 **DEC-PRD-003 生效前的旧稿**（`DEC-PRD-003` §5 落地状态：数据字典与数据库设计阶段均标「⏳ 待」）。本次按已生效的 `DEC-PRD-003` 落地。

---

# 2. 裁定

## 2.1 裁定一：新增 `sys_tenant_member`，`sys_user` 去 `tenant_id`

| 项 | 裁定 |
|---|---|
| 表名 | **`sys_tenant_member`**（`ARCH-002` §7.2 既有锚点；`DEC-PRD-003` §3 的 `user_tenant_membership` 为其「或等价」） |
| `sys_user` | **去掉 `tenant_id`** 及 `uk_sys_user_tenant_id` / `fk_sys_user_tenant`；成为全局身份表 |
| `sys_user` 唯一性 | `username` **全局**唯一（`uk_sys_user_username` on `LOWER(username)`）；`email` **全局**唯一（`uk_sys_user_email` on `LOWER(email)` WHERE email IS NOT NULL） |
| 成员表字段 | `tenant_id`、`user_id`、`status`、`joined_at`、`created_at`、`updated_at`、`row_version` |
| 成员表约束 | `UNIQUE (tenant_id, id)`（供复合外键）、`UNIQUE (tenant_id, user_id)`（同租户对同用户唯一）、`FK tenant_id → sys_tenant(id)`、`FK user_id → sys_user(id)`（**单列**，非复合） |

**成员表状态**（`PRD-01` PRD01-010，与用户全局状态分别维护）：

| 状态 | 说明 |
|---|---|
| `ACTIVE` | 正常 |
| `SUSPENDED` | 停用 |
| `REMOVED` | 已移除当前租户成员关系 |

**为什么 `sys_tenant_member.user_id → sys_user(id)` 是单列 FK**：`sys_user` 已无 `tenant_id`，无法构成复合 FK。成员关系表本身已有 `tenant_id` + `user_id`，租户边界由 `UNIQUE(tenant_id, user_id)` 保证。

## 2.2 裁定二：8 个复合外键改指 `sys_tenant_member (tenant_id, user_id)`

| 表 | 外键（原） | 外键（新） |
|---|---|---|
| `sys_user_organization` | `(tenant_id, user_id) → sys_user(tenant_id, id)` | `→ sys_tenant_member(tenant_id, user_id)` |
| `sys_user_role` | 同上 | 同上 |
| `auth_session` | 同上 | 同上 |
| `sys_resource_acl` | `(tenant_id, created_by)` | 同上 |
| `auth_delegation_issuance` | `(tenant_id, user_id)` | 同上 |
| `api_client` | `(tenant_id, owner_user_id)` | 同上 |
| `ops_incident` | `(tenant_id, commander_id)` | 同上 |
| `ai_validation_receipt` | `(tenant_id, consumed_by)` | 同上 |

**为什么**：这些表的语义都是「某个租户内的某个用户」，必须**同时**保证「用户存在」与「用户属于该租户」。改指成员表后：
- 同一用户在租户 A 的角色与租户 B 的角色可分属不同 `tenant_id`。
- 「用户已从租户移除」可通过成员关系状态（`REMOVED`）表达，而非物理删 `sys_user`。
- 复合 FK 的租户边界由 `sys_tenant_member (tenant_id, user_id)` 的 `UNIQUE` 承载。

## 2.3 裁定三：`sys_super` 状态与成员状态是**两级撤销语义**

| 操作 | 影响范围 | 对应字段 |
|---|---|---|
| 移除租户成员 | 仅该租户 | `sys_tenant_member.status = 'REMOVED'` |
| 全局停用账号 | 全部租户 | `sys_user.status = 'DISABLED'/'LOCKED'` |
| 租户停用 | 该租户全部成员 | `sys_tenant.status = 'SUSPENDED'` |

三者必须区分，不得混用（`DEC-PRD-003` §4.3）。

---

# 3. 对既有文件的修改

| 文件 | 改动 |
|---|---|
| `database/platform_db/ddl/01_sys_identity.sql` | `sys_user` 去 `tenant_id`（及 `uk_sys_user_tenant_id`/`fk_sys_user_tenant`/租户内唯一索引）；用户名/邮箱改全局唯一索引；新增 `sys_tenant_member`；2 个 FK 改指成员表；表数 8 → 9 |
| `database/platform_db/migrations/V002__sys_identity.sql` | 同 DDL |
| `database/platform_db/ddl/02_sys_authorization.sql` | 3 个 FK 改指成员表 |
| `database/platform_db/ddl/09_sys_integration.sql` | `fk_api_client_owner` 改指 |
| `database/platform_db/ddl/10_sys_operations.sql` | `fk_ops_incident_commander` 改指 |
| `database/platform_db/ddl/12_sys_manifest.sql` | `fk_ai_validation_receipt_consumer` 改指 |
| `database/platform_db/migrations/V003/V010/V011/V012` | 同 DDL（各 3/1/1/1 个 FK） |
| `database/platform_db/rollback/R002` | 加 `DROP TABLE sys_tenant_member`；索引注释同步 |
| `docs/06-数据库设计/DB-001` | §6.2 字段表去 `tenant_id` + 全局唯一约束；§6.9 新增 `sys_tenant_member`；表清单 8→9；ER 关系图与关系说明；索引汇总；唯一性验收；用户名唯一性测试 |
| `docs/06-数据库设计/DB-002/014/015/016` | 6 个 FK 引用行改指成员表 |
| `docs/06-数据库设计/数据字典.md` | `sys_user` 行改全局唯一；新增 `sys_tenant_member` 行 |
| `docs/06-数据库设计/ER图.md` | 新增 `sys_tenant_member` 顶点及与 `sys_user` 的关系；`sys_user_role`/`sys_user_organization` 改挂成员表 |
| `database/README.md` | 表数 106→107、platform 80→81、`01_sys_identity.sql` 8→9 |
| `docs/06-数据库设计/DB-013` | 表数 80→81 |
| `scripts/check_ddl.py`（database/scripts） | `sys_user` 豁免 `tenant_id` 警告；新增成员表回归门禁（§3.7） |
| `docs/10-测试与验收/测试用例/TC-001` | `GAP-TC001-002` 标 `RESOLVED`/`resolvedBy: DEC-DB-003`；2 条用例移除 gap 引用 |
| `docs/00-项目治理/DOC-001` | 登记 `DEC-DB-003` |

---

# 4. 后果

## 4.1 正面

- 一个用户可同时属于多个租户，各租户内角色独立（`DEC-PRD-003` 方案 B 落地）。
- 「移除租户成员 / 全局停用 / 租户停用」三级语义可表达。
- 邮箱全局唯一（跨租户不可重复）与「同一邮箱 = 同一全局用户」一致。
- TC-001-015（多租户权限不继承）与 TC-001-018（切换未加入租户被拒）解除阻塞。

## 4.2 接受的代价

- 用户 `username` 全局唯一 → 不同租户不能各自注册同名用户名（与旧稿「租户内唯一」不同）。
  - 这是 `DEC-PRD-003` §3「同一邮箱 = 同一全局用户」的必然结果。
- 8 个外键改指成员表 → 引用方若已按旧结构实现需同步改。
  - 本仓库尚无任何环境执行过 migration（无库、Java 工程未创建），故直接改 `V002`（同 DEC-DB-002 前提）。

## 4.3 明确不承诺

- 不承诺 `sys_tenant_member` 会自动随租户状态变化而更新成员状态（由应用层按 §2.3 执行）。
- 不承诺 `sys_user_role` 的 `role_id` 与成员关系的租户一致性由额外 CHECK 保证（由复合 FK + 应用层校验）。

---

# 5. 遗留登记（不在本次范围）

| 编号 | 内容 | 建议 |
|---|---|---|
| `GAP-DEC-DB-003-001` | `ARCH-006` §3.4 仍写 `sys_user` 核心字段含 `tenant_id` | 修正 ARCH-006 的用户模型描述（改为 `sys_user` 无 `tenant_id` + 成员表） |
| `GAP-DEC-DB-003-002` | `ARCH-006` §19.1 的租户状态机总表未含「成员状态」 | 补登状态机清单 |
| `GAP-DEC-DB-003-003` | `auth_session` / `auth_delegation_issuance` 仍含 `tenant_id`（会话绑定租户） | 保留（会话是租户内上下文），但其 `user_id` FK 已改指成员表 |

---

# 6. 验收

| 编号 | 验收项 | 通过条件 |
|---|---|---|
| DDB3-001 | `sys_user` 无 `tenant_id` | `ddl/01_sys_identity.sql` 的 `sys_user` 不含 `tenant_id` 列 |
| DDB3-002 | `sys_tenant_member` 存在 | DDL 含该表及 `UNIQUE(tenant_id,user_id)`、`UNIQUE(tenant_id,id)` |
| DDB3-003 | 8 个 FK 改指成员表 | 全库无 `REFERENCES sys_user (tenant_id, id)` |
| DDB3-004 | 表数一致 | `check_ddl.py` platform 81 表；C3 通过 |
| DDB3-005 | 文档↔DDL 一致 | `check_ddl.py` C3 通过 |
| DDB3-006 | 用例解除阻塞 | TC-001 中 `GAP-TC001-002` 标 RESOLVED |

---

# 7. 修订历史

| 版本 | 日期 | 内容 | 状态 |
|---|---|---|---|
| V1.0 | 2026-12-16 | 建立；裁定新增 `sys_tenant_member`、`sys_user` 去 `tenant_id`、8 个 FK 改指成员表、三级撤销语义 | `CONFIRMED` |