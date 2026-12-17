# DEC-DB-006 成员邀请与成员管理建模裁定

| 属性 | 内容 |
|---|---|
| 决策编号 | **DEC-DB-006** |
| 决策主题 | 关闭 `GAP-TC002-001`（成员邀请无表/无端点/无错误码）；并随之关闭 `GAP-TC002-004`（成员相关错误码未注册） |
| 文档状态 | **`CONFIRMED`** |
| 决策日期 | 2026-12-17 |
| 关联文件 | `PRD-01` §6.2 PRD01-008 / §6.3 PRD01-009 / §12.1 PRD01-024、`DB-001` §6.10 / §7.2、`database/platform_db/ddl/01_sys_identity.sql`、`database/platform_db/migrations/V002__sys_identity.sql`、`database/platform_db/rollback/R002__sys_identity.sql`、`contracts/errors/error-catalog.yaml`、`contracts/openapi/java-platform/public-v1.yaml`、`docs/01-产品需求/AUTH-SPEC-001` §14.1、`database/platform_db/seeds/01_dictionary.sql`、`docs/10-测试与验收/测试用例/TC-002-用户与成员管理.yaml` |
| 阻塞范围 | TC-002-006 ~ 012、TC-002-019、TC-002-022（共 9 条邀请/成员类用例） |

---

# 0. 为什么要裁

`TC-002` 编写时发现 `PRD01-008`「邀请企业成员」全链路缺口（`GAP-TC002-001`）：

| 层 | 现状 |
|---|---|
| DDL | 全库无邀请表（`01_sys_identity.sql` 9 表 / `02_sys_authorization.sql` 5 表均无 invitation） |
| DB 文档 | `DB-001` 无邀请表设计章节 |
| OpenAPI | `public-v1.yaml` 无 `/members` 或 `/invitations` 端点 |
| 错误码 | `error-catalog.yaml` 无邀请类错误码（`GAP-TC002-004`） |
| 权限动作 | `AUTH-SPEC-001` §14.1 无 `member:*` 动作码，`seeds/01_dictionary.sql` 无 `member` 权限种子 |

**若不定裁**：PRD01-008 的「邀请信息 / 五种邀请状态 / 8 条业务规则 / 5 条验收标准」全部无落库位置，7 条邀请用例无法执行。

---

# 1. 事实核查

## 1.1 `PRD-01` §6.2 PRD01-008 的要求

**邀请信息**：被邀请用户的邮箱或登录标识、目标租户、初始角色、邀请有效期、邀请发起人、邀请状态。

**邀请状态**（5 态）：`PENDING` / `ACCEPTED` / `EXPIRED` / `REVOKED` / `REJECTED`。

**业务规则 8 条**：
1. 邀请必须绑定唯一租户。
2. 邀请令牌必须具有时效性和防重放能力。
3. 邀请令牌不能直接代表登录凭证。
4. 接受邀请前必须完成用户身份验证。
5. 邀请过期后不能继续使用。
6. 已撤销邀请不能再次接受。
7. 邀请不能授予超出邀请人权限范围的角色。
8. **同一租户对同一用户的重复邀请应有明确处理规则**。

**验收标准**：过期邀请无法接受 / 撤销邀请后原邀请链接失效 / 未完成身份验证不能加入租户 / 邀请不能跨租户使用 / 邀请角色超过操作者授权范围时必须拒绝。

## 1.2 现有表与约束惯例（DB-001 / DDL）

- `sys_tenant_member`（`DEC-DB-003`）：`(tenant_id, user_id)` 唯一，状态 `ACTIVE/SUSPENDED/REMOVED`；8 个复合外键指向其 `(tenant_id, user_id)`。
- `sys_role`：`(tenant_id, id)` 唯一，供同租户复合外键引用（`uk_sys_role_tenant_id`）。
- `sys_tenant`：`id` 唯一（`uk_sys_tenant_id`），租户外键统一 `REFERENCES sys_tenant (id)`。
- Hash 列格式（`DEC-API-004`）：64 位小写十六进制字符串 + `CHECK (col ~ '^[0-9a-f]{64}$')`（`check_ddl.py` §3.5 门禁）。
- 邮箱格式校验先例：`sys_tenant.contact_email` 的 `CHECK (contact_email ~ '^[^@[:space:]]+@[^@[:space:]]+\.[^@[:space:]]+$')`（`DEC-DB-004`）。
- 所有租户业务表 `tenant_id NOT NULL`，`UNIQUE (tenant_id, id)` 支撑同租户复合外键。

