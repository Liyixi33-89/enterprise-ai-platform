# ARCH-013：配置版本与运行 Manifest 架构设计

| 文档属性 | 内容 |
|---|---|
| 文档编号 | **ARCH-013** |
| 文档版本 | **V1.0-DRAFT** |
| 所属阶段 | **第二阶段：系统架构设计** |
| 架构基线 | V2.0-DUAL |
| 文档状态 | 待架构评审 |
| 上游文档 | ARCH-001、ARCH-002、ARCH-003、ARCH-005、ARCH-007、ARCH-008、ARCH-009、ARCH-010、ARCH-011、ARCH-012 |
| **真源依赖** | **`PRD-03` §10.3/§12（双 Hash 与 Run Manifest 需求真源）、`PRD-04` §6.3/§9（版本与 Generation）、`数据字典`（`ai_*_version` 实体与 `definition_hash`/`hash`/`validation_receipt`）、`ADR-208`（Task/Outbox/Inbox/Lease）、`ADR-206`（mTLS/Delegation）、`ADR-207`（审批）、`ARCH-005`（Outbox 归属）、`ARCH-007` §7（Epoch）、`ARCH-008`（执行安全）、`ARCH-011` §8/§9（服务身份与上下文）、`ARCH-012` §6（DocumentVersion/Generation）** |
| 关联需求 | PRD-02、PRD-03、PRD-04、PRD-15 |
| 建立日期 | 2026-12-15 |

> ### ⚠️ 本文补的是 `ADR-205` 的长期空位（必读）
>
> `DOC-001` §3.3 明示 **`ADR-205` 未建档（❌）**，而 `DEP-PRD-012` 已登记「`PRD-03` §10.3 双 Hash 结构 → `ADR-205`（**未建档**）」为 `OPEN`，并注明「ADR-205 建档时需覆盖」。
>
> **本文即为该空位的架构层落点**。但需明确：
>
> - **ARCH-013 不是 `ADR-205` 的替代品**。ADR 是**单点决策记录**（「为什么这样定」），ARCH 是**架构设计**（「整体怎么组织」）。
> - `ADR-205`（配置冻结 + Validate 回执绑定 Hash 后发布）**仍需独立建档**，作为单点决策固化。
> - 本文覆盖 `DEP-PRD-012` 所要求的**双 Hash 结构**内容（§5），但**双 Hash 的需求真源仍是 `PRD-03` §10.3**。

> ### ⚠️ 用户稿 §23.1 引用了 5 份未建档 ADR（必读）
>
> 用户稿 §23.1「必须保持一致的既有决策」列出 `ADR-204`/`ADR-205`/`ADR-209`/`ADR-210`/`ADR-212`，但 `DOC-001` §3.3 显示这 5 份**全部未建档（❌）**。
>
> **处置**：本文**保留其引用但显式标注状态**（见 §23.1），避免下游误认为已有可引用的决策正文。**不得把未建档 ADR 当作已冻结约束使用**。

> ### 本文定位（必读）
>
> **本文不是配置业务字段、双 Hash 职责或执行安全的第二次定义。**
>
> | 已有真源 | 覆盖内容 |
> |---|---|
> | **`PRD-03` §10.3** | **Prompt Config Hash vs Run Manifest Hash 双层职责 + 六条规则** |
> | **`PRD-03` §12** | **Run Manifest 记录项、冻结规则 8 条、动态授权与冻结分离** |
> | **`数据字典`** | **`ai_*_version` 实体、`definition_hash`/`hash`/`validation_receipt`、`engine_execution.manifest_json/hash`** |
> | **`ARCH-007` §7** | **双 Epoch（`auth_epoch`/`permission_epoch`）** |
> | **`ARCH-008`** | **Tool 权限交集、审批、Checkpoint 恢复** |
> | **`ARCH-011`** §8/§9 | **服务身份、Delegation、请求上下文** |
> | **`ADR-208`** | **Task/Outbox/Inbox/Lease/Fencing** |
>
> **本文职责**：把分散在 `PRD-03`/`数据字典`/各 ARCH 的约束**收敛为一套配置版本 → 发布校验 → Manifest 冻结 → 恢复兼容的完整机制**，并补足此前无归属的内容——**Canonical JSON 规范化、Validate Receipt 绑定与竞态、依赖图解析与 latest 禁令、Manifest Hash 计算边界、运行时能力兼容策略、配置撤回对在途 Run 的处置**。
>
> **凡与上述真源冲突，以真源为准。**

> ### V1.0 修正了 4 处问题
>
> 用户稿在**Hash 字段命名**、**Manifest 双层关系**、**版本状态机未登记**、**Validate 回执字段与数据字典不一致**四处需对齐。详见 §26。

---

# 1. 文档目标

## 1.1 建设目标

本架构定义平台配置版本管理、发布校验、运行配置冻结以及 Execution Manifest 的完整机制。

重点解决以下问题：

1. Java 管理的 Prompt、Model、Agent、Tool、Workflow 等配置如何形成不可变版本。
2. 多个配置之间存在依赖关系时，如何保证发布时引用的版本一致。
3. Java 如何确认 Python 已经具备执行指定版本的能力。
4. Python 如何获得准确的运行配置，而不是执行过程中读取最新配置。
5. 运行期间配置发生变化时，如何保证已有 Run 不被意外改变。
6. 配置冻结与动态授权如何共存。
7. Provider Key、访问凭据等秘密信息如何避免进入 Manifest。
8. 配置发布、撤回、禁用、回滚和历史运行如何保持可追溯。
9. 配置版本、索引 Generation、运行 Manifest 和执行 Checkpoint 如何区分。

## 1.2 核心原则

| 原则 | 说明 | 真源 |
|---|---|---|
| 配置管理唯一归属 | Java Platform 是平台管理配置的唯一权威 | `ADR-201` |
| 执行配置不可变 | Python 按指定 Manifest 执行，不读取最新版本替换当前运行配置 | `PRD-03` §12.3 |
| 版本引用显式化 | 每个运行依赖的配置必须明确绑定版本 | `PRD-03` §12.2 |
| 发布前执行校验 | Java 发布前调用 Python Validate，校验结果绑定准确版本和 Hash | `PRD-03` §10.3.2 规则 6 |
| 权限动态复查 | Manifest 冻结配置，**不冻结**用户、租户、ACL 和工具授权 | **`PRD-03` §12.4 原话** |
| 秘密独立管理 | Key 不进入配置快照、Manifest、MQ、SSE 或 Checkpoint | `PRD-03` §10.3.2 规则 1 + §「禁止保存秘密位置」 |
| 运行可追溯 | 每个 Run 能追溯到唯一 Manifest 和依赖版本集合 | 本文 §20 |
| 失败安全 | 校验失败、Hash 不匹配、授权服务不可用时不得绕过校验执行 | `ARCH-007` §15 |

## 1.3 非目标

本架构不负责：

- 定义所有配置对象的具体业务字段（真源：`数据字典` + 各 PRD）。
- 替代 PRD 中的 Prompt、Agent、Tool、Workflow 等业务需求。
- 重新定义 Java 与 Python 的数据库职责（真源：`ADR-203`）。
- 重新设计完整身份认证和授权体系（真源：`ARCH-006` + `AUTH-SPEC-001`）。
- 代替 `ARCH-007` 的多租户隔离设计。
- 代替 `ARCH-008` 的 Agent、Tool 与 Workflow 安全执行设计。
- 代替 `ARCH-011` 的 API 契约设计。
- 将 Python 变成第二套配置管理中心。
- 通过 Manifest 将用户授权永久固化。

# 2. 配置版本与运行 Manifest 的概念边界

本系统必须明确区分以下五种概念。

## 2.1 配置对象 Configuration

Configuration 是管理人员创建和维护的业务配置对象，例如 Model Provider 配置、Model Version 配置、Model Routing Policy、Prompt Template、Agent Definition、Tool Definition、Workflow Definition、Memory Policy、Knowledge Base 绑定策略。

配置对象由 Java Platform 管理。一个配置对象可以持续编辑，但编辑不应直接改变已经发布的版本。

## 2.2 配置版本 Configuration Version

Configuration Version 是配置对象某次确定内容的不可变快照。

```
Agent (ai_agent_config)
  ├── Agent Version 1 (ai_agent_version)
  ├── Agent Version 2
  └── Agent Version 3
```

版本创建后：不允许原地修改配置内容、不允许改变已经发布版本的依赖引用、不允许重新使用同一个版本号表示不同内容、修改配置必须生成新版本、已运行的 Run 继续使用原始绑定版本。

**版本状态与版本内容必须分离。**

建议版本生命周期：

```
DRAFT → VALIDATING → VALIDATED → PUBLISHED
             ↓                       ↓
     VALIDATION_FAILED          DEPRECATED
                                     ↓
                                 REVOKED
```

