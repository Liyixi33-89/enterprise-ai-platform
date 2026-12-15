# DEC-API-002 Tool 参数摘要与规范化裁定

| 属性 | 内容 |
|---|---|
| 决策编号 | **DEC-API-002** |
| 决策主题 | ①`argsHash` / `argumentsHash` 命名统一 ②JSON 规范化标准定版（RFC 8785）③Tool 风险等级与网络策略的 Schema 归属 |
| 文档状态 | **`CONFIRMED`** |
| 决策日期 | 2026-12-15 |
| 关联文件 | `CONTRACT-004` §14.3、`CONTRACT-005` §7/§8.3/§9、`CONTRACT-006` §343、`CONTRACT-010` §7.1、`approx-ticket.schema.json`、`manifest.schema.json`、`DB-009` |
| 阻塞范围 | `approval-ticket.schema.json` 字段命名；Tool 策略 Schema；`argsHash` 跨端一致性 |

---

# 0. 为什么要裁

在落地 `CONTRACT-005`（Tool 执行策略）时发现三处横切问题，不裁定则后续契约各写各的：

| # | 问题 | 证据 |
|---|---|---|
| 1 | **字段命名不一致** | `CONTRACT-005`/`006` 用 `argumentsHash`；`CONTRACT-010`/`API契约.md`/已落地 Schema 用 `argsHash` |
| 2 | **规范化标准悬空** | `CONTRACT-010` §7.1：「具体采用哪一种 JSON Canonicalization 标准，应由后续安全决策冻结」；而 `CONTRACT-004` §14.3 已建议 RFC 8785 |
| 3 | **风险等级与网络策略无契约载体** | `CONTRACT-005` §7 定义 R0~R3、§9 定义 Network Policy，但均只有散文，无 Schema |

---

# 1. 事实核查

## 1.1 `argsHash` vs `argumentsHash` 分布

| 文档/文件 | 用词 | 出现位置 |
|---|---|---|
| `CONTRACT-005` | `argumentsHash` | §8.3 Approval Ticket 绑定字段、§13.3 执行记录 |
| `CONTRACT-006` | `argumentsHash` | §343、§972 |
| `CONTRACT-010` | **`argsHash`** | §7.1 定义式、§7.2 绑定字段、§538 |
| `API契约.md` §4 | **`argsHash`** | `approvals/{id}/consume` 请求体 |
| `approval-ticket.schema.json`（已落地） | **`argsHash`** | 必填字段 |
| **数据库 DDL** | **`args_hash`** | `ai_engine_db.tool_execution.args_hash`（`02_engine_result.sql:81`） |

**结论**：`argsHash` 在「定义源头」（`CONTRACT-010` 给出计算式）、「契约总表」（`API契约.md`）、「已落地 Schema」、「数据库 DDL」四处占多数。

`argumentsHash` 只在 `CONTRACT-005`/`006` 的**示例 JSON**中出现，未给出定义式。

## 1.2 数据库侧的实际命名

| 库 | 表.字段 | 说明 |
|---|---|---|
| `ai_engine_db` | `tool_execution.args_hash VARCHAR(64)` | Python 执行记录，`CHECK (args_hash ~ '^[0-9a-f]{64}$')` |
| `platform_db` | `ai_approval.input_hash CHAR(64)` | 平台审批记录，语义等同 |
| `platform_db` | `ai_approval_consumption.input_hash CHAR(64)` | 消费记录 |

> ⚠️ 注意：数据库用的是 `args_hash` / `input_hash`，**与两者的驼峰形式都不同**。
> 数据库命名是 snake_case（`DB-NAMING-001` 约定），契约层是 camelCase，属正常映射，不构成冲突。
> 但契约层内部必须统一。

## 1.3 规范化标准的既有表态

| 文档 | 表述 |
|---|---|
| `CONTRACT-004` §14.3 | 「**建议采用 RFC 8785** JSON Canonicalization Scheme（JCS）作为规范化候选方案」 |
| `CONTRACT-010` §7.1 | 「具体采用哪一种 JSON Canonicalization 标准，**应由后续安全决策冻结**」 |
| `manifest.schema.json`（已落地） | `integrity.canonicalization` 已 `enum: ["RFC8785"]` |