## 1.3 错误码与动作码现状

- `error-catalog.yaml` 45 码（`DEC-API-007` 后），无 `MEMBER_*` / `INVITATION_*` 前缀码。
- `CONTRACT-015` §3.2 领域前缀表列有 `USER | 用户与角色`，但**无** `MEMBER`。
- `AUTH-SPEC-001` §14.1 动作码有 `user:*`（4 个）和 `role:*`（5 个），**无** `member:*`。

---

# 2. 裁定

## 2.1 裁定一：新增 `sys_member_invitation` 表（`01_sys_identity.sql` + `V002__sys_identity.sql`）

### 字段

| 列 | 类型 | 约束 | 说明 |
|---|---|---|---|
| `id` | `BIGINT` | `IDENTITY` PK | 邀请 ID |
| `tenant_id` | `BIGINT` | NOT NULL | 目标租户（邀请绑定唯一租户，PRD01-008 规则 1） |
| `invitee_email` | `VARCHAR(320)` | NOT NULL | 被邀请用户邮箱（规则：邮箱或登录标识取邮箱；PRD 允许二选一，本裁定统一以邮箱为邀请标识） |
| `role_id` | `BIGINT` | NOT NULL | 初始角色（同租户角色，复合 FK） |
| `status` | `VARCHAR(24)` | NOT NULL DEFAULT `'PENDING'` | 邀请状态 5 态（见下） |
| `token_hash` | `CHAR(64)` | NOT NULL | 邀请令牌的 SHA-256 摘要（**不存明文令牌**）；防重放 / 时效 / 链接失效定位 |
| `inviter_user_id` | `BIGINT` | NOT NULL | 邀请发起人（同租户成员，复合 FK） |
| `expires_at` | `TIMESTAMPTZ` | NOT NULL | 邀请有效期截止 |
| `accepted_by` | `BIGINT` | NULL | 接受者（同租户成员，复合 FK；接受事务内写入） |
| `accepted_at` | `TIMESTAMPTZ` | NULL | 接受时间 |
| `revoked_at` | `TIMESTAMPTZ` | NULL | 撤销时间 |
| `created_at` / `updated_at` | `TIMESTAMPTZ` | NOT NULL DEFAULT CURRENT_TIMESTAMP | 通用字段 |
| `row_version` | `BIGINT` | NOT NULL DEFAULT 0 | 乐观锁 |

### 约束

| 约束 | 定义 |
|---|---|
| `uk_sys_member_invitation_tenant_id` | `UNIQUE (tenant_id, id)`（同租户复合外键支撑） |
| `uk_sys_member_invitation_token_hash` | `UNIQUE (token_hash)`（防重放：同一令牌哈希仅对应一条邀请） |
| `fk_sys_member_invitation_tenant` | `(tenant_id) → sys_tenant (id)` RESTRICT |
| `fk_sys_member_invitation_role` | `(tenant_id, role_id) → sys_role (tenant_id, id)` RESTRICT（**角色归属同租户**，库层阻止跨租户角色） |
| `fk_sys_member_invitation_inviter` | `(tenant_id, inviter_user_id) → sys_tenant_member (tenant_id, user_id)` RESTRICT（**邀请人必须是该租户成员**） |
| `fk_sys_member_invitation_accepted_by` | `(tenant_id, accepted_by) → sys_tenant_member (tenant_id, user_id)` RESTRICT（**接受者必须成为该租户成员**后才可写入） |
| `ck_sys_member_invitation_status` | `status IN ('PENDING','ACCEPTED','EXPIRED','REVOKED','REJECTED')`（与 PRD01-008 5 态一致） |
| `ck_sys_member_invitation_email` | `invitee_email ~ '^[^@[:space:]]+@[^@[:space:]]+\.[^@[:space:]]+$'`（与 `sys_tenant.contact_email` 同风格） |
| `ck_sys_member_invitation_token_hex` | `token_hash ~ '^[0-9a-f]{64}$'`（`DEC-API-004` hash 格式） |
| `ck_sys_member_invitation_expiry` | `expires_at > created_at`（有效期必须为正） |
| `ck_sys_member_invitation_row_version` | `row_version >= 0` |