| 状态 | 含义 |
|---|---|
| `DRAFT` | 编辑中的草稿 |
| `VALIDATING` | 正在进行发布前校验 |
| `VALIDATION_FAILED` | 校验失败 |
| `VALIDATED` | 校验成功，尚未正式发布 |
| `PUBLISHED` | 已发布，可被符合条件的运行引用 |
| `DEPRECATED` | 不再建议新运行使用，历史运行仍可追溯 |
| `REVOKED` | 因安全或合规原因禁止继续使用 |

> ⚠️ **本状态机为本文首定义，尚未登记 `SPEC-STATE-001` §4.1**。`REVOKED` 不应被解释为删除历史版本，也不意味着已经运行的外部副作用可以撤销。已登记待办，见 §26.3。

## 2.3 发布版本 Published Version

Published Version 是通过完整发布流程、可以被运行引用的配置版本。发布必须同时满足：

1. 配置 Schema 校验通过。
2. 引用的依赖版本存在。
3. 所有依赖版本均符合发布状态要求。
4. 依赖 Hash 与实际配置内容一致。
5. Python 执行能力校验成功。
6. 校验回执与当前版本 Hash 一致。
7. Java 发布权限和审批要求满足。
8. 版本发布操作成功提交。

发布成功后，配置版本内容不可变。

## 2.4 Execution Manifest

Execution Manifest 是某个 Run 的完整、不可变的执行配置快照。

> ⚠️ **Manifest 内容项真源为 `PRD-03` §12.2**：至少记录 Prompt ID、Prompt Version ID、Prompt Version Hash、Model Version ID、Model Parameter Hash、Budget Policy Version、Template Engine Version、调用方资源版本、必要的非秘密执行配置。多 Prompt 时必须记录每个独立版本引用。本文 §9 在其上补充依赖集合与资源绑定，不重复其字段职责。

Manifest 必须包含：运行标识、租户和主体绑定信息、Agent / Workflow 等入口版本、依赖配置版本、资源绑定、配置内容 Hash、模型路由约束、执行预算、绝对 Deadline、运行时能力要求、Manifest Schema Version。

Manifest **不包含**：Provider API Key、数据库密码、永久访问 Token、用户可自行构造的授权角色、未经授权的 Tool、未经批准的资源访问范围、**需要动态复查的最终授权结论**（`PRD-03` §10.3.1「不含」列 + §12.4）。

## 2.5 Runtime Checkpoint

Checkpoint 是 Python 执行过程中用于恢复运行的状态快照。保存：当前执行节点、Agent 迭代次数、Workflow 节点状态、已完成的 Step、已提交的 Tool 调用结果引用、等待审批的业务状态引用、执行进度、Manifest ID 和 Hash。

**Checkpoint 不允许替代 Manifest。** 恢复时必须继续使用原 Manifest，并重新执行必要的权限、Deadline、资源和秘密租约检查（`PRD-03` §12.3 规则 6-7）。

# 3. 总体架构

## 3.1 架构关系

```
React 配置管理工作台
        |
        v
  Java Platform
        |
        +---> Configuration Draft (可编辑)
        |           |
        |           v
        |     Immutable Configuration Version
        |           |
        |           v
        |     Python Validate API  <----------> Validation Receipt
        |           |                              (绑定 content_hash
        |           v                                + dependency_hash)
        |     Java Publish Service
        |           |
        |           v
        |     Run Creation
        |           |
        |           v
        |     Execution Manifest (权威快照，Java 持有)
        |           |
        +-----------+---> Python AI Engine
                            |
                            +---> Execution Checkpoint
                            +---> Java Secret Lease API
                            +---> Java Authorization API
```

## 3.2 服务职责

| 能力 | Java Platform | Python AI Engine |
|---|---|---|
| 配置草稿 | 唯一管理方 | 不负责 |
| 配置版本 | 唯一管理方 | 按版本执行 |
| 配置发布 | 唯一管理方 | 提供执行能力校验 |
| 配置依赖解析 | 负责版本和资源绑定 | 校验执行图可执行性 |
| Manifest 生成 | 创建并保存权威运行快照 | 接收并验证 |
| Manifest 执行 | 不执行 AI 逻辑 | 唯一执行方 |
| Checkpoint | 保存必要查询投影或引用 | 执行状态权威 |
| 动态授权 | 唯一授权权威 | 调用 Java 进行复查 |
| Provider Key | 加密、轮换、禁用和授权 | 使用短期秘密租约 |
| 运行历史 | 管理入口和查询权限 | 保存执行事实 |

**重要约束：Java 不执行 AI 运行，Python 不管理平台配置版本。**

# 4. 配置对象与版本模型

## 4.1 配置对象类型（以数据字典为准）

| 配置类型 | 配置表 | 版本表 | 版本 Hash 字段 |
|---|---|---|---|
| Provider | `ai_provider_config` | — | — |
| Model | `ai_model_config` | `ai_model_version` | `definition_hash` |
| Prompt | `ai_prompt` | `ai_prompt_version` | `hash` |
| Knowledge Base | `ai_knowledge_base` | —（`profile_version` + `active_generation_id`） | — |
| Agent | `ai_agent_config` | `ai_agent_version` | `hash` |
| Tool | `ai_tool_config` | `ai_tool_version` | `hash` |
| Workflow | `ai_workflow_config` | `ai_workflow_version` | `hash` + `validation_receipt` |

> ⚠️ **实体与字段真源为 `数据字典` §2**。用户稿 §4.1 用 `Provider Version`/`Routing Policy Version`/`Memory Policy Version`/`Evaluation Version` 等名称，**数据字典中不存在对应版本表**（`ai_model_version` 有，Routing/Memory/Evaluation 无）。本文按数据字典收敛为**实际存在的表**，未建表者标注为待建，不虚构。详见 §26.1。

## 4.2 版本标识

| 字段 | 含义 | 数据字典对应 |
|---|---|---|
| `version_id` | 全局唯一版本标识 | 各版本表主键 |
| `tenant_id` | 租户归属 | 通用列 |
| `config_id` | 配置对象 ID | `agent_id`/`prompt_id`/`tool_id`/`workflow_id`/`model_id` |
| `version` | 对象内版本序号 | 各版本表 `version` 列 |
| `hash` / `definition_hash` | 规范化配置内容 Hash | `ai_prompt_version.hash`、`ai_agent_version.hash`、`ai_tool_version.hash`、`ai_workflow_version.hash`、`ai_model_version.definition_hash` |
| `status` | 版本状态 | `ai_prompt_version.status` 等 |

唯一性约束（数据字典已定）：`UK (tenant, <config>, version)`。

> ⚠️ **Hash 字段命名不统一是既有事实**：`ai_model_version` 用 `definition_hash`，其余版本表用 `hash`。本文**不强行统一**（那需要 DB 迁移决策），但在 Manifest 层统一以 `content_hash` 语义引用。详见 §26.1。

## 4.3 内容不可变约束

已发布版本禁止：修改 JSON 内容、替换依赖版本、修改 Tool 参数 Schema、修改模型约束、修改资源绑定、修改 Prompt 正文、修改执行预算、修改版本 Hash。

如果需要修改，必须创建新版本。

撤销、弃用、发布状态可以由 Java 管理，但不得通过修改配置正文改变历史内容。

> 真源：`PRD-03` §10.4「版本发布后不允许修改：模板正文、变量 Schema、模型绑定、参数配置、预算配置、Hash。任何行为变更都必须创建新版本」。

# 5. 配置内容规范化与 Hash（双 Hash 结构）

## 5.1 双层 Hash 职责（真源：`PRD-03` §10.3.1）

> ⚠️ **本节是 `DEP-PRD-012` 要求 `ADR-205` 覆盖的内容**。真源为 `PRD-03` §10.3.1，本文不重新定义。

| Hash | 负责什么 | 包含内容 | 不含 |
|---|---|---|---|
| **Prompt Config Hash**（及各类 `*_version.hash`） | 配置内容的完整性 | 消息结构、模板正文、变量 Schema、默认值、Template Engine Version | Model Version、参数配置、预算、秘密、运行时输入 |
| **Run Manifest Hash** | 本次运行配置快照的完整性 | **包含** Prompt Config Hash、Model Version ID、参数配置、预算策略版本、其他冻结配置 | 用户授权、运行时输入、RAG 检索结果、秘密 |

**关键关系**：`Run Manifest Hash` **包含** `Prompt Config Hash`，后者是前者的组成部分之一，**不是并列关系**（`PRD-03` §10.3.4 原文）。

## 5.2 六条关键规则（真源：`PRD-03` §10.3.2，原文引用）

1. **Prompt Config Hash 不包含 Provider Key 等秘密。**
2. **Model Version 自身的版本与配置 Hash 由 PRD-02 管理**，本架构不重复定义。
3. **Run Manifest 引用 Prompt Config Hash 和 Model Version，不重复定义模型版本。**
4. **运行时用户输入和 RAG 检索结果不属于 Prompt Config Hash。**
5. **Run Manifest 冻结配置，不冻结用户授权。**
6. **Python 收到配置快照后必须验证对应 Hash。**

