# DEC-DB-001 数据库三项阻塞待决裁定

| 属性 | 内容 |
|---|---|
| 决策编号 | **DEC-DB-001** |
| 决策主题 | ①Java 迁移工具定版 ②集成凭据形态 ③Validate 回执 `INDETERMINATE` 传输层表达 |
| 文档状态 | **`CONFIRMED`** |
| 决策日期 | 2026-12-15 |
| 关联文件 | `技术选型.md`、`ARCH-010` §5.3、`DB-013`（`DB13-DEC-001`）、`PRD-14`（`INT-OPEN-001`/`002`）、`DB-014`（`DB14-DEC-001`）、`ARCH-013` §7.3/§7.4、`DB-016`（`DB16-DEC-002`）、`API契约` §3、`ADR-205` 决策 3 |
| 阻塞范围 | `database/platform_db/migrations/` 无法生成；`api_client_credential` 字段无法定稿；`ai_validation_receipt.validation_status` 与契约不匹配 |

---

# 0. 为什么这三项必须先关

| 待决 | 不关闭的后果 |
|---|---|
| `DB13-DEC-001` | `migrations/` 目录必须保持为空 → DB-013 的 CI 检查 C2（迁移链等价）无法运行 |
| `DB14-DEC-001` | `api_client_credential.credential_type` 只能写宽泛枚举 → 实施时需返工改表 |
| `DB16-DEC-002` | `validation_status` 三态与 `API契约` 布尔冲突 → 跨语言解析可能静默把 `INDETERMINATE` 当 `false` |

---

# 1. 裁定一：Java 迁移工具（`DB13-DEC-001`）

## 1.1 事实核查（先纠正一个误读）

| 来源 | 原文 |
|---|---|
| `技术选型.md` | 「Java数据 \| MyBatis/MyBatis-Plus、版本化SQL迁移 \| platform_db；**Flyway 迁移实施在 M0.1 确认**，不使用 Alembic 管理 Java 表」 |
| `ARCH-010` §5.3 | 「使用版本化 SQL Migration。**目标迁移工具需在 M0.1 兼容验证后锁定**。」 |
| `数据字典` 头部 | 「Java 采用版本化 SQL 迁移（**Flyway 实现选型在 M0.1 确认**），Python 采用 Alembic」 |

> ⚠️ **DB-013 §1 曾把「工具未定」当作「工具未知」。实际是：**
>
> **工具方向已是 Flyway**（三份文档一致），**未锁定的是精确版本**（M0.1 兼容验证）。
>
> 这不是「Flyway vs Liquibase 二选一」，而是「Flyway 的哪个版本能在 Spring Boot 3 + Java 21 下通过验证」。

## 1.2 裁定

| 项 | 裁定 |
|---|---|
| **迁移工具** | **Flyway**（`CONFIRMED`，三份真源一致） |
| **工具版本** | **仍待 M0.1 锁定**（`BLOCKED`，需兼容验证） |
| **`migrations/` 是否可生成** | ✅ **可以**，按 Flyway 命名规范 |
| **`ddl/` 命名** | **保持工具无关**（`01_sys_identity.sql`），不受此裁定影响 |

## 1.3 对 DB-013 的修正

**原 DB-013 §1 红线 1** 写「不冻结 Java 迁移工具」——**表述过强**，应修正为：

> ~~不冻结 Java 迁移工具~~
> → **工具已定为 Flyway（`CONFIRMED`）；仅版本待 M0.1 锁定**。`migrations/` 可按 Flyway 规范生成，但**必须标注版本待定**。

## 1.4 Flyway 命名规范（现在可定）

```
database/platform_db/migrations/
  V001__create_sys_tenant.sql
  V002__create_sys_user.sql
  V003__create_sys_organization.sql
  ...
  R__seed_dictionary.sql          -- Repeatable（字典种子）
```

| 前缀 | 含义 | 用途 |
|---|---|---|
| `V{三位数字}__` | Versioned | 结构变更（不可修改已执行） |
| `R__` | Repeatable | 字典/视图（内容变则重跑） |
| `U{数字}__` | Undo | ⚠️ **Community 版不支持**，见 §1.5 |

## 1.5 但 `U__`（undo）在 Community 版不可用 —— 必须记录

| 版本 | `U__` 支持 | 影响 |
|---|---|---|
| Flyway **Community** | ❌ **不支持** | 回滚只能靠「迁移失败自动回滚」（PostgreSQL 事务性）或手工脚本 |
| Flyway **Teams / Enterprise** | ✅ 支持 | 需商业授权 |