### 索引

| 索引 | 定义 | 用途 |
|---|---|---|
| `uk_sys_member_invitation_pending_email` | `UNIQUE (tenant_id, LOWER(invitee_email)) WHERE status = 'PENDING'`（部分唯一） | **重复邀请规则**（PRD01-008 规则 8）：同一租户同一邮箱**同时只允许一条 PENDING 邀请**；再邀请须先撤销旧邀请或复用旧邀请（由应用层选择，DB 层兜底） |
| `idx_sys_member_invitation_tenant_status` | `(tenant_id, status)` | 租户邀请列表 |
| `idx_sys_member_invitation_expires` | `(expires_at) WHERE status = 'PENDING'` | 过期邀请扫描 |

### 邀请状态机（本裁定）

```
PENDING ──accept（完成身份验证 + 未过期）──▶ ACCEPTED
PENDING ──revoke（管理员撤销）────────────▶ REVOKED
PENDING ──超过 expires_at ────────────────▶ EXPIRED（惰性判定/定时标记）
PENDING ──被邀请人显式拒绝──────────────▶ REJECTED
ACCEPTED / REVOKED / EXPIRED / REJECTED 为终态，不可再接受
```

> ⚠️ **`PENDING` → `EXPIRED` 的时点判定**：以 `expires_at` 与当前时间比较为准（应用层判定），
> 数据库层只约束 `status` 枚举与 `expires_at > created_at`。过期邀请的接受返回
> `MEMBER_INVITATION_STATE_CONFLICT`（409）。
>
> ⚠️ **`token_hash` 不存明文**：邀请链接/令牌只在创建响应中一次性返回，服务端只存 SHA-256；
> 校验接受时对来令牌求 hash 后按 `uk_sys_member_invitation_token_hash` 定位。

## 2.2 裁定二：新增 `MEMBER` 错误码模块 + 4 个错误码（module=`MEMBER`）

`CONTRACT-015` §3.2 领域前缀表无 `MEMBER`（仅有 `USER | 用户与角色`）——新增 `| MEMBER | 成员与邀请 |`。
`validate_contracts.py` 的 `prefix_of` 补 `"MEMBER": "MEMBER_"`；新增 `check_member_error_codes` 门禁。

| 错误码 | HTTP | 语义 | 客户端处置 |
|---|---|---|---|
| `MEMBER_INVITATION_NOT_FOUND` | **404** | 邀请不存在，或调用方无权查看（不区分，避免探测存在性）；**跨租户使用邀请亦归此码** | 确认邀请 ID 与租户上下文 |
| `MEMBER_INVITATION_ALREADY_EXISTS` | **409** | 同租户同邮箱已存在 PENDING 邀请（`uk_sys_member_invitation_pending_email` 冲突） | 先撤销旧邀请，或复用既有邀请 |
| `MEMBER_INVITATION_STATE_CONFLICT` | **409** | 邀请当前状态不允许该操作（过期 / 已撤销 / 已接受 / 已拒绝后再接受或撤销） | 查询邀请状态后再操作 |
| `MEMBER_INVITATION_TOKEN_INVALID` | **403** | 邀请令牌无效 / 签名不符 / 不属于当前租户上下文 / 被当作登录凭证使用 | 重新获取合法邀请，或正常登录 |

**为什么 `MEMBER_INVITATION_TOKEN_INVALID` 用 403 不用 401**：401 = 认证缺失（`UNAUTHORIZED` / `AUTH_TOKEN_EXPIRED`）；此处身份有效但邀请令牌绑定校验失败（`CONTRACT-015` §5.2「401 表示认证缺失或无效；403 表示身份有效但没有执行权限」）。"邀请令牌当登录凭证"尝试 → 该 token 不是 Access Token → `UNAUTHORIZED` 401（由认证层拒绝）。