## 5.3 规范化流程（本文补充，`PRD-03` §10.3.4 授权技术设计确定）

```
Configuration Input
        ↓
Schema Validation
        ↓
Default Value Resolution
        ↓
Canonical JSON
        ↓
SHA-256
        ↓
content_hash
```

> `PRD-03` §10.3.4 明示：「具体规范化算法和字段序列化规则由技术设计统一确定。**相同规范化配置应得到相同 Hash。**」本节即该技术设计的架构层约束。

规范化至少约束：

1. JSON 对象键排序。
2. 字符编码统一 UTF-8。
3. 数值格式规范化。
4. 不允许 `NaN`、`Infinity` 等非标准 JSON 数值。
5. 明确默认值是否参与 Hash。
6. 明确 `null` 与字段缺失的区别。
7. 数组顺序保留，除非 Schema 明确声明其无序语义。
8. 不允许因序列化器差异产生不同 Hash。
9. Schema Version 必须纳入版本内容或 Hash 计算上下文。

## 5.4 Hash 算法

首期建议 `SHA-256(canonical_config_bytes)`，格式统一为 64 位小写十六进制（**无** `sha256:` 前缀，`DEC-API-004`）。

禁止：

- 使用普通字符串拼接计算配置 Hash。
- 使用数据库自增 ID 代替内容 Hash。
- 仅使用配置更新时间判断内容一致。
- 将 Python Validate 成功视为所有后续配置都已校验。
- **复用旧 Hash 对应不同内容**。

## 5.5 依赖集合 Hash

配置本身的 Hash 与依赖集合的 Hash 必须区分：

```
{
  "config_version_id": "agent-version-001",
  "content_hash": "<64-hex>",
  "dependencies": [
    { "type": "PROMPT", "version_id": "prompt-version-003", "content_hash": "<64-hex>" },
    { "type": "MODEL",  "version_id": "model-version-002",  "content_hash": "<64-hex>" }
  ]
}
```

**依赖列表必须确定性排序后参与依赖集合 Hash 计算**（否则同一依赖集合会因顺序差异产生不同 Hash）。

# 6. 配置依赖关系与版本解析

## 6.1 依赖图

```
Agent Version (ai_agent_version)
  ├── prompt_version_id  ──> Prompt Version (ai_prompt_version)
  ├── model_version_id   ──> Model Version  (ai_model_version)
  ├── ai_agent_tool      ──> Tool Version   (ai_tool_version)
  └── ai_agent_knowledge ──> KB             (ai_knowledge_base)
```

> 依赖关系真源：`数据字典` 的 `ai_agent_version`（`model_version_id`/`prompt_version_id`）+ `ai_agent_tool` + `ai_agent_knowledge`。Workflow 依赖见 `ai_workflow_version.definition_json`。

## 6.2 禁止隐式引用 Latest

以下写法**不允许**进入正式运行 Manifest：

```
{ "prompt_version": "latest", "model_version": "latest", "tool_version": "latest" }
```

必须解析为明确版本：

```
{ "prompt_version_id": "prompt-version-003",
  "model_version_id": "model-version-002",
  "tool_version_id": "tool-version-007" }
```

原因：`latest` 会随时间变化、同一 Agent Version 可能产生不同执行结果、运行历史无法准确复原、发布校验结果无法绑定确定内容。

## 6.3 依赖解析规则

1. 所有配置引用必须指向明确版本。
2. 所有依赖必须属于正确租户或经明确批准的共享资源范围。
3. 依赖版本必须存在。
4. 依赖版本必须符合状态要求（`PUBLISHED`，或明确允许的 `DEPRECATED`）。
5. 依赖版本 Hash 必须与保存记录一致。
6. 不允许隐式跨租户依赖。
7. 不允许循环依赖，除非某类配置 Schema 明确支持且具有独立安全语义。
8. **不允许通过 Python 自动替换依赖版本**。

## 6.4 依赖冻结的两个层次

| 层次 | 时机 | 冻结范围 |
|---|---|---|
| 配置发布依赖冻结 | Agent/Workflow Version 发布时 | 保证该版本**自身**的直接依赖稳定 |
| Run 依赖快照冻结 | Run 创建时 | 保证**一次具体执行**使用的全部资源版本稳定 |

**不能只冻结 Agent Version ID，却在 Python 执行时重新读取最新 Prompt 或 Tool。**

# 7. Python 发布前 Validate 机制

## 7.1 校验目的

Java 管理配置，但 Python 才掌握实际执行能力。因此，Java 发布前必须调用 Python Validate API。

Python 校验内容包括：Agent / Workflow 执行图是否合法、节点类型是否支持、Prompt 变量类型是否兼容、模型能力是否满足执行要求、Tool 输入输出 Schema 是否可执行、Workflow 节点依赖是否完整、运行预算是否满足执行器约束、Checkpoint 能力是否支持所需恢复方式、Python Engine 是否支持对应 Schema 和 Runtime Capability Version。

Python Validate **不负责**：创建配置版本、修改配置内容、发布配置、授予用户权限、决定租户是否允许访问资源、签发高风险审批、生成新的业务配置版本。

> 真源：`API契约` §3 `POST /internal/v1/definitions/validate`（manifest/schemaVersion/hash，返回 valid/errors/engineProtocolVersion/receiptHash/expiry；**无模型/工具副作用**）；`PRD-03` §10.3.2 规则 6。

## 7.2 校验流程

```
React → Java: 请求发布配置版本
Java:  校验管理权限和配置版本
Java:  解析依赖版本与 Hash
Java → Python: Validate(version + dependencies + hash)
Python: 校验执行图、Schema 和能力
Python → Java: Validation Receipt
Java:  验证回执 Hash 和有效性
Java:  发布事务
Java → React: 发布结果
```

## 7.3 Validation Receipt

> ⚠️ **回执字段与 `数据字典` 的既有字段对齐**。`ai_workflow_version.validation_receipt` 已存在（`数据字典` §2：「Python 校验回执绑定 hash」），说明回执需持久化到版本行。

建议字段：

| 字段 | 含义 | 备注 |
|---|---|---|
| `receipt_id` | 回执唯一 ID | |
| `tenant_id` | 租户 ID | |
| `config_version_id` | 被校验版本 ID | |
| `content_hash` | 配置内容 Hash | 与版本表 `hash`/`definition_hash` 对应 |
| `dependency_hash` | 依赖集合 Hash | |
| `schema_version` | 配置 Schema Version | |
| `engine_version` | 执行引擎版本 | `API契约` 称 `engineProtocolVersion` |
| `capability_version` | 执行能力版本 | |
| `validation_status` | 校验状态 | `API契约` 用 `valid` 布尔 |
| `errors` | 错误列表 | |
| `warnings` | 警告列表 | |
| `validated_at` | 校验时间 | |
| `expires_at` | 回执有效期 | `API契约` 称 `expiry` |

> ⚠️ **命名映射（2026-12-15 冻结，`DEP-ARCH-050`）**：`API契约` §3 使用 **camelCase**（`engineProtocolVersion`/`receiptHash`/`expiry`/`valid`），本文 §7.3 使用 **snake_case**（`engine_version`/`content_hash`/`expires_at`/`validation_status`）。
>
> **裁定（与 `ADR-206` §8.1 同一风格规则）**：
>
> | 层 | 命名风格 | 依据 |
> |---|---|---|
> | **传输层（HTTP JSON 请求/响应体）** | **camelCase**（以 `API契约` §3 为准） | `API契约` §1 公网/内部统一用 camelCase |
> | **持久层（`platform_db` 表列）** | **snake_case**（以 `数据字典` 为准） | PostgreSQL 列名约定 |
> | **Delegation Token 内部 Claim** | **snake_case** | `ADR-206` §8.1 + `DEC-AUTH-001` |
>
> **显式映射表（实现时必须逐字段声明，禁止依赖自动转换）**：
>
> | 本文 §7.3（持久/逻辑） | `API契约` §3（传输） | 说明 |
> |---|---|---|
> | `engine_version` | `engineProtocolVersion` | **非直译**：语义是「引擎协议版本」，不是通用 engine 版本号 |
> | `content_hash` | `contentHash` | **被校验配置的 Hash**（`ADR-205` 决策 3 六条件之一） |
> | `receipt_hash` | `receiptHash` | **回执自身防篡改 Hash** |
> | `expires_at` | `expiry` | 直译 |
> | `validation_status`（枚举 `PASS`/`FAIL`/`INDETERMINATE`） | **`validationStatus`**（三态）+ `valid`（派生布尔） | **三态真源是 `validationStatus`**，`valid` 仅为向后兼容 |
>
> ⚠️ **三个 Hash 类字段不可混淆**：
> - `content_hash` / `contentHash` = 「校验的是哪份配置」
> - `receipt_hash` / `receiptHash` = 「回执本身未被篡改」
> - `manifest_hash` = 「整个运行快照的摘要」
>
> ✅ **已冻结（`DEC-DB-001` 裁定三）**：`API契约` §3 已新增 `validationStatus` 与 `contentHash`；`valid` 保留为 `(validationStatus == 'PASS')` 的派生字段，服务端必须保证一致性。`INDETERMINATE` 不得折叠为 `false`——发布门禁会返回独立错误码 `CONFIG_VALIDATION_INDETERMINATE`（**HTTP 503**，非 422）。