**现状**：Manifest 侧已按 RFC 8785 锁定，但 `argsHash` 侧仍悬空。二者若用不同标准，「配置快照」与「参数摘要」的可比性会被破坏。

---

# 2. 裁定

## 2.1 裁定一：统一为 `argsHash`

| 项 | 裁定 |
|---|---|
| 契约层字段名 | **`argsHash`**（camelCase） |
| 数据库列名 | **`args_hash`**（snake_case，保持不变） |
| `argumentsHash` | ❌ **废弃**，视为早期笔误 |

**理由**：

1. `argsHash` 有**明确定义式**（`CONTRACT-010` §504：`argsHash = SHA-256(canonicalize(normalizedArgs))`），`argumentsHash` 只在示例中出现。
2. `API契约.md`（契约总表）用 `argsHash`。
3. 已落地的 `approval-ticket.schema.json` 用 `argsHash`。
4. 数据库 `args_hash` 与 `argsHash` 是直接映射；改名为 `arguments_hash` 需改 DDL + 迁移 + 已落库数据。

**需修改的文件**：

| 文件 | 改动 |
|---|---|
| `CONTRACT-005` §8.3、§13.3 | `argumentsHash` → `argsHash` |
| `CONTRACT-006` §343、§972 | `argumentsHash` → `argsHash` |
| `CONTRACT-005` 附录/术语 | 标注 `argumentsHash` 为废弃别名 |

## 2.2 裁定二：JSON 规范化定版 RFC 8785 (JCS)

| 项 | 裁定 |
|---|---|
| 规范化标准 | **RFC 8785 JSON Canonicalization Scheme (JCS)** |
| 适用范围 | `manifestHash`、`argsHash`、`resourceScopeHash`、`validationReceipt.contentHash` —— **全部** 需要跨端比对的 Hash |
| 版本标识 | `canonicalizationVersion: "1"` |

**理由**：

1. `CONTRACT-004` §14.3 已建议，`manifest.schema.json` 已 `enum` 锁定。
2. `CONTRACT-010` §7.1 列出 9 项须解决的问题（字段顺序、数值表示、字符串编码、空值 vs 缺省、时间格式、数组顺序、Unicode 规范化、不允许字段、敏感字段），**RFC 8785 覆盖前 7 项**，后 2 项属于业务层归一化，须在规范化前完成。
3. 若 `manifestHash` 用 RFC 8785 而 `argsHash` 用别的，会出现「同一份数据两种摘要」，审计时无法交叉验证。

### 分工：规范化 ≠ 归一化

这是最容易混淆的地方，必须写清：

| 阶段 | 做什么 | 由谁定 |
|---|---|---|
| **归一化**（normalize） | 剔除不允许字段、脱敏敏感字段、统一时间格式为 UTC、明确空值 vs 缺省 | **业务契约**（各 `CONTRACT-00x` 定义） |
| **规范化**（canonicalize） | 字段顺序、数值表示、字符串转义、Unicode 形式、数组顺序保持 | **RFC 8785** |
| **摘要**（hash） | 对 Canonical JSON 的 UTF-8 字节计算 SHA-256 | 本裁定 |

> ⚠️ **顺序不可颠倒**：先归一化，再规范化，最后摘要。
> 若先规范化再剔除字段，摘要必然对不上。

### 仍未冻结的部分（如实登记）

| 项 | 状态 | 影响 |
|---|---|---|
| RFC 8785 的**实现库选型** | ⏳ 未定 | Java 与 Python 必须用**同一语义**的实现；若各用各的库，仍可能产生差异 |
| 归一化的具体规则（哪些字段剔除、敏感字段如何脱敏） | ⏳ 分散在各契约，未统一 | `argsHash` 跨 Tool 可能不可比 |
| 是否对 Manifest/审批票据单独数字签名 | ⏳ 待安全决策（`CONTRACT-004` §14.5） | 影响来源可信性 |

## 2.3 裁定三：Tool 风险等级与网络策略的 Schema 归属

`CONTRACT-005` 定义了 R0~R3 风险等级与 Network Policy，需要契约载体。