**与已有码的边界**：
- 「邀请角色超出邀请人授权范围」（PRD01-008 规则 7 / TC-002-012）→ **复用 `ACCESS_DENIED` 403**（语义就是「无动作权限」），不新建同义码。
- 「接受前未完成身份验证」（规则 4 / TC-002-011）→ **复用 `UNAUTHORIZED` 401**（认证层）。
- 「租户上下文不匹配」→ 既有 `TENANT_CONTEXT_MISMATCH` 403（`DEC-API-005`）。

## 2.3 裁定三：新增 4 个 `member:*` 动作码（`AUTH-SPEC-001` §14.1 + 权限种子）

PRD01-008 / PRD01-009 / PRD01-010 要求「企业管理员可以邀请/移除成员」——动作码属于 `AUTH-SPEC-001` §14.1「平台与身份管理」：

| 动作码 | 说明 | 风险 | resource_type |
|---|---|---|---|
| `member:view` | 查看租户成员 | LOW | `member` |
| `member:invite` | 邀请租户成员 | HIGH | `member` |
| `member:disable` | 停用租户成员 | HIGH | `member` |
| `member:remove` | 移除租户成员 | HIGH | `member` |

同步 `database/platform_db/seeds/01_dictionary.sql` 与 `migrations/R__seed_dictionary.sql`（两份保持逐字一致）：
- 新增 `-- ---------- member（4 个） ----------` 块（插在 `user` 块之后）；
- 动作总数 97 → **101**，资源类型 23 → **24**（新增 `member`）；
- 风险分布：CRITICAL 8 / HIGH 37 / MEDIUM 33 / LOW 23。

## 2.4 裁定四：新增 4 个公网端点（`public-v1.yaml` + `API契约` §2）

| Method | Path | operationId | 说明 |
|---|---|---|---|
| POST | `/api/v1/tenants/{tenantId}/invitations` | `createMemberInvitation` | 创建邀请（PENDING） |
| POST | `/api/v1/invitations/{invitationId}/accept` | `acceptMemberInvitation` | 接受邀请（PENDING → ACCEPTED） |
| POST | `/api/v1/invitations/{invitationId}/revoke` | `revokeMemberInvitation` | 撤销邀请（PENDING → REVOKED；原链接失效） |
| POST | `/api/v1/tenants/{tenantId}/members/{userId}/remove` | `removeTenantMember` | 移除租户成员（`sys_tenant_member.status=REMOVED` + 撤销该租户角色分配） |

**为什么用 POST + 动作后缀**（`…/accept`、`…/revoke`、`…/remove`）：与 `API契约` §2 既有风格一致
（`/api/v1/ai/runs/{runId}/cancel`、`/resume`），状态迁移语义明确、不改变已有资源集合语义。
`public-v1` 端点组数 23 → **27**。

**接受 / 撤销 / 移除的状态语义**（与裁定一状态机一致）：
- `accept`：须已完成身份验证（否则 401 `UNAUTHORIZED`）；过期 / 已撤销 / 已接受 / 已拒绝 → 409 `MEMBER_INVITATION_STATE_CONFLICT`；成功则 `status=ACCEPTED`、写 `accepted_by` / `accepted_at`，并建立 `sys_tenant_member` 成员关系（ACTIVE）+ 分配初始角色。
- `revoke`：仅 `PENDING` 可撤销 → `REVOKED`（`revoked_at`）；其他状态 → 409 `MEMBER_INVITATION_STATE_CONFLICT`。
- `remove`：`sys_tenant_member.status='REMOVED'`，撤销该用户在该租户的 `sys_user_role` 分配；**不影响其他租户成员关系**；**不级联删除其创建的业务资源**（PRD01-009）。

## 2.5 裁定五：门禁与文档同步