回执必须通过受认证的内部服务通信返回（`ADR-206` mTLS + `ARCH-011` §8.2）。

## 7.4 回执绑定要求

Java 只有在以下条件**全部满足**时才能发布：

```
receipt.config_version_id == target.version_id
receipt.content_hash      == target.content_hash
receipt.dependency_hash   == target.dependency_hash
receipt.validation_status == PASS
receipt.schema_version    == target.schema_version
receipt.expires_at        >  now
```

还必须确认回执签发主体可信，且回执没有被撤销或失效。

**如果配置内容发生变化：旧回执失效 → 必须重新 Validate → 不能使用旧回执发布新配置。**

## 7.5 校验与发布之间的竞态

必须避免：

```
T1：Python 校验配置 Hash A
T2：配置被修改为 Hash B
T3：Java 使用旧回执发布
```

处理方式：

1. 发布请求绑定明确 `version_id` 和 `content_hash`。
2. 已创建版本内容不可变（§4.3 已保证）。
3. 发布时再次读取并核对版本 Hash。
4. 发布事务校验回执与目标版本完全一致。
5. 发布状态变更使用乐观锁或等价并发控制。
6. **任何不一致均拒绝发布**。

> 注：§4.3 的不可变约束已使 T2「修改配置」在版本层不可能发生——**残余竞态只存在于「回执过期」和「版本指针并发」**，由第 3-5 条覆盖。

# 8. 配置发布、撤回与回滚

## 8.1 发布流程

```
DRAFT → Create Immutable Version → Resolve Dependencies → Calculate Hash
  → Python Validate → Verify Receipt → Java Permission/Approval Check
  → Publish Transaction → PUBLISHED
```

## 8.2 发布事务

Java 在**一个本地数据库事务**中完成：版本发布状态更新、当前发布版本指针更新（`*.published_version_id`）、发布人和发布时间记录、发布审计记录、必要的发布事件 Outbox 写入。

**不得依赖跨 Java/Python 数据库事务**（`ADR-203`）。Python Validate 是发布前的远程能力检查，不参与 Java 数据库事务。

> 各配置表的发布指针字段真源：`数据字典` `ai_model_config.published_version_id`、`ai_prompt.published_version_id`、`ai_agent_config.published_version_id`。

## 8.3 回滚机制

回滚**不允许修改历史版本内容**。

```
Agent Version 1：已发布
Agent Version 2：已发布
Agent Version 3：当前版本（有问题）
→ 将 published_version_id 重新指向 Version 2，或基于 Version 2 创建 Version 4
```

必须记录：回滚发起人、回滚原因、原发布版本、目标版本、回滚时间、是否需要重新 Validate、关联审计记录。

## 8.4 撤回与紧急禁用

`REVOKED` 用于安全、合规或重大故障场景。撤回应立即影响**新 Run 创建**。

对于**已创建但尚未执行**的 Run：根据安全策略检查 Manifest 是否仍允许执行；必要时阻止执行；**不允许只因历史 Manifest 存在就自动放行**。

对于**已经运行**的 Run：根据风险等级触发取消或暂停；Python 在下一受保护动作前检查相关配置是否仍允许使用；已产生的外部副作用不能被撤销状态掩盖；不确定的外部副作用仍然记录为 `UNKNOWN`。

**配置撤回不能代替用户、租户、ACL 和 Tool 授权撤销**（`ARCH-007` §7 双 Epoch 独立生效）。

# 9. Execution Manifest 设计

## 9.1 生成时机

Manifest 在 **Run 创建时**生成，**不建议**在 Agent 或 Workflow 每次执行节点时重新拼接配置。

运行创建过程：

1. Java 验证调用者身份。
2. Java 检查 Run 创建权限。
3. Java 解析目标配置版本。
4. Java 解析全部依赖版本。
5. Java 校验资源归属和绑定。
6. Java 计算配置和依赖 Hash。
7. Java 生成 Manifest。
8. Java 保存 Manifest 与 Run 的绑定关系。
9. Java 创建 Task 和 Outbox。
10. Python 接收运行命令并验证 Manifest。

## 9.2 Manifest 核心结构

以下是**逻辑示例**，不代表已经冻结的正式 API DTO（正式 DTO 由 `ARCH-011` 契约与 `API契约` 决定）：

```
{
  "manifest_schema_version": "1.0",
  "manifest_id": "manifest-uuid",
  "manifest_hash": "<64-hex>",
  "run_id": "run-uuid",
  "tenant_id": "tenant-uuid",
  "subject": { "subject_type": "USER", "subject_id": "user-uuid" },
  "entry": {
    "type": "AGENT",
    "version_id": "agent-version-001",
    "content_hash": "<64-hex>"
  },
  "dependencies": [
    { "type": "PROMPT", "version_id": "prompt-version-003", "content_hash": "<64-hex>" },
    { "type": "MODEL",  "version_id": "model-version-002",  "content_hash": "<64-hex>" },
    { "type": "TOOL",   "version_id": "tool-version-007",   "content_hash": "<64-hex>" }
  ],
  "resources": [
    { "resource_type": "KNOWLEDGE_BASE", "resource_id": "kb-001", "generation": "generation-012" }
  ],
  "execution": { "deadline_at": "2026-12-15T10:30:00Z", "max_iterations": 8, "max_tool_calls": 10, "max_tokens": 20000 },
  "runtime_requirements": { "engine_schema_version": "1.0", "required_capabilities": ["AGENT_TOOL_CALL", "PERSISTENT_CHECKPOINT"] },
  "created_at": "2026-12-15T10:28:00Z"
}
```

## 9.3 Manifest 字段约束

| 字段 | 约束 |
|---|---|
| `manifest_id` | 唯一且不可复用 |
| `manifest_hash` | 对规范化 Manifest 内容计算 |
| `run_id` | 与 Java 创建的 Run 绑定 |
| `tenant_id` | 必须与 Run 租户一致 |
| `subject` | 记录执行主体，**不构成授权证明** |
| `entry` | 明确入口配置类型、版本和 Hash |
| `dependencies` | 全部明确版本化 |
| `resources` | 明确资源版本或 Generation |
| `execution` | 冻结执行预算和绝对 Deadline |
| `runtime_requirements` | 明确执行能力要求 |
| `created_at` | 服务端生成 |

**Manifest 的 `subject` 只是运行来源和审计信息，不代表该主体在整个运行期间始终拥有相同权限**（`PRD-03` §12.4）。

## 9.4 Manifest Hash 计算边界

推荐：

```
manifest_hash = SHA-256(canonical_manifest_without_manifest_hash)
```

计算时必须明确：是否排除 `manifest_hash` 字段本身、字段排序规则、时间字段格式、数值格式、数组排序规则、Schema Version、依赖 Hash 的纳入方式。

**任何会影响执行语义的字段发生变化，都必须生成新的 Manifest。**

## 9.5 Manifest 存储

**Manifest 的管理权威属于 Java。**

Java 至少保存：Manifest ID、Run ID、Tenant ID、Manifest Schema Version、Manifest Hash、Manifest 内容或可验证的不可变内容引用、创建时间、关联配置版本、关联资源版本。

Python 保存执行所需的 Manifest 副本或不可变引用，并验证 Hash。**Python 不得修改原 Manifest 内容。**

> 既有落点：`数据字典` `platform_task.manifest_hash`（Java 侧）、`engine_execution.manifest_json`/`hash`（Python 侧）、`engine_inbox.manifest_hash`（同 command 不同 hash 拒绝）。**具体 Manifest 表结构由 DB 详细设计确定，本文不虚构已存在的表。**

# 10. 配置冻结与动态授权（架构最重要边界之一）

## 10.1 配置冻结不等于权限冻结

> 真源：`PRD-03` §12.4 原文「**配置冻结不等于授权永久有效**。冻结的是执行配置，不是永久授权。」

**Manifest 冻结**：Agent Version、Prompt Version、Tool Version、Model Version、Workflow Version、Routing Policy Version、执行预算、资源绑定版本、索引 Generation、执行参数和约束。

**Manifest 不冻结**（`PRD-03` §12.4 列出项 + `ARCH-007` §7 双 Epoch）：用户当前是否有效、租户是否被禁用、当前 ACL、当前文档访问权限、当前 Tool 是否被紧急禁用、当前审批是否有效、当前 Provider Key 是否已禁用、当前资源是否被撤销、当前网络出口策略是否仍允许访问。

## 10.2 动态授权流程