| 结构 | 归属文件 | 说明 |
|---|---|---|
| Tool 风险等级 | `contracts/security/tool-policy.schema.json`（新建） | 含 `riskLevel`、按 Action 的差异化风险、审批要求 |
| Network Egress 策略 | 同上文件的 `networkPolicy` 子结构 | 含 scheme/host/port 白名单、私网禁用、重定向策略、大小与超时上限 |
| Resource Scope（Tool 视角） | 同上文件的 `resourceScopes` 子结构 | 含 scopeType 枚举（EXACT/TENANT/ORGANIZATION/OWNED/FILTERED） |

**理由**：这三者共同构成「Tool 能否执行某个动作」的判定输入，拆成三个文件会迫使消费者同时加载三个才能判断，且它们的版本必须同步演进（PolicyVersion 是整体版本）。

## 2.4 裁定四：风险等级不得由模型降低

`CONTRACT-005` §7.4 已明确，但这是**安全边界**，需升格为可校验规则：

| 规则 | 强制方式 |
|---|---|
| `riskLevel` 来自 Java 管理的 Tool Action Policy | Schema 中 `riskLevel` 为必填，且**不接受来自模型参数** |
| 模型输出 / Prompt / Tool 参数**不得降低** `riskLevel` | 执行时服务端取 Policy 的等级，与模型声明取 **max()** |
| R3（CRITICAL）必须审批 | Schema 用 `if/then` 表达：`riskLevel=R3` 时 `approvalRequired` 必须为 `true` |

---

# 3. 对既有文件的修改

| 文件 | 改动 |
|---|---|
| `CONTRACT-005` | `argumentsHash` → `argsHash`（2 处）；§8.3 补充「规范化标准见 DEC-API-002」 |
| `CONTRACT-006` | `argumentsHash` → `argsHash`（2 处） |
| `CONTRACT-010` §7.1 | 把「待后续安全决策冻结」改为「已冻结为 RFC 8785，见 DEC-API-002 §2.2」 |
| `contracts/security/tool-policy.schema.json` | **新建** |
| `scripts/contracts/validate_contracts.py` | 新增：①全库扫描 `argumentsHash` 残留 ②`argsHash` 一致性 ③tool-policy 语义断言 |

---

# 4. 后果

## 4.1 正面

- `argsHash` 命名统一，跨契约可交叉引用。
- 规范化标准从「待定」变为「定版」，`manifestHash` 与 `argsHash` 可用同一套工具验证。
- 风险等级、网络策略、资源范围有了机器可读载体，可被 CI 校验。

## 4.2 接受的代价

- `CONTRACT-005`/`006` 需改 4 处字段名（纯文本替换，不涉及已落库数据）。
- RFC 8785 实现库未选型，**这条仍是隐患**：文档说用 RFC 8785，但两端的库若语义不同，摘要仍会不一致。本裁定只解决「标准是什么」，不解决「实现是否一致」。

## 4.3 明确不承诺

- **不承诺**「有了 RFC 8785 就一定能算出相同 Hash」。实现一致性须由双端对照测试证明（尚未建立）。
- **不承诺**归一化规则已统一。各 Tool 的「哪些字段剔除、敏感字段如何脱敏」仍分散定义。

---

# 5. 验收

| 编号 | 验收项 | 通过条件 |
|---|---|---|
| DAPI2-001 | 命名统一 | 全库无 `argumentsHash` 残留 |
| DAPI2-002 | 规范化定版 | `CONTRACT-010` §7.1 已改为 RFC 8785 |
| DAPI2-003 | Schema 落地 | `tool-policy.schema.json` 存在且校验通过 |
| DAPI2-004 | 风险等级强制 | R3 时 `approvalRequired` 必须 true（Schema 可校验） |
| DAPI2-005 | 网络策略封闭 | `allowPrivateNetworks` / `allowRedirects` 默认 false 且显式必填 |
| DAPI2-006 | CI 扫描 | 出现 `argumentsHash` 即 FAIL |

---

# 6. 修订历史

| 版本 | 日期 | 内容 | 状态 |
|---|---|---|---|
| V1.0 | 2026-12-15 | ①统一为 `argsHash`（有定义式 + 契约总表 + 已落地 Schema + DDL 四处支持）②规范化定版 RFC 8785，并区分「归一化 vs 规范化」两个阶段 ③风险等级/网络策略/资源范围合并入 `tool-policy.schema.json` ④风险等级不得由模型降低，R3 强制审批 | `CONFIRMED` |