| 文件 | 改动 |
|---|---|
| `database/platform_db/ddl/01_sys_identity.sql` | 新增 `sys_member_invitation`（表数 9→10）+ COMMENT |
| `database/platform_db/migrations/V002__sys_identity.sql` | 同 DDL（逐字一致） |
| `database/platform_db/rollback/R002__sys_identity.sql` | 加 `DROP TABLE IF EXISTS sys_member_invitation;`（在成员表之前）+ 索引注释 |
| `database/scripts/check_ddl.py` | 新增 §3.9 成员邀请门禁（表存在 / 5 态 / token hex CHECK / 部分唯一索引 / 3 个复合 FK）；§3.7 成员表 FK 计数 8→10（原 8 + 邀请表 2） |
| `contracts/errors/error-catalog.yaml` | modules 补 `MEMBER`；新增 4 码（45→49） |
| `contracts/errors/modules/member.yaml` | **新建**（4 码视图） |
| `scripts/contracts/validate_contracts.py` | `prefix_of` 补 `MEMBER`；新增 `check_member_error_codes` |
| `contracts/openapi/java-platform/public-v1.yaml` | 新增 4 个路径（23→27 组） |
| `docs/07-接口与事件契约/API契约.md` | §2 增一行（成员邀请/接受/撤销/移除）；§9 增「成员与邀请」表 |
| `docs/07-接口与事件契约/CONTRACT-002` §9.2 | 前缀清单补 `MEMBER_` |
| `docs/07-接口与事件契约/CONTRACT-015` §3.2 | 前缀表补 `| MEMBER | 成员与邀请 |` |
| `docs/07-接口与事件契约/CONTRACT-001` | 端点 23→27 组；错误码 45→49；模块视图 12→13；合计 91→95 |
| `docs/07-接口与事件契约/Errors/README.md` | 计数刷新（49 / 13 模块视图 / `MEMBER_` 4） |
| `docs/01-产品需求/AUTH-SPEC-001` §14.1 | 新增 4 个 `member:*` 动作码；变更记录 V1.3 |
| `database/platform_db/seeds/01_dictionary.sql` + `migrations/R__seed_dictionary.sql` | 新增 member 块；97→101 动作 / 23→24 资源类型 / 风险分布更新 |
| `docs/06-数据库设计/DB-001` | §6.10 新增成员邀请表节；§4.1 ER + §4.2 关系；§5 表清单 9→10；§7.2 DDL 块追加；§8 索引；§14 验收；§18 完成标准 9→10 / 38→40 项；§6.6 动作数 97→101 |
| `docs/06-数据库设计/数据字典.md` | 加 `sys_member_invitation` 行 |
| `docs/06-数据库设计/ER图.md` | 加 3 条边（`sys_tenant`/`sys_role`/`sys_tenant_member` → `sys_member_invitation`） |
| `docs/06-数据库设计/DB-013` | 81→82 表；97→101 动作 |
| `database/README.md` | 107→108 / platform 81→82 / `01_sys_identity.sql` 9→10 / seeds 97→101 |
| `docs/10-测试与验收/测试用例/TC-002-用户与成员管理.yaml` | `GAP-TC002-001` 与 `GAP-TC002-004` 标 `RESOLVED`；移除用例中 gap 引用；`target`/`assert` 更新为具名端点与错误码 |
| `docs/00-项目治理/DOC-001` | 登记 `DEC-DB-006` |

---

# 3. 后果

## 3.1 正面

- `GAP-TC002-001` 关闭：`PRD01-008` 的邀请信息 / 5 态 / 8 条规则全部有落库位置（表 + 状态机 + 约束）。
- `GAP-TC002-004` 随之关闭：`MEMBER_*` 4 码注册，邀请类错误可断言具名码。
- `AUTH-SPEC-001` §14.1 补齐 `member:*` 4 动作，权限种子可实例化到 `sys_permission`（`tenant_id=0`）。
- 邀请表通过 `(tenant_id, role_id)` / `(tenant_id, inviter_user_id)` 复合外键，在库层阻止跨租户角色与跨租户邀请人。

## 3.2 接受的代价

- `sys_member_invitation` 引入 2 个新的 `REFERENCES sys_tenant_member (tenant_id, user_id)` → `check_ddl.py` §3.7 计数 8→10（原 8 个 `DEC-DB-003` 改指 FK 仍保留）。
- 权限种子 `sys_permission(tenant_id=0)` 从 97 条增至 101 条（+`member` 4 动作），资源类型 23→24。
- `public-v1` 端点组数 23→27。
- 邀请标识统一取**邮箱**（PRD 允许「邮箱或登录标识」二选一；不另设 `invitee_username` 列）——如产品要求按用户名邀请，需后续放宽。