```
Python → Java: 检查主体、Run、Tool、资源和操作
Java:  查询当前授权状态 → 校验租户、ACL、Tool Policy
Java → Python: Allow / Deny + 有效范围
Python: 本地执行前安全检查
Python → Tool Adapter: 执行受约束操作
Python → Java: 输出前再次检查必要授权
```

> 真源：`API契约` §4 `POST /internal/v1/authorizations/check`（run/tenant/user/action/resource/version/argsHash，返回 allow/epoch/短期 capability；**不接受裸 role**）。

## 10.3 授权检查时机（10 节点，真源：`ARCH-007` §6.2）

1. Run 开始执行前。
2. 每次调用受保护 Tool 前。
3. 每次访问知识库或私有资源前。
4. 高风险操作审批消费前。
5. Checkpoint 恢复前。
6. 运行结果输出前。
7. 受保护资源访问范围发生变化时。

具体检查粒度以 `ARCH-007` §6.2 与 `ARCH-008` 为准。

## 10.4 授权服务不可用

如果 Java 授权服务不可用：不得使用永久缓存的角色结果放行高风险操作、不得由 Python 自行推断用户拥有权限、不得仅凭 Manifest 中存在 Tool 绑定就执行 Tool、不得放宽 RAG ACL 过滤、受保护动作应**失败关闭**或进入受控等待状态。

> ⚠️ 真源 `ARCH-007` §15.1 已对「Java 授权服务不可用」区分**两种情况**（既有在途执行 vs 需新授权的操作），本文不简化重述。

# 11. Provider Key 与秘密租约

## 11.1 秘密不进入 Manifest

Manifest 只保存必要的**非秘密配置引用**：

```
{
  "provider_version_id": "provider-version-001",
  "model_version_id": "model-version-002",
  "secret_ref": "provider-secret-ref-001"
}
```

`secret_ref` 只能是**受控引用标识**，不是 Key 本身，也不是可直接兑换永久凭据的公开令牌。

> 真源：`数据字典` `ai_tool_version`「秘密仅 ref，非 Key 本体」；`PRD-03` §「禁止保存秘密位置：Prompt 模板、Prompt 默认变量、Prompt 测试记录、Prompt Version Hash、Run Manifest、普通日志」。

## 11.2 秘密管理边界

| 能力 | Java Platform | Python AI Engine |
|---|---|---|
| Key 创建 / 加密 / 轮换 / 禁用 | 负责 | 不负责 |
| 秘密用途授权 | 负责 | 请求并验证 |
| 短期租约 | 签发或授权 | 按 Run 使用 |
| 实际 Provider 调用 | 不执行 | 负责 |
| 秘密安全清理 | 管理生命周期 | 清理运行时临时材料 |

## 11.3 秘密租约约束

租约必须绑定：Tenant、Run、Provider、Model Version、允许用途、调用范围、过期时间、唯一租约标识。

租约必须满足**最小权限和最短有效期**。

Python **不得**：将 Key 写入日志、写入 Checkpoint、写入事件消息、放入 SSE、放入 Prompt、放入模型上下文、缓存在无期限的全局对象中。

**Provider Key 被禁用后，后续请求不得继续获取有效租约。**

> 真源：`API契约` §4 `POST /internal/v1/secret-leases`（provider/modelVersion/run/purpose；返回最小范围短期秘密或安全引用，**响应 `no-store`**）。

# 12. 知识库资源与 Index Generation 绑定

## 12.1 四个概念的区别

| 概念 | 归属 | 含义 | 真源 |
|---|---|---|---|
| KB Configuration | Java | 知识库管理配置（`profile_version`） | `数据字典` `ai_knowledge_base` |
| Document Version | Java | 文档业务版本 | `数据字典` `ai_document_version` |
| Index Generation | Python | 一次具体索引构建结果 | `PRD-04` §9.4 九态 |
| Manifest Resource Binding | Java 创建，Python 验证 | Run 使用的资源和 Generation 绑定 | 本文 §9 |

## 12.2 Generation 绑定

Manifest 中应明确记录运行使用的 Generation：

```
{ "resource_type": "KNOWLEDGE_BASE", "resource_id": "kb-001", "generation": "generation-012" }
```

**不得在运行中自动替换为最新 Generation。**

## 12.3 Generation 激活（7 步，真源：`PRD-04` §9.5）

1. Python 构建新 Generation。
2. Python 完成构建校验。
3. Python 报告 READY。
4. Java 根据业务和授权规则决定是否激活。
5. Java 发出激活命令。
6. Python 更新执行侧检索指针。
7. 运行创建时绑定明确 Generation。

> `PRD-04` §9.5 的 7 项前置条件：新 Generation 构建成功、向量维度符合要求、文档覆盖范围符合预期、数据完整性检查通过、**权限过滤能力可用**、检索冒烟测试通过、用户具备 `generation:publish` 权限。

## 12.4 失效处理

如果某个 Generation 被撤销、删除或不可用：新 Run 不得绑定该 Generation；已有 Run 根据资源安全策略决定暂停、失败或重新授权；**不得静默替换为其他 Generation**；**不得因旧 Generation 不可用而放宽 ACL**；删除必须遵循 `ARCH-012` §14 的撤权、清理、ACK 和最终状态流程。

# 13. Manifest 与任务创建的一致性

## 13.1 Java 本地事务

```
BEGIN
  1. Validate caller
  2. Validate tenant and resource authorization
  3. Resolve published configuration versions
  4. Resolve dependency versions
  5. Build immutable manifest
  6. Persist manifest
  7. Create platform task / run control record
  8. Write command Outbox
COMMIT
```

> 实际数据库实体和事务拆分以 DB 设计为准。既有落点：`platform_task`（`run_id`/`manifest_hash`/`idempotency_key`/`deadline`）。

## 13.2 Python 接收命令（10 步验证）

1. 验证服务身份（mTLS，`ADR-206`）。
2. 验证 Delegation。
3. 验证 Tenant 和 Run 绑定。
4. 验证 Manifest Hash。
5. 验证 Manifest Schema。
6. 验证执行引擎能力。
7. 验证 Deadline。
8. 验证当前授权。
9. 建立本地执行记录（`engine_execution`）。
10. 进入执行状态机。

**任何关键验证失败，不得开始执行。**

## 13.3 重复投递

依据 `ARCH-005` 与 `ADR-208`：Java 是 Java 业务事实的 Outbox 所有者、Python 是 Python 执行事实的 Outbox 所有者、消费者拥有自己的 Inbox、MQ 采用至少一次投递、消费者必须幂等。

**相同 `command_id` 或同一受约束的执行幂等键重复到达时，不得创建第二个独立 Run。**

> 既有约束：`数据字典` `engine_inbox`「UK tenant,command,producer；**同 command 不同 hash 拒绝**」——这正好覆盖「Manifest 被篡改后重放」的检测。

## 13.4 运行失败

如果 Python 无法验证 Manifest：不执行 Agent / Workflow、记录明确失败原因、产生可追踪的执行拒绝事实、按 `ARCH-005` 事件机制通知 Java、Java 更新查询投影、**不允许通过读取最新配置自动修复旧 Manifest**。

# 14. Checkpoint、恢复与配置兼容

## 14.1 恢复原则

**禁止**：

```
旧 Run + 旧 Checkpoint → 读取最新 Agent / Prompt / Tool → 继续执行
```

**正确方式**：

```
旧 Run → 原 Manifest → Checkpoint → 重新验证当前授权
      → 检查原版本和运行时兼容性 → 继续执行
```

> 真源：`PRD-03` §12.3 规则 6「断点恢复不能自动读取最新 Prompt」+ 规则 7「Workflow 节点恢复必须沿用原 Run Manifest」。

## 14.2 恢复前检查（统一清单，与 `ARCH-008` §14.4 合并）

> ⚠️ **真源关系（2026-12-15 裁定，`DEP-ARCH-051` CLOSED）**：
>
> - **流程顺序真源 = `ARCH-008` §14.4 恢复 9 步**（Worker 重启视角）
> - **配置兼容性增补 = 本文本节**（配置版本冻结视角）
>
> 两处**不是竞争关系而是互补**：`ARCH-008` 回答「按什么顺序恢复」，本文回答「配置相关还要多查什么」。下表合并二者，**M4 实施时以此单一 checklist 为准**。

