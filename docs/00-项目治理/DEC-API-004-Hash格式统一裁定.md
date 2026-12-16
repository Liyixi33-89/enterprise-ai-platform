# DEC-API-004 Hash 格式统一裁定

| 属性 | 内容 |
|---|---|
| 决策编号 | **DEC-API-004** |
| 决策主题 | 摘要字段格式统一：`sha256:` 前缀 vs 裸 64 位十六进制 |
| 文档状态 | **`CONFIRMED`** |
| 决策日期 | 2026-12-16 |
| 关联文件 | 全部 `*.schema.json` 的 hash 字段、`CONTRACT-003`/`004`、`ADR-206`/`207`、`ARCH-013`、`DB-005`/`007`/`011`/`016`、`database/**/ddl` |
| 解除的阻塞 | EV/SC 互操作（`Delegation.manifestHash` 与 `ExecuteRun.manifestHash` 必须字节可比） |

---

# 0. 为什么要裁

上一轮交付事件契约时暴露：`manifestHash` 在两类契约里格式不同——

| 位置 | 格式 |
|---|---|
| `contracts/security/*.schema.json`（SC-001~009）、`adapters/*`、`state/*` | `^sha256:[0-9a-f]{64}$`（带前缀） |
| `contracts/events/**`（EV-001~014） | `^[0-9a-f]{64}$`（裸 hex） |

**后果**：`Delegation.manifestHash` 与 `ExecuteRun.manifestHash` 若一个带前缀、一个不带，
字符串比较永远不相等 → 安全链（Manifest 绑定）和事件链（消息绑定）的 Hash 校验全部对不上。

---

# 1. 事实核查

## 1.1 数据库是执行点，且用的是裸 hex

扫描 `database/**/ddl/*.sql`，**26 个 hash 列全部**为 `CHAR(64)` / `VARCHAR(64)`，
且带格式约束 `~ '^[0-9a-f]{64}$'`。**整个 DDL 中没有任何 `sha256` 字样**。

| 示例 | 约束 |
|---|---|
| `ai_engine_db.engine_execution.manifest_hash` | `CHAR(64)`, `CHECK (manifest_hash ~ '^[0-9a-f]{64}$')` |
| `ai_engine_db.engine_execution.execution_config_hash` | `CHAR(64)`, 同约束 |
| `ai_engine_db.tool_execution.args_hash` | `CHAR(64)`, `CHECK (args_hash ~ '^[0-9a-f]{64}$')` |
| `platform_db.ai_approval.input_hash` | `CHAR(64)`, 同约束 |
| `platform_db.ai_document_version.sha256` | `CHAR(64)`, `CHECK (sha256 ~ '^[0-9a-f]{64}$')` |
| `platform_db.ai_manifest.manifest_hash` | `CHAR(64)`, 同约束 |

`python-ai/src/ai_platform/infrastructure/db/models.py` 镜像了同一批 `CheckConstraint`。

## 1.2 既有事件信封（早于本轮）就是裸 hex

`contracts/events/envelope/event-envelope.schema.json`（EV-001，上一轮之前已存在）：
`manifestHash` / `payloadHash` 的 `pattern` 均为 `^[0-9a-f]{64}$`。

## 1.3 带前缀的是本轮新写的安全契约

`sha256:` 前缀由本轮 SC-001~009（security/adapters/state，11 处 pattern）引入，
与既有事件信封、DDL 均不一致。

## 1.4 文档中的分歧

| 文档 | 形态 |
|---|---|
| `ARCH-013` | 明说「格式统一为 `sha256:<hex>`」 |
| `CONTRACT-003`/`004` | 有 `^sha256:[a-f0-9]{64}$` 的 pattern 行 |
| 其余 30+ 处示例（`ADR-206`/`207`、`DB-*`、`CONTRACT-*`） | 占位值 `sha256:...`（仅示意） |

## 1.5 一处真实缺口（不是分歧，是遗漏）

`platform_db.auth_delegation_issuance.manifest_hash` 是 **`VARCHAR(128)`，且没有格式 CHECK**
（其余 25 个 hash 列都是 `CHAR(64)` + 约束）。属 DDL 不一致。

> ✅ **已在 V1.1 修复**（2026-12-16）：改为 `CHAR(64)` 并加
> `CONSTRAINT ck_auth_delegation_manifest_hash CHECK (manifest_hash ~ '^[0-9a-f]{64}$')))`，同步 `V003__sys_authorization.sql` 与 `DB-002` 文档。详见 §7。

---

# 2. 裁定

## 2.1 裁定一：统一为**裸 64 位小写十六进制**

```
^[0-9a-f]{64}$
```

- **不带** `sha256:` 前缀
- 必须**小写**
- 长度固定 64
- 字段语义已由字段名承载（`manifestHash` / `argsHash` / `contentHash` …），
  算法不靠前缀表达

**理由**：

1. **数据库是执行点**。DDL 的 `CHECK` 是真正会拒绝写入的地方——26 个列全部裸 hex
   且已连同迁移做了等价性验证。改成带前缀要改 DDL + 迁移 + models.py，风险大收益小。
2. **既有事件信封已是裸 hex**（EV-001），说明这是仓库原生的约定。
3. `sha256:` 前缀是本轮新写安全契约时**引入的分歧源**，不是既有约定。
4. 字段名已说明算法：`manifestHash` 不会歧义。

## 2.2 裁定二：哈希算法标识不靠值前缀

| 需求 | 做法 |
|---|---|
| 算法版本 | 由契约的 `canonicalizationVersion` / `hashAlgorithm` 字段表达（`manifest.schema.json` 已有） |
| 算法变更 | 走 `schemaVersion` 升级，不靠值前缀区分 |