## 3.3 明确不承诺

- 不承诺邀请邮件/通知的发送实现（属通知域）。
- 不承诺 `PENDING → EXPIRED` 的自动定时标记（应用层惰性判定即可，DB 不建触发器）。
- 不承诺资源移交 / 员工离职移交（`GAP-TC002-003`，不在本轮范围）。
- 不承诺 `REJECTED` 的独立端点（被邀请人显式拒绝；可由 `accept` 的拒绝语义或后续补充端点承载，本裁定只保留状态枚举）。

---

# 4. 遗留登记（不在本次范围）

| 编号 | 内容 | 建议 |
|---|---|---|
| `GAP-TC002-002` | 用户全局停用状态命名不一致（PRD-01 `SUSPENDED` vs `sys_user` DDL `DISABLED/LOCKED`，成员表 `ACTIVE/SUSPENDED/REMOVED`） | 下一轮裁定 |
| `GAP-TC002-003` | 移除成员后资源处理与责任转移无设计（PRD01-009 规则 / PRD01-010 规则 4） | 下一轮裁定 |
| `GAP-TC002-005` | 组织管理（PRD01-011/012，P1）未纳入本轮范围 | 待排期 |

---

# 5. 验收

| 编号 | 验收项 | 通过条件 |
|---|---|---|
| DDB6-001 | 邀请表存在 | `sys_member_invitation` 在 `01_sys_identity.sql` 与 `V002__sys_identity.sql` |
| DDB6-002 | 5 态状态枚举 | `ck_sys_member_invitation_status` 含 `PENDING/ACCEPTED/EXPIRED/REVOKED/REJECTED` |
| DDB6-003 | 令牌哈希格式 | `token_hash CHAR(64)` + `ck_sys_member_invitation_token_hex`（`^[0-9a-f]{64}$`） |
| DDB6-004 | 重复邀请规则 | 部分唯一索引 `uk_sys_member_invitation_pending_email`（`WHERE status='PENDING'`）存在 |
| DDB6-005 | 复合 FK 同租户 | `(tenant_id, role_id)` → `sys_role`、`(tenant_id, inviter_user_id)` / `(tenant_id, accepted_by)` → `sys_tenant_member` |
| DDB6-006 | 回滚覆盖 | `R002__sys_identity.sql` 含 `DROP TABLE IF EXISTS sys_member_invitation;` |
| DDB6-007 | 错误码注册 | `MEMBER` 模块 + 4 码（`MEMBER_INVITATION_*`）在 `error-catalog.yaml`，视图 `modules/member.yaml` 覆盖 |
| DDB6-008 | 端点数同步 | `public-v1.yaml` 路径 23→27；`CONTRACT-001` 端点 27 组 / 错误码 49 / 模块视图 13 / 合计 95 |
| DDB6-009 | 动作码注册 | `AUTH-SPEC-001` §14.1 含 `member:*` 4 动作；两份 seed 含 member 块；101 动作 / 24 资源类型 |
| DDB6-010 | 文档↔DDL 一致 | `check_ddl.py` C3 PASS；`verify_docs.py` PASS（ER 与字典同步） |

---

# 6. 修订历史

| 版本 | 日期 | 内容 | 状态 |
|---|---|---|---|
| V1.0 | 2026-12-17 | 建立；① 新增 `sys_member_invitation`（5 态 + token_hash 64-hex + 部分唯一 PENDING 邮箱 + 3 复合 FK + 2 FK→成员表）；② 新增 `MEMBER` 模块与 4 个 `MEMBER_INVITATION_*` 错误码；③ `AUTH-SPEC-001` §14.1 补 4 个 `member:*` 动作码 + seeds 同步；④ `public-v1.yaml` 新增 4 个端点；⑤ `check_ddl.py` §3.9 门禁 + §3.7 计数 8→10；关闭 `GAP-TC002-001` / `GAP-TC002-004` | `CONFIRMED` |