| # | 检查项 | 来源 | 失败处置 |
|---|---|---|---|
| 1 | Load Checkpoint | `ARCH-008` §14.4 步 1 | 无 Checkpoint → 从头执行或拒绝 |
| 2 | Manifest Hash 是否一致 | 本文 + `ARCH-008` 步 2 | 拒绝恢复 |
| 3 | Checkpoint 是否属于同一 Run / Tenant | 本文 | 拒绝恢复并告警（疑似越权） |
| 4 | Checkpoint 的 `manifest_id` 是否一致 | 本文 | 拒绝恢复 |
| 5 | **Validate Delegation**（独立校验，含 `auth_epoch`/`permission_epoch`） | **`ARCH-008` §14.4 步 3-4** | 拒绝，要求重新授权 |
| 6 | **Recheck User Authorization** | **`ARCH-008` §14.4 步 5（关键）** | 拒绝后续受保护动作 |
| 7 | **Recheck Resource ACL** | **`ARCH-008` §14.4 步 6（关键）** | 拒绝，缩小资源范围 |
| 8 | **运行时 Schema 是否兼容** | 本文 | 拒绝恢复或进入人工迁移 |
| 9 | Worker Lease 是否有效 / Fencing Token 是否有效 | 本文（`ADR-208`） | 拒绝提交，由新 Worker 接管 |
| 10 | Deadline 是否已过期 | 本文 | **不自动重置**，按超时处理 |
| 11 | Inspect Pending Tool Calls | `ARCH-008` §14.4 步 7 | 逐个核验副作用状态 |
| 12 | **Tool 外部副作用是否 `UNKNOWN`** → Resolve UNKNOWN | **`ARCH-008` §14.4 步 8（关键）** | 先核验，**不得盲目重放** |
| 13 | 相关秘密租约是否需要重新获取 | 本文 | 过期则重新申请，失败则停止 |

> 🚫 **不得仅因为 Checkpoint 存在，就认为之前的权限仍然有效**（`ARCH-008` §14.4 原文）。
>
> 合并后共 **13 项**（`ARCH-008` 9 步 + 本文增补 4 项：Schema 兼容、Lease/Fencing（`ARCH-008` §14.5 有述但未进 9 步）、Deadline 过期、秘密租约）。

## 14.3 Runtime 升级兼容

配置版本不可变，**并不意味着 Python Runtime 永远不升级**。必须维护 Runtime Capability 和 Schema Compatibility 规则。

| 情况 | 处理 |
|---|---|
| 新 Runtime 完全兼容旧 Manifest | 可以按兼容策略恢复 |
| 新 Runtime 不支持旧 Schema | 拒绝恢复或进入人工迁移流程 |
| Checkpoint 格式不兼容 | 不允许直接反序列化 |
| Tool Adapter 协议变化 | 依据版本兼容策略决定 |
| 模型能力发生变化 | **不得静默改变已冻结的模型约束** |

**运行时升级不得直接改写历史 Manifest。**

# 15. 并发编辑与发布控制

## 15.1 草稿并发

多个管理员可能同时编辑同一个配置草稿。Java 必须支持乐观锁或等价并发控制。

建议使用：`revision`、`updated_at`、ETag / If-Match。

> 真源：`API契约` §1「管理 PUT/PATCH/发布用 `If-Match` 父对象 `rowVersion`；详情 ETag 同值；**缺 If-Match 428**」；`ai_approval.row_version`。

冲突时返回明确并发错误，**不允许后提交者静默覆盖先提交者**。

## 15.2 版本号分配

版本号必须在 **Java 数据库事务**中分配。不能依赖前端生成版本号。不能通过 Python Validate 接口分配版本号。

并发发布同一配置时，必须保证版本序号唯一且递增（`UK (tenant, <config>, version)` 已保证）。

## 15.3 发布指针

每个配置对象维护当前发布版本指针（`published_version_id`）。发布指针属于**可变管理元数据**，历史版本内容**不可变**。

```
Agent Config: published_version_id → agent-v3
Immutable Versions: agent-v1 / agent-v2 / agent-v3
```

**回滚只是修改发布指针或创建新的版本，不是修改历史版本正文。**

# 16. 配置删除、数据保留与审计

## 16.1 删除原则

已经被 Run 引用的配置版本**不能因为配置对象被删除而立即失去审计能力**。

应区分：配置对象删除、配置版本停止使用、配置版本撤销、运行历史保留、法律或合规要求的数据清理。

> 真源：`ARCH-009` §16（数据保留与删除）；`PRD-17`。

## 16.2 运行引用

Java 必须能够判断配置版本是否仍被以下对象引用：Agent Version、Workflow Version、历史 Run、未完成 Run、评估任务、审计记录。

> 既有约束：`数据字典`「本库内 ref 关系均 `(tenant_id,父ID)→(tenant_id,id)`，**RESTRICT 无级联**」——被引用版本不会被级联删除。

## 16.3 审计内容

至少记录：配置创建、配置修改、版本创建、Validate 请求及结果、发布、撤回、回滚、紧急禁用、Manifest 创建、Manifest 验证失败、运行使用版本、运行恢复、配置删除申请。

审计记录必须关联操作者、租户、目标对象、版本 ID、Hash、时间和结果。

**不得把完整秘密或不必要的 Prompt 敏感正文写入普通审计日志**（`ARCH-009` §6.4）。

# 17. API 与事件交互边界

具体 API Path、DTO 和 Event Schema 由 `ARCH-011` 及 `API契约` 统一管理。本节只定义交互责任。

## 17.1 Java 内部配置操作

Create Configuration Draft / Update Configuration Draft / Create Immutable Version / Resolve Configuration Dependencies / Validate Configuration Version / Publish Configuration Version / Revoke Configuration Version / Rollback Published Pointer / Create Execution Manifest / Get Execution Manifest。

> 既有路径参考：`API契约` §2 `POST /api/v1/{resource}/{id}/versions`（不可变草稿 `versionId`/`definitionHash`，带 `If-Match` 父对象）、`POST /api/v1/{resource}/{id}/publish`（`versionId`；**Agent/Workflow 先 Python validate 同 hash 回执，再 CAS 发布**）。

## 17.2 Java → Python

`Validate Configuration` / `Execute Run` / `Resume Run` / `Cancel Run`。

Validate 请求必须包含：目标版本 ID、配置内容或受控内容引用、配置 Hash、依赖版本集合、依赖 Hash、Schema Version、所需 Runtime Capability。

执行请求必须绑定：Run ID、Manifest ID、Manifest Hash、Tenant、Delegation、Deadline、Command ID。

## 17.3 Python → Java

`Request Authorization` / `Request Secret Lease` / `Consume Approval` / `Report Run Event` / `Report Usage` / `Report Validation Result`。

**Python 不得调用 Java 的管理接口修改配置版本。**

## 17.4 事件约束

配置发布事件和运行事件必须区分：配置发布事件属于 **Java 管理事实**；运行结果、Step、Attempt 和执行 Usage 属于 **Python 执行事实**。

按照 `ARCH-005`：事实所有者写 Outbox、消费者写 Inbox、事件至少一次投递、事件消费必须幂等、事件 Schema 必须版本化。

**不得让 Python 的 `engine_outbox` 代替 Java 配置发布事实。**

# 18. 失败场景与处理策略

| 场景 | 处理方式 |
|---|---|
| 配置 Schema 错误 | 拒绝创建可发布版本 |
| 依赖版本不存在 | Validate 前拒绝 |
| 依赖 Hash 不一致 | 拒绝发布 |
| Python Validate 超时 | 不发布，允许重新校验 |
| Receipt 已过期 | 重新 Validate |
| Receipt 对应旧 Hash | 拒绝发布 |
| Manifest Hash 不一致 | 拒绝执行 |
| Manifest Tenant 不匹配 | 拒绝执行并记录安全事件 |
| Manifest Schema 不兼容 | 拒绝执行或恢复 |
| 配置版本已撤销 | 根据撤销策略阻止新执行或受保护动作 |
| Provider Key 已禁用 | 拒绝获取新租约 |
| 用户权限被撤销 | 后续受保护动作拒绝 |
| Generation 不可用 | 不允许自动切换 |
| Checkpoint 不兼容 | 拒绝恢复 |
| 重复执行命令 | Inbox / 幂等键去重 |
| 外部 Tool 结果未知 | 标记 `UNKNOWN`，先核验 |
| Java 授权服务不可用 | 受保护动作失败关闭 |
| Java 发布事务失败 | 不得对外宣称发布成功 |

# 19. 安全要求

## 19.1 租户隔离

所有配置版本、Manifest 和依赖解析必须绑定 Tenant。不得通过猜测 ID 或替换请求参数访问其他租户配置。

跨租户共享资源必须经过**显式授权和可审计绑定**。

> 真源：`ARCH-007`；`ADR-203`。

## 19.2 服务认证

Java 与 Python 内部通信必须遵循 `ADR-206`：mTLS、短期 Delegation、明确 audience、明确 Run、明确 Tenant、明确有效期、明确资源和操作范围、防重放标识。

**不能用普通 Header 中的 `tenant_id` 或 `user_id` 代替可信身份**（`ARCH-011` §9.2）。

## 19.3 Manifest 防篡改

Python 必须验证 Manifest Hash，并验证其来源与 Run 绑定。

**不能只相信请求正文中自带的 `manifest_hash`。** 应使用可信服务通信和服务端持久化的绑定关系确认 Manifest 真实性。

> 既有防线：`engine_inbox`「同 command 不同 hash 拒绝」。

## 19.4 敏感信息保护