**裁定**：**按 Community 版设计**（成本最低），即：

- **不产出 `U__` 脚本**。
- 回滚能力按 `DB-013` §7 的三档执行（R-可逆用反向 SQL，R-不可逆只能备份恢复）。
- 反向 SQL 放 `database/platform_db/rollback/` 供**手工执行**，不由工具自动跑。

> ⚠️ 若 M0.1 采购 Teams 版，可后续补 `U__` —— 但**不得把「有 `U__`」当作初始前提**。

## 1.6 仍需 M0.1 验证的项（保留为 `BLOCKED`）

| # | 验证项 | 失败后果 |
|---|---|---|
| 1 | Flyway 版本与 Spring Boot 3 / Java 21 兼容 | 启动失败 |
| 2 | Flyway 与 MyBatis-Plus 共存（无 schema 初始化冲突） | 双重建表 |
| 3 | PostgreSQL 17 / pgvector 扩展迁移支持 | `CREATE EXTENSION` 失败 |
| 4 | `baseline-on-migrate` 策略（既有库接入） | 老库无法纳管 |

---

# 2. 裁定二：集成凭据形态（`DB14-DEC-001`）

## 2.1 事实核查

| 来源 | 原文 |
|---|---|
| `PRD-14` `INT-OPEN-001` | 「外部系统认证采用何种凭据模式 \| `OPEN` \| 明确服务主体认证方式及轮换策略」 |
| `PRD-14` `INT-OPEN-002` | 「是否支持 OAuth 2.0 / OIDC 第三方授权 \| `OPEN` \| 明确适用场景、授权服务器和令牌生命周期」 |
| `PRD-14` §13 边界 3 | 「**Webhook、OAuth、SDK 目前没有足够的源文档依据作为冻结需求**。已单独列为 `OPEN`」 |

## 2.2 裁定：**P0 只做 API Key；OAuth 留 P1 且不阻塞表结构**

| 项 | P0 | P1 |
|---|---|---|
| **API Key**（`X-API-Key` Header） | ✅ **实现** | — |
| **Client Secret**（`client_id` + `client_secret`） | ✅ **实现** | — |
| **OAuth 2.0 Client Credentials** | ❌ 不实现 | ⏳ 留 `credential_type` 扩展位 |
| **mTLS 客户端证书** | ❌ 不实现 | ⏳ 留扩展位 |
| **OIDC 用户委托** | ❌ 不实现 | ⏳ 依赖 `INT-OPEN-002` |

**理由**：

1. `PRD-14` §13 明确 OAuth **无足够源文档依据**，不能冻结为 P0。
2. API Key + Client Secret 已能覆盖 `INT-001`~`INT-004` 的全部验收标准。
3. **表结构不因此受阻** —— `credential_type` 是 `VARCHAR(32) + CHECK`，P1 扩展只需改 CHECK（`DB-013` §6.2 R2 兼容变更）。

## 2.3 `api_client_credential` 字段定稿

```sql
credential_type VARCHAR(32) NOT NULL
  CHECK (credential_type IN ('API_KEY','CLIENT_SECRET'))
  -- P1 扩展：'OAUTH2_CLIENT_CREDENTIALS', 'MTLS_CERTIFICATE'
```

| 字段 | P0 定稿 |
|---|---|
| `credential_type` | `API_KEY` / `CLIENT_SECRET` |
| `key_prefix` | 可读前缀（如 `ak_live_`），**非秘密** |
| `secret_hash` | **argon2id**（见 §2.4） |
| `expires_at` | **NOT NULL**，默认 90 天 |
| `rotated_from_id` | 轮换链 |

## 2.4 顺带裁定：Hash 算法（原 `DB14-DEC-002`）

| 候选 | 裁定 | 理由 |
|---|---|---|
| bcrypt | ❌ | 有 72 字节输入上限，API Key 可能超长 |
| **argon2id** | ✅ **采用** | 抗 GPU、无长度限制、OWASP 推荐 |
| PBKDF2 | ⚠️ 备选 | 若无 argon2 库 |

**实现约束**：
- `secret_hash VARCHAR(256)` 足够存 argon2id 编码串（典型 ~100 字符）。
- 参数：`memory=64MB, iterations=3, parallelism=1`（M0.1 可调）。

## 2.5 仍需留待的项