> 若未来要支持多种算法并存，须先出 ADR 引入带算法前缀的新字段形态，
> **不得**在本字段上混用两种格式。

## 2.3 裁定三：本裁定不触碰数据库

| 层 | 动作 |
|---|---|
| DDL / migrations | **不改**（已经是裸 hex） |
| `python-ai/models.py` | **不改**（已镜像 DDL 约束） |
| 契约 Schema | 改 11 处 pattern + 示例值 |
| Fixture | 改示例值 |
| 文档 | 改 pattern 行与算法表述；占位符示例一并去掉前缀 |

## 2.4 裁定四：CI 门禁

- 所有 hash 字段的 `pattern` **必须是** `^[0-9a-f]{64}$`
- 任何 schema 中出现 `^sha256:` 的 pattern → **FAIL**
- 示例值中出现 `sha256:` 前缀 → **FAIL**

---

# 3. 对既有文件的修改

| 文件 | 改动 |
|---|---|
| `contracts/security/*.schema.json`（7 个） | pattern 去前缀；示例值去前缀 |
| `contracts/adapters/*.schema.json`（2 个） | 同上 |
| `contracts/state/*.schema.json`（2 个） | 同上 |
| `contracts/compatibility/fixtures/{positive,negative}` | 示例值去前缀；NF-004 描述改写 |
| `CONTRACT-003`/`004` | pattern 行去前缀 |
| `ARCH-013` | 把「格式统一为 `sha256:<hex>`」改为裸 hex |
| `scripts/contracts/validate_contracts.py` | 新增 `check_hash_format_uniformity()` |

---

# 4. 后果

## 4.1 正面

- `Delegation.manifestHash`、`Manifest.integrity.manifestHash`、`ExecuteRun.manifestHash`、
  `ai_manifest.manifest_hash` 四处**字节可比**——安全链与事件链终于对得上。
- 契约与 DDL 一致，实现时不需要在读写边界做「去前缀/加前缀」转换。

## 4.2 接受的代价

- 文档中大量 `sha256:...` 占位示例需要改写（仅示意性文本，不影响机器校验）。
- 丢失「值自带算法标识」这点便利。由 `hashAlgorithm` 字段补偿。

## 4.3 明确不做

- 不引入新的 Hash 字段类型（如 `$defs.Hash256`）——各 schema 已有 `pattern`，改动面过大。
- 不改 DDL，不动已通过等价性验证的迁移。
- ~~不解决 `auth_delegation_issuance.manifest_hash VARCHAR(128)` 的遗漏~~ → **V1.1 已修复**（见 §7）。

---

# 5. 验收

| 编号 | 验收项 | 通过条件 |
|---|---|---|
| DAPI4-001 | pattern 一致 | 全库无 `^sha256:` 的 pattern |
| DAPI4-002 | 示例一致 | 示例值中无 `sha256:` 前缀 |
| DAPI4-003 | 与 DDL 一致 | 所有 hash 字段 `pattern` = `^[0-9a-f]{64}$` |
| DAPI4-004 | CI 门禁 | 出现 `sha256:` pattern 即 FAIL |
| DAPI4-005 | 文档同步 | `ARCH-013` / `CONTRACT-003`/`004` 已改 |

---


# 7. 后续发现（V1.1）

修复 `auth_delegation_issuance.manifest_hash` 时发现该缺口**不是孤例**。
在 `database/scripts/check_ddl.py` 新增三档统计后测得：

| 档 | 数量 | 说明 |
|---|---|---|
| **A. 有 hex 格式 CHECK**（`~ '^[0-9a-f]{64}$'`） | **23** | 合规 |
| **B. 只有长度 CHECK**（`length(col) = 64`） | **4** | 部分满足——能挡长度，挡不住非法字符 |
| **C. 无任何约束** | **18** | 完全缺失 |

即：**64-hex 摘要列中有 22 列仍未带 hex 格式 CHECK**。

本次只修 `auth_delegation_issuance` 一处，其余登记为后续待办：

| 项 | 状态 |
|---|---|
| B 档 4 列补 hex 格式 CHECK | ⏳ 待办 |
| C 档 18 列补 hex 格式 CHECK | ⏳ 待办 |
| C 档需先判断哪些列是「摘要」而非「普通字符串」 | ⏳ 需人工裁定 |

> ⚠️ C 档里 `ai_evaluation_dataset.hash` 等字段名不含 `_hash` 语义前缀，
> 需逐个确认是否真是摘要列——不能一刀切补 CHECK。

`check_ddl.py` 现在会持续报告这一统计（warn 级，不阻断）。

---

# 6. 修订历史

| 版本 | 日期 | 内容 | 状态 |
|---|---|---|---|
| V1.0 | 2026-12-16 | 统一为裸 64 位小写十六进制（与 DDL 26 个列 + 既有事件信封一致）；`sha256:` 前缀由本轮新写安全契约引入，予以移除；算法标识改由 `hashAlgorithm` 字段承担；CI 门禁拦截 `^sha256:` pattern | `CONFIRMED` |
| V1.1 | 2026-12-16 | 修复 `auth_delegation_issuance.manifest_hash`：`VARCHAR(128)` → `CHAR(64)` + `ck_auth_delegation_manifest_hash` CHECK；同步 V003 迁移与 DB-002 文档；`check_ddl.py` 新增 hash 列 CHECK 三档统计，暴露另有 22 列未带格式 CHECK（见 §7） | `CONFIRMED` |