Manifest、Checkpoint、MQ 和 SSE 均**不得**保存永久密钥。日志不得输出完整敏感 Prompt、凭据或用户私有数据。

> 真源：`ARCH-009` §6.4；`PRD-03` §「禁止保存秘密位置」。

# 20. 可观测性与运行追踪

每个运行必须可以从 Run 追溯到 Manifest 和配置版本：

```
tenant_id
  └── run_id
       ├── manifest_id / manifest_hash
       ├── agent_version_id / workflow_version_id
       ├── prompt_version_id / model_version_id / tool_version_id
       ├── generation
       ├── trace_id
       └── checkpoint_id
```

关键指标：

| 指标 | 说明 |
|---|---|
| `config_validate_total` | 配置校验次数 |
| `config_validate_failure_total` | 配置校验失败次数 |
| `config_publish_total` | 配置发布次数 |
| `manifest_create_total` | Manifest 创建次数 |
| `manifest_validation_failure_total` | Manifest 验证失败次数 |
| `manifest_hash_mismatch_total` | Hash 不一致次数 |
| `run_restore_incompatible_total` | 恢复兼容失败次数 |
| `secret_lease_denied_total` | 秘密租约拒绝次数 |
| `config_revocation_block_total` | 配置撤销阻止执行次数 |

**高基数 ID 不得直接作为 Prometheus 指标标签**（`ARCH-009` §7.5）。

# 21. 测试与验收要求

## 21.1 配置版本

- CONFIG-001：同一配置可以创建多个不可变版本。
- CONFIG-002：已发布版本正文不能被原地修改。
- CONFIG-003：同一配置的版本号并发分配不重复。
- CONFIG-004：草稿并发编辑能够检测冲突。
- CONFIG-005：配置 Hash 规范化结果稳定。
- CONFIG-006：不同配置内容不能错误复用同一版本标识。

## 21.2 依赖解析

- CONFIG-007：Agent 依赖版本全部显式绑定。
- CONFIG-008：Workflow 依赖版本全部显式绑定。
- CONFIG-009：`latest` 不能进入正式 Manifest。
- CONFIG-010：跨租户依赖默认拒绝。
- CONFIG-011：依赖 Hash 不匹配时拒绝发布。
- CONFIG-012：依赖撤销后能够阻止新 Run。

## 21.3 Validate 与发布

- CONFIG-013：Java 发布前调用 Python Validate。
- CONFIG-014：Validate Receipt 绑定版本 ID。
- CONFIG-015：Validate Receipt 绑定配置 Hash。
- CONFIG-016：Validate Receipt 绑定依赖 Hash。
- CONFIG-017：旧 Hash Receipt 不能发布新内容。
- CONFIG-018：过期 Receipt 不能发布。
- CONFIG-019：Validate 失败不得发布。
- CONFIG-020：Python 不得自行发布 Java 配置。

## 21.4 Manifest

- CONFIG-021：每个 Run 绑定唯一 Manifest。
- CONFIG-022：Manifest 内容不可变。
- CONFIG-023：Manifest Hash 可以独立复算。
- CONFIG-024：Manifest 必须包含明确配置版本。
- CONFIG-025：Manifest 必须包含必要资源 Generation。
- CONFIG-026：Manifest 不包含 Provider Key。
- CONFIG-027：Python 能够验证 Manifest Hash。
- CONFIG-028：Manifest 与 Tenant / Run 不匹配时拒绝执行。

## 21.5 动态授权与秘密

- CONFIG-029：Manifest 中的 Tool 绑定不能直接授予 Tool 权限。
- CONFIG-030：用户撤权后后续受保护动作被拒绝。
- CONFIG-031：租户禁用后禁止新受保护执行。
- CONFIG-032：Key 禁用后禁止获取新租约。
- CONFIG-033：秘密不进入 Checkpoint、MQ 和 SSE。
- CONFIG-034：Java 授权服务不可用时高风险操作失败关闭。

## 21.6 恢复和兼容

- CONFIG-035：恢复继续使用原 Manifest。
- CONFIG-036：恢复前重新检查当前授权。
- CONFIG-037：不兼容 Checkpoint 被拒绝。
- CONFIG-038：旧 Runtime 不支持的 Manifest 不得强行执行。
- CONFIG-039：`UNKNOWN` Tool 结果不得因恢复而盲目重放。
- CONFIG-040：Deadline 不因恢复而自动重置。

## 21.7 回滚与审计

- CONFIG-041：回滚不修改历史版本正文。
- CONFIG-042：撤回版本阻止新运行引用。
- CONFIG-043：紧急禁用有审计记录。
- CONFIG-044：Run 可追溯到 Manifest 和全部配置版本。
- CONFIG-045：配置发布与运行事实分别由正确服务记录。

## 21.8 双 Hash 双层结构（`DEP-PRD-012` 验收项）

- CONFIG-046：Prompt Config Hash 不含 Model Version、预算、秘密、运行时输入。
- CONFIG-047：Run Manifest Hash **包含** Prompt Config Hash，非并列。
- CONFIG-048：运行时用户输入与 RAG 检索结果不进入 Prompt Config Hash。
- CONFIG-049：多 Prompt 的 Run 记录每个 Prompt 独立版本引用。

# 22. 待确认架构决策

> 用户稿用 `ARCH-013-DEC-*` 编号。为与既有 `OBS-DEC-*`/`DEP-DEC-*`/`STORAGE-DEC-*` 命名风格一致，并避免与 `ARCH-013` 文档编号混淆，本文改用 **`CONFIG-DEC-*`**。已登记映射。

| 编号 | 决策主题 | 建议方向 | 状态 |
|---|---|---|---|
| CONFIG-DEC-001 | 配置 Hash 算法 | SHA-256 | 待确认 |
| CONFIG-DEC-002 | JSON 规范化标准 | 采用明确、可测试的 Canonical JSON 规则 | 待确认 |
| CONFIG-DEC-003 | Manifest Schema 版本策略 | 独立版本化，兼容性显式管理 | 待确认 |
| CONFIG-DEC-004 | Validate Receipt 有效期 | 短期有效，发布时再次校验 | 待确认 |
| CONFIG-DEC-005 | Manifest 存储方式 | Java 保存权威内容，Python 保存执行副本或引用 | 待确认 |
| CONFIG-DEC-006 | 依赖集合 Hash | 对确定性排序后的依赖集合计算 | 待确认 |
| CONFIG-DEC-007 | 配置撤销策略 | 区分新 Run、排队 Run 和运行中 Run | 待确认 |
| CONFIG-DEC-008 | Runtime 兼容策略 | 显式 Capability / Schema Compatibility | 待确认 |
| CONFIG-DEC-009 | Manifest 保留周期 | 与运行记录、审计和数据生命周期统一 | 待确认 |
| CONFIG-DEC-010 | 发布并发控制 | 乐观锁与数据库事务 | 待确认 |
| CONFIG-DEC-011 | 共享配置依赖 | 必须显式声明共享范围和授权 | 待确认 |
| CONFIG-DEC-012 | 历史版本回滚 | 回切发布指针或生成新版本 | 待确认 |
| CONFIG-DEC-013 | **Hash 字段命名统一** | **`definition_hash` vs `hash` 是否统一（需 DB 迁移）** | 待确认 |

# 23. 与其他架构文档的依赖关系

| 文档 | 依赖关系 |
|---|---|
| ARCH-001 系统总体架构 | 继承 Java 管理、Python 执行的总体边界 |
| ARCH-002 Java Platform 架构 | Java 配置对象、版本、发布、Manifest 管理 |
| ARCH-003 Python AI Engine 架构 | Python Validate、Manifest 验证和执行 |
| ARCH-005 双后端通信与事件架构 | Validate 通信、Outbox / Inbox、运行命令和事件 |
| ARCH-007 数据安全与多租户隔离架构 | Tenant、ACL、动态授权、双 Epoch |
| ARCH-008 Agent、Tool 与 Workflow 安全执行架构 | Tool 版本绑定、审批、Checkpoint、恢复 |
| ARCH-009 可观测性、执行追踪与审计架构 | Manifest Trace、配置审计、运行追踪 |
| ARCH-010 部署架构、环境隔离、容灾与运维设计 | Runtime 版本、服务部署、密钥和备份 |
| ARCH-011 API 契约、内部服务通信与接口治理架构 | Validate、Run、Manifest、Delegation 契约 |
| ARCH-012 文件与对象存储架构 | 文档版本、对象引用、Index Generation |

## 23.1 必须保持一致的既有决策（含建档状态）

> ⚠️ **用户稿把以下全部描述为「既有决策」，但其中 5 份 ADR 在仓库中未建档**（`DOC-001` §3.3 标记 ❌）。保留引用但标注状态，**不得当作已冻结约束使用**。