| 项 | 状态 | 说明 |
|---|---|---|
| `INT-OPEN-001` 正式关闭 | ⏳ | 本裁定给出 **P0 范围**，产品侧仍需确认 |
| `INT-OPEN-002` OAuth | ⏳ `OPEN` | **不阻塞表结构** |
| `DB14-DEC-003` 轮换重叠窗口 | ⏳ | 建议 7 天（可配置） |
| `DB14-DEC-007` 限额维度 | ⏳ `INT-OPEN-006` | 不阻塞凭据表 |

---

# 3. 裁定三：`INDETERMINATE` 传输层表达（`DB16-DEC-002`）

## 3.1 问题本质

| 层 | 当前定义 |
|---|---|
| **DB**（`ai_validation_receipt.validation_status`） | 三态：`PASS` / `FAIL` / `INDETERMINATE` |
| **契约**（`API契约` §3 `definitions/validate`） | 二值：`valid: boolean` |

**冲突**：三态无法装入二值。

### 为什么不能简单折叠

| 折叠方式 | 后果 |
|---|---|
| `INDETERMINATE` → `false`（当作失败） | 运维以为是配置错误，实际是引擎异常/超时 → **排查方向错误** |
| `INDETERMINATE` → `true`（当作通过） | **安全漏洞**：未经真实验证的配置被发布 |
| 丢弃 `INDETERMINATE`（只返回 PASS/FAIL） | 引擎无法表达「我不知道」 → **被迫在超时时猜一个答案** |

> 这与 `AUTH-SPEC-001` §9.4 的 `INDETERMINATE` 同源问题：**「`INDETERMINATE` 不能默认转换成 `ALLOW`」**。

## 3.2 裁定：**扩展契约，保留三态**

### 3.2.1 `API契约` §3 变更（兼容性：非破坏）

**变更前**：

```
POST /internal/v1/definitions/validate
  返回 valid/errors/engineProtocolVersion/receiptHash/expiry
```

**变更后**（新增 `validationStatus`，`valid` 保留为派生字段）：

```text
{
  "validationStatus": "PASS" | "FAIL" | "INDETERMINATE",
  "valid": true,                    // = (validationStatus == "PASS")，保留向后兼容
  "errors": [],
  "warnings": [],
  "engineProtocolVersion": "1.0",
  "contentHash": "sha256:...",      // 被校验配置的 Hash（新增）
  "receiptHash": "sha256:...",      // 回执自身防篡改
  "expiry": "2026-12-15T11:30:00Z"
}
```

**为什么这是「兼容变更」而非「破坏性变更」**：

| 方面 | 兼容性 |
|---|---|
| 新增字段 `validationStatus` | ✅ 兼容（旧客户端忽略未知字段） |
| `valid` 保留且语义不变 | ✅ 兼容（旧客户端继续用 `valid`） |
| `validationStatus` 与 `valid` 一致性 | **必须由服务端保证**：`valid == (validationStatus == 'PASS')` |

**旧客户端的行为**：`INDETERMINATE` 时 `valid=false` —— 保守失败（不会误放行），**安全但不可诊断**。新客户端应读 `validationStatus` 区分类别。

### 3.2.2 发布校验逻辑（`ADR-205` 决策 3）

```java
// 只有 PASS 才允许发布
if (!"PASS".equals(receipt.validationStatus)) {
    throw new PublishRejectedException(
        "VALIDATION_STATUS_" + receipt.validationStatus);
}
```

| 状态 | 能否发布 | 错误码 |
|---|---|---|
| `PASS` | ✅ | — |
| `FAIL` | ❌ | `CONFIG_VALIDATION_FAILED` |
| `INDETERMINATE` | ❌ | **`CONFIG_VALIDATION_INDETERMINATE`**（独立错误码，指示「重试或人工介入」） |

## 3.3 错误码注册

> 需在 `API契约` §9 错误码字典新增：

| code | HTTP | 含义 | 客户端处置 |
|---|---|---|---|
| `CONFIG_VALIDATION_FAILED` | 422 | 配置校验未通过（含具体 `errors`） | 修正配置后重试 |
| `CONFIG_VALIDATION_INDETERMINATE` | **503** | 校验无法判定（引擎异常/超时） | **可重试**，非配置问题 |

> ⚠️ **`INDETERMINATE` 用 503 而非 422**：422 表示「你的请求有问题」，503 表示「我暂时无法判断」——**责任方不同**。这与 `API契约` §9 `UPSTREAM_UNAVAILABLE` 用 503 同原则。

## 3.4 字段映射表更新（`ARCH-013` §7.3）