| 决策 | 内容 | 建档状态 |
|---|---|---|
| ADR-201 | Java 管理与治理，Python 执行 | ✅ `CONFIRMED` |
| ADR-202 | 双后端模块化单体与三进程部署 | ✅ `CONFIRMED` |
| ADR-203 | 两个 PostgreSQL 数据库及独立账号 | ✅ `CONFIRMED` |
| ADR-204 | 浏览器只访问 Java | ❌ **未建档**（内容见于 `总体架构`/`ARCH-012` §3.3） |
| **ADR-205** | **Java 冻结配置 Manifest，Python Validate 回执绑定 Hash 后发布** | ❌ **未建档——本文 §5/§7 为其架构层落点** |
| ADR-206 | mTLS 与短期 Delegation | ✅ `CONFIRMED` |
| ADR-207 | 审批由 Java 负责一次性 CAS 消费 | ✅ `CONFIRMED` |
| ADR-208 | Java 创建 Task，Python 管理执行终态 | ✅ `CONFIRMED` |
| ADR-209 | Java 管理 Key，Python 获取最小秘密租约 | ❌ **未建档**（内容见于本文 §11/`API契约` §4） |
| ADR-210 | ACL 在 ANN 前过滤并在输出前复查 | ❌ **未建档**（内容见于 `ARCH-007` §9.2） |
| ADR-212 | Run 创建和事件观察分离 | ❌ **未建档**（内容见于 `API契约` §2/§6） |

**本文细化 `ADR-205` 的架构内容，不替代或推翻既有 `CONFIRMED` 决策。`ADR-205` 单点决策记录仍需独立建档。**

# 24. 实施阶段建议

## M0：基础契约
明确配置 Schema、配置版本标识、实现 Canonical JSON 与 Hash 测试、明确 Manifest Schema、明确 Runtime Capability Version。

## M1：Java 配置版本中心
配置草稿和并发编辑、不可变版本创建、依赖解析、发布指针、配置审计、配置撤回和回滚。

## M2：Python Validate 能力
Validate API、Agent / Workflow 执行图校验、Prompt / Model / Tool 兼容校验、Validation Receipt、Receipt Hash 校验、发布竞态测试。

## M3：Manifest 运行闭环
Run 创建时生成 Manifest、Manifest 持久化、Python Manifest 验证、运行配置冻结、运行追溯、重复命令幂等。

## M4：恢复与动态安全
Checkpoint 绑定 Manifest、恢复前动态授权、秘密租约、配置撤回与运行中控制、Runtime 兼容性、`UNKNOWN` 外部副作用核验。

## M5：生产验收
配置并发压力测试、Manifest 篡改测试、多租户越权测试、版本撤回测试、Checkpoint 恢复测试、事件重复投递测试、审计追溯测试、备份与恢复验证。

# 25. 最终架构结论

**Java Platform**：管理配置草稿、创建不可变配置版本、解析配置依赖、管理发布和撤回、调用 Python Validate、校验 Validation Receipt、创建和保存权威 Manifest、管理动态授权、管理 Provider Key 和秘密租约、管理运行配置审计。

**Python AI Engine**：提供执行能力校验、返回绑定 Hash 的 Validation Receipt、验证 Manifest、按冻结版本执行 Agent/Workflow/RAG/Tool、保存 Checkpoint、恢复原 Manifest 对应的运行、动态请求 Java 授权、获取最小秘密租约、上报真实执行事实。

**React**：提供配置编辑和发布交互、展示版本差异、展示校验结果、展示发布历史、展示 Run 使用的 Manifest 和版本信息；**不**自行生成可信 Manifest、**不**直接访问 Python 内部执行 API、**不**持有永久 Provider Key。

**最终必须坚持**：

1. 配置版本不可变。
2. 依赖版本必须明确。
3. Validate 回执必须绑定 Hash。
4. Manifest 必须绑定 Run。
5. Python 不得读取最新配置替换旧运行配置。
6. Manifest 不等于授权凭证。
7. 配置冻结不等于权限冻结。
8. 秘密不能进入 Manifest 和 Checkpoint。
9. 恢复必须使用原 Manifest。
10. 任何发布、撤回和执行行为都必须可以追溯。

**架构目标：同一个 Run，无论何时启动、恢复或查询，都能明确回答它使用了哪些配置版本、依赖了哪些资源、执行时采用了什么预算，以及这些配置是否仍然允许在当前授权条件下继续执行。**

---

# 26. 与既有真源的冲突修正记录

## 26.1 配置类型与 Hash 字段命名

| 项目 | 用户稿 §4.1/§4.2 | 真源 `数据字典` §2 |
|---|---|---|
| 版本表清单 | Provider Version / Routing Policy Version / Memory Policy Version / Evaluation Version | **`ai_model_version`/`ai_prompt_version`/`ai_agent_version`/`ai_tool_version`/`ai_workflow_version`**；**Routing/Memory/Evaluation 无版本表** |
| Hash 字段 | 统一 `content_hash` | **`ai_model_version.definition_hash`；其余版本表 `hash`** |

**后果**：用户稿的 4 类版本表在数据字典中不存在，若下游据此建表会凭空新增 4 张表并与既有 `ai_*` 体系冲突。Hash 字段名不统一是**既有事实**，强行统一需 DB 迁移。✅ §4.1/§4.2 已按数据字典收敛，并将「是否统一 Hash 命名」登记为 `CONFIG-DEC-013`。

## 26.2 Manifest 双层关系未显式引用

| 项目 | 用户稿 | 真源 `PRD-03` §10.3.4 |
|---|---|---|
| 双 Hash 关系 | 分别描述 Prompt Hash 与 Manifest Hash | 「`Run Manifest Hash` **包含** `Prompt Config Hash`，后者是前者的组成部分之一，**不是并列关系**」 |

**后果**：若未声明包含关系，实现时可能把两者做成独立并列字段，导致 Prompt 内容变更无法反映到 Manifest Hash。✅ §5.1/§5.2 已原文引用 `PRD-03` 的职责表与六条规则，并新增 §21.8（CONFIG-046~049）双 Hash 专项验收。

## 26.3 两处状态机未登记 `SPEC-STATE-001`

| 状态机 | 状态数 | 登记状态 |
|---|---|---|
| 配置版本（`DRAFT`/`VALIDATING`/…/`REVOKED`） | 7 | **未登记**（`SPEC-STATE-001` §4.1 的 18 项无此项） |
| 上传会话（`ARCH-012` 首定义） | 12 | **未登记**（`DEP-ARCH-045` 已登记） |

**处置**：两处均**在本文/`ARCH-012` 首定义**并显式标注「未登记」，统一登记待办，见 `DEP-ARCH-049`。**不擅自把新状态机当作已有真源使用**。

## 26.4 Validation Receipt 字段与 `API契约` 命名不一致

| 项目 | 本文 §7.3 | `API契约` §3 |
|---|---|---|
| 引擎版本 | `engine_version` | `engineProtocolVersion` |
| 回执 Hash | `content_hash` | `receiptHash` |
| 有效期 | `expires_at` | `expiry` |
| 校验状态 | `validation_status` | `valid`（布尔） |

**后果**：与 `ADR-206` §8.1 的 camelCase/snake_case 问题同型——**必须在传输层显式声明映射，不能靠约定俗成**，否则 Java↔Python 跨语言解析会失败或静默丢字段。

✅ **已冻结（2026-12-15，`DEP-ARCH-050` CLOSED）**：§7.3 已补显式映射表，并裁定**传输层 camelCase / 持久层 snake_case / Delegation Claim snake_case** 三层风格规则。同时澄清 **`content_hash` 与 `receiptHash` 是两个不同字段**（前者=被校验配置的 Hash，后者=回执自身防篡改 Hash），实现须同时携带不可合并。

---

# 27. 修订历史

| 版本 | 日期 | 内容 | 状态 |
|---|---|---|---|
| **V1.0-DRAFT** | 2026-12-15 | 建立配置版本与运行 Manifest 架构；五概念边界（Configuration/Version/Published/Manifest/Checkpoint）；配置对象与版本模型对齐数据字典；**双 Hash 双层结构**（`PRD-03` §10.3 原文引用）；Canonical JSON 规范化 9 条；依赖图解析与 `latest` 禁令；**Python Validate + Receipt 绑定 6 条件 + 竞态处置**；发布/撤回/回滚；Manifest 结构与 Hash 计算边界；**配置冻结 ≠ 权限冻结**（`PRD-03` §12.4 原文引用）；秘密租约；Generation 绑定与激活 7 步；Manifest-任务一致性；Checkpoint 恢复 10 项检查与 Runtime 兼容；并发编辑与发布指针；删除与审计；API/事件边界；失败场景 18 项；安全；可观测性；**49 项验收（CONFIG-001~049，含双 Hash 专项 046~049）**；13 项待决（`CONFIG-DEC-001~013`）；**标注 ADR-205/204/209/210/212 未建档**；修正 4 处问题 | **DRAFT** |

---

**文档状态：V1.0-DRAFT。本文件描述目标架构，不代表数据库表、API、服务或安全机制已经实现并通过生产验收。`ADR-205` 单点决策记录仍需独立建档。**