| 本文/DB 层 | 传输层（`API契约`） | 说明 |
|---|---|---|
| `validation_status`（三态） | `validationStatus`（三态）+ `valid`（派生布尔） | **三态为主，布尔为兼容** |
| `content_hash` | `contentHash`（**新增**） | 被校验配置的 Hash |
| `receipt_hash` | `receiptHash` | 回执自身防篡改 |

> ⚠️ **`API契约` 原只有 `receiptHash`，缺 `contentHash`** —— 这是 `ADR-205` 决策 3 六条件中「`receipt.content_hash == target.content_hash`」的必要字段。**必须同步新增**。

---

# 4. 三项裁定的连锁影响

## 4.1 需修改的文件

| 文件 | 改动 |
|---|---|
| `DB-013` §1 红线 1 | 「不冻结工具」→「工具已定 Flyway，版本待 M0.1」 |
| `DB-013` §4.4 | 补 Flyway 命名规范 + Community 无 `U__` 的限制 |
| `DB-013` §7.2 | 明确「按 Community 版设计」 |
| `DB-014` §4.2 | `credential_type` CHECK 锁定为两值；`secret_hash` 标注 argon2id |
| `DB-014` §13 | 关闭 `DB14-DEC-001`/`002` |
| `DB-016` §13 | 关闭 `DB16-DEC-002` |
| `ARCH-013` §7.3 | 映射表补 `contentHash` + `validationStatus` |
| `API契约` §3 | 新增 `validationStatus` + `contentHash` |
| `API契约` §9 | 新增两个错误码 |
| `DOC-002` | 关闭对应 `OPEN` 项 |

## 4.2 仍未关闭（不阻塞）

| 编号 | 事项 | 为何不阻塞 |
|---|---|---|
| `DB13-DEC-002`~`008` | Flyway 版本、Alembic 命名、CI PostgreSQL 版本等 | 均可 M0.1 定 |
| `INT-OPEN-002` | OAuth 支持 | 表结构已留扩展位 |
| `DB14-DEC-003`~`008` | 轮换窗口、分区、保留期等 | 参数可调，不改结构 |
| `DB16-DEC-001`/`003`~`007` | Schema 版本策略、回执有效期、分区 | 参数可调 |

---

# 5. 验收

| 编号 | 验收项 | 通过条件 |
|---|---|---|
| DECD-001 | Flyway 定版 | `migrations/` 按 Flyway 命名生成，标注版本待 M0.1 |
| DECD-002 | Community 限制记录 | DB-013 明确「无 `U__`，回滚走手工脚本」 |
| DECD-003 | 凭据 P0 范围 | `credential_type` 只有 `API_KEY`/`CLIENT_SECRET` |
| DECD-004 | OAuth 留位 | CHECK 可扩展，不改表结构 |
| DECD-005 | Hash 算法 | `secret_hash` 用 argon2id，列宽 256 足够 |
| DECD-006 | 三态保留 | `validation_status` 三态，`valid` 为派生 |
| DECD-007 | 一致性 | 服务端保证 `valid == (validationStatus=='PASS')` |
| DECD-008 | 错误码分离 | `FAILED` 422 vs `INDETERMINATE` 503 |
| DECD-009 | contentHash 补入 | `API契约` 有 `contentHash` 字段 |
| DECD-010 | 发布门禁 | 只有 `PASS` 可发布，其余拒绝 |

---

# 6. 修订历史

| 版本 | 日期 | 内容 | 状态 |
|---|---|---|---|
| **V1.0** | 2026-12-15 | 裁定三项阻塞待决：①Java 迁移工具 = **Flyway**（三份真源一致，仅版本待 M0.1；按 Community 版设计即无 `U__`）②集成凭据 P0 = **API Key + Client Secret**，OAuth/mTLS 留 P1 扩展位（`PRD-14` §13 明确 OAuth 无源文档依据）；Hash 用 **argon2id** ③`INDETERMINATE` **保留三态**：`API契约` 新增 `validationStatus` + `contentHash`，`valid` 降为派生布尔；新增 `CONFIG_VALIDATION_INDETERMINATE` 错误码（**503 非 422**） | **`CONFIRMED`** |

---

**文档状态：`CONFIRMED`。三项裁定已闭环，`migrations/` 可生成、`api_client_credential` 可定稿、`validation_status` 三态可跨层对齐。Flyway 精确版本仍 `BLOCKED` 于 M0.1 兼容验证，不影响结构设计。**