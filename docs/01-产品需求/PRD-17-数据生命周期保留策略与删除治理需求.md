# PRD-17：数据生命周期、保留策略与删除治理需求

| 文档属性 | 内容 |
|---|---|
| 文档编号 | PRD-17 |
| 文档名称 | 数据生命周期、保留策略与删除治理需求 |
| 文档版本 | V1.0-DRAFT |
| 所属项目 | 企业级 AI Agent / RAG 平台 |
| 架构基线 | PRD V2.0-DUAL |
| 需求追踪 | **TR-023**（已在 `00-项目治理/需求追踪矩阵.md` L91 逐字段核实） |
| 优先级 | **P0** 核心资源撤权、异步清理、删除确认；**P1** 保留策略与生命周期治理增强 |
| 文档状态 | 需求草案，尚未完成跨文档评审及实现验收 |
| 建立日期 | 2026-12-14 |

> **本篇解决的不是「删除文件」，而是整个双后端平台的数据生命周期闭环**：
> **Java 先撤销访问权限 → Python 执行数据清理并返回 ACK → Java 根据清理结果维护最终删除状态。**
>
> ⚠️ **必须避免的危险误区**：
> **数据库记录标记为已删除，不代表向量、对象存储、Memory、Checkpoint 和其他执行数据都已经清理完成。**
>
> **覆盖范围**：Document / Knowledge Base / Generation / Conversation / Message / Memory / Run / Checkpoint / Trace / Usage / 对象存储。
> **边界**：两套 PostgreSQL 之间**不能**通过跨库 JOIN、外键或共享表实现删除协作。

---

## 1. 文档目的

本 PRD 定义企业级 AI Agent / RAG 平台的**数据生命周期、保留策略、删除治理及跨服务清理协作**需求。

平台的数据分布在 **Java Platform、Python AI Engine、两个独立 PostgreSQL 数据库、向量索引及对象存储**中。

**一个业务资源可能产生多个关联数据**：

- Knowledge Base 对应 Document。
- **Document 对应 DocumentVersion、原始对象、Chunk、Embedding 和 Index Generation。**
- **Conversation 对应 Message、Context、Summary 和 Memory。**
- **Run 对应 Attempt、Checkpoint、Execution Event、Trace、Tool 结果和 Usage。**
- Evaluation 对应评估任务、执行记录和结果。
- 平台业务对象对应配置版本、审计记录及关联资源。

> **如果仅删除 Java 中的主记录，其他服务中的向量、消息、记忆和对象可能仍然存在；如果仅删除 Python 数据，又可能导致 Java 的管理状态、权限状态和执行事实不一致。**

### 核心原则

> **Java 负责资源所有权、访问权限、保留策略和最终管理状态；Python 负责 AI 执行侧数据的清理及结果确认。跨服务删除必须通过可靠命令、幂等处理、ACK 和对账完成。**

---

## 2. 产品目标

### 2.1 核心目标

1. 建立平台统一的**数据分类与生命周期管理**机制。
2. 明确 **Java Platform 与 Python AI Engine 的数据所有权**。
3. 支持 Document、Conversation 等核心资源**安全删除**。
4. **删除请求提交后立即撤销资源访问权限。**
5. 支持 Python **异步清理**执行数据并返回 ACK。
6. 支持删除命令**重复投递、清理重试和 ACK 丢失恢复**。
7. 支持资源**关联数据清单与清理结果核验**。
8. 支持 DocumentVersion、Index Generation 等**版本化数据的生命周期管理**。
9. 支持 Conversation、Message、Summary 和 Memory 的**关联清理**。
10. 明确 Run、Checkpoint、Trace、Usage 等执行数据的**保留与删除边界**。
11. 支持保留策略、到期识别和待清理任务管理。
12. 提供**可审计、可追踪、可恢复**的数据生命周期管理能力。

### 2.2 非目标

**本 PRD 不直接定义**：完整企业数据治理平台 / 数据分类分级的全行业标准体系 / 法律法规适用性判断 / 完整电子取证平台 / 独立的数据备份产品 / 独立的数据归档产品 / 跨区域数据同步平台 / 自动化数据脱敏平台 / 物理磁盘安全擦除证明 / 数据库底层存储引擎的回收机制。

> **备份恢复、数据迁移和基础设施存储清理由部署运维及数据库设计文档定义；本 PRD 只规定其与业务资源生命周期的关系。**

---

## 3. 数据生命周期治理原则

### 3.1 数据所有权原则

| 数据类别 | Java Platform | Python AI Engine |
|---|---|---|
| Tenant/User/RBAC/ACL | 主数据及权限真源 | 验证可信授权上下文 |
| Knowledge Base | 元数据、权限、生命周期、**active generation 指针** | 处理与检索执行数据 |
| Document | 元数据、ACL、**对象归属**、版本状态 | 解析产物、Chunk、Embedding、索引 |
| Conversation | 所有权、私有范围、保留与删除策略 | Message、Context、Summary、Memory |
| Run/Task | 创建、授权、取消/恢复意图及状态投影 | Execution、Attempt、Checkpoint、执行事件 |
| Usage | **唯一账本**、费用和保留策略 | 原始计量事实及上报状态 |
| Trace | 查询授权、平台审计策略 | 执行 Trace 和必要的关联事实 |
| Evaluation | 任务元数据、权限及结果投影 | 评估执行事实与结果 |
| Provider/Model/Prompt | 配置、版本及生命周期 | 执行时使用的受控版本 |

> **任何服务不得擅自删除其他服务拥有的主数据。**

### 3.2 先撤权、后清理原则（本篇最核心）

```text
1. Java 校验删除权限
2. Java 将目标资源置为 DELETING
3. Java 立即撤销目标资源的读取和检索授权     ← 关键：不等清理完成
4. Java 生成稳定删除命令并通过 Outbox 投递
5. Python 根据命令清理其负责的数据
6. Python 返回清理结果 ACK
7. Java 核验清理结果及关联资源状态
8. Java 将资源置为最终 DELETED
```

**关键要求**：

- **`DELETING` 不是最终删除完成状态。**
- **清理未完成期间，目标资源不能重新进入可访问状态。**
- **旧向量、旧 Memory 或旧 Context 即使仍存在，也不得被召回或输出。**
- **ACK 丢失不能导致 Java 错误认定删除失败或成功。**
- **清理失败必须保留待办，不能重新开放访问权限。**

### 3.3 最小权限与租户隔离原则

1. 所有生命周期操作必须经过 **Java 授权**。
2. 租户隔离由**服务端强制**执行。
3. Python 只接受具有**有效服务身份和授权范围**的删除命令。
4. 删除命令必须**绑定目标资源及其租户**。
5. **不允许通过客户端自报 `tenantId` 删除其他租户数据。**
6. **不允许使用一个租户的删除命令清理另一个租户的资源。**
7. 删除、恢复、查看清理结果都必须执行相应权限校验。

### 3.4 双数据库隔离原则

平台拥有两个独立 PostgreSQL 数据库：`platform_db` / `ai_engine_db`

**两库之间**：

- **不建立跨库外键。**
- **不进行跨库 JOIN。**
- **不共享业务表。**
- **不允许通过直接访问对方数据库完成生命周期协作。**
- 通过 **API、MQ、Outbox、Inbox、稳定命令 ID 和对账机制**协作。

---

## 4. 数据分类与生命周期范围

### 4.1 数据分类

| 分类 | 数据对象 | 主要责任方 |
|---|---|---|
| 身份与权限数据 | Tenant、User、Role、ACL、授权状态 | Java |
| 配置与版本数据 | Provider、Model、Prompt、Agent、Workflow 版本 | Java |
| 知识数据 | KB、Document、DocumentVersion | Java |
| **知识执行产物** | **Chunk、Embedding、Generation、Retrieval Context** | **Python** |
| 会话数据 | Conversation 元数据 | Java |
| **会话执行数据** | **Message、Context、Summary、Memory** | **Python** |
| 运行数据 | Task、Run 管理投影 | Java |
| **执行数据** | **Execution、Attempt、Checkpoint、Step** | **Python** |
| 观测数据 | Trace、Execution Event、阶段耗时 | 按数据归属及职责边界管理 |
| 计量数据 | **Usage Ledger**、价格及费用记录 | Java |
| 原始计量事实 | Provider Usage、Attempt Usage | Python |
| 评估数据 | 评估任务元数据及结果投影 | Java |
| 评估执行数据 | Case 执行事实及结果产物 | Python |
| 文件数据 | 原始上传对象及派生对象 | 按对象归属及执行产物职责协作 |
| 审计数据 | 管理操作、权限及生命周期审计 | Java |

> **本表定义逻辑归属，不表示所有实体均已建立对应数据库表。**

### 4.2 生命周期阶段

| 阶段 | 说明 |
|---|---|
| `ACTIVE` | 正常使用，满足访问条件 |
| `EXPIRED` | 已达到保留期限，等待清理或按策略处理 |
| `DELETING` | **已撤权，正在执行异步清理** |
| `DELETE_FAILED` | **清理失败，等待重试或人工处理** |
| `DELETED` | 满足删除完成条件 |
| `ARCHIVED` | 归档状态，仅在对应资源支持归档时使用 |

**说明**：

1. 上述是**跨资源的逻辑状态模型**。
2. **具体实体可以使用自身状态枚举，不要求所有表采用完全相同的字段。**
3. **`ARCHIVED` 不代表资源已经删除。**
4. **`EXPIRED` 不代表已经完成物理清理。**
5. **`DELETED` 的完成条件必须根据资源类别定义。**
6. **不得仅凭数据库软删除标记推断所有关联数据已清理。**

---

## 5. 功能需求

### 5.1 FR-17-001：数据生命周期元数据管理

**优先级：P0**

**至少支持**：`resourceType` / `resourceId` / `tenantId` / `ownerId`（适用时）/ `lifecycleStatus` / `createdAt` / `updatedAt` / `expiresAt`（适用时）/ `deletedAt`（适用时）/ `retentionPolicyId`（适用时）/ `deletionCommandId`（删除期间）/ `deletionCompletedAt`（删除完成时）。

**约束**：

1. 生命周期状态由**资源管理责任方**维护。
2. **Java 管理的业务资源不能由 Python 直接修改其最终管理状态。**
3. Python 清理状态通过 **ACK 或对账结果**反馈 Java。
4. 资源关联关系必须可追溯。
5. **不能将执行侧数据的存在与 Java 管理状态混为一谈。**

### 5.2 FR-17-002：保留策略管理

**优先级：P1**

**策略至少需要表达**：`policyId` / `policyName` / `resourceType` / `tenantScope` / `retentionDuration` 或到期计算规则 / `policyStatus` / 生效时间 / 适用的数据类别 / 创建人 / 更新时间 / 策略版本。

**策略约束**：

1. **Java 是保留策略的管理中心。**
2. **Python 只能执行 Java 下发的有效清理任务。**
3. 不同数据类别允许采用**不同**保留期限。
4. **不得将所有数据默认使用相同保留期限。**
5. 保留策略变更**不得无审计地覆盖历史配置**。
6. **到期识别和真正删除必须区分。**
7. **未确定保留策略的敏感数据不得擅自无限期保存。**
8. 保留策略的具体时长必须由产品、数据治理和部署要求评审确定。

> **本版本不擅自规定消息、Trace、Usage 或审计记录的具体保留天数。**

### 5.3 FR-17-003：资源到期识别

**优先级：P1**

```text
1. 生命周期调度任务扫描适用资源
2. 根据当前有效保留策略计算到期状态
3. 校验资源当前状态及是否存在未完成任务
4. 将符合条件的资源纳入待处理清单
5. 根据资源类别进入归档、删除或其他经批准的处理流程
6. 保留识别结果及处理记录
```

**约束**：

- **到期扫描必须幂等。**
- **不得仅根据客户端提交的时间判断资源过期。**
- **不得删除仍被有效业务引用的资源**，除非对应删除规则明确允许。
- **不能因重复扫描重复创建清理命令。**
- **策略变更后必须明确新策略是否影响已经进入删除流程的资源。**

### 5.4 FR-17-004：删除请求与立即撤权

**优先级：P0**

**适用范围至少包括**：Document / Knowledge Base（需处理关联 Document）/ Conversation / Memory（按所属 Conversation 或明确的独立资源范围）/ 其他经确认支持删除的业务资源。

**删除入口由 Java Platform 提供。**

```text
1. 校验调用者的删除权限
2. 校验目标资源归属和租户
3. 使用 Idempotency-Key 或等价幂等机制识别重复删除请求
4. 资源进入 DELETING
5. 立即撤销读取、检索、引用和后续输出权限
6. 生成稳定 commandId
7. 通过 Outbox 可靠发布删除命令
8. 返回异步处理结果及可查询的任务标识
```

> **删除请求返回成功受理，不等于删除已经完成。**

### 5.5 FR-17-005：异步删除命令

**优先级：P0**

**删除命令至少包含**：`commandId` / `schemaVersion` / `tenantId` / `resourceType` / `resourceId` / `deletionScope` / `resourceVersion` 或 generation 信息（适用时）/ `issuedAt` / `deadline`（适用时）/ `traceparent`。

**约束**：

1. **`commandId` 必须稳定且唯一。**
2. **相同 `commandId` 的重复命令不得重复产生破坏性副作用。**
3. 命令必须**限定目标资源及清理范围**。
4. **Python 不得根据模糊的资源名称自行扩大删除范围。**
5. **旧版本命令不得误删新版本数据。**
6. 命令消费必须记录处理结果。
7. 清理失败必须支持**安全重试**。
8. **不能通过跨库直接访问替代命令机制。**

### 5.6 FR-17-006：Python 执行侧清理

**优先级：P0**

**Document 清理范围**：Chunk / Embedding / **对应 Index Generation 中的文档数据** / 解析及处理产物 / **检索 Context 中与目标资源关联的数据** / 其他由 Document 派生的执行产物 / 按对象归属确定需要清理的派生对象。

**Conversation 清理范围**：Message / Context / Summary / **Memory** / **Memory Vector** / 与会话关联的可删除执行上下文。

**清理约束**：

1. **按 tenant 和资源 ID 精确限定范围。**
2. **先阻断读取和检索，再执行物理清理。**
3. 清理操作必须**幂等**。
4. **部分清理失败不得返回完整成功 ACK。**
5. 必须记录**清理阶段及错误原因**。
6. 必须能够**识别已清理和未清理项目**。
7. **不能因为一个派生数据删除失败而重新开放主资源访问。**
8. 清理结果必须能够用于 **Java 侧核验**。

### 5.7 FR-17-007：删除 ACK 与最终状态确认

**优先级：P0**

**ACK 至少包含**：`commandId` / `tenantId` / `resourceType` / `resourceId` / `resourceVersion` 或 generation（适用时）/ `cleanupStatus` / `cleanedItems` / `failedItems` / `completedAt` / `errorCode`（失败时）/ `manifestHash` 或清理范围摘要（适用时）。

| 清理结果 | Java 处理 |
|---|---|
| 全部清理成功 | 核验后允许最终标记 `DELETED` |
| 部分清理成功 | **保持未完成状态，记录剩余项目** |
| 清理失败 | 进入待重试或人工处理状态 |
| **ACK 丢失** | 通过**重投或对账**恢复 |
| 重复 ACK | 幂等处理 |
| **过期版本 ACK** | **不得错误确认新版本删除** |
| **不匹配 `commandId`** | **拒绝并记录异常** |

> **Java 只有在满足该资源定义的删除完成条件后，才能将管理状态更新为 `DELETED`。**
> **对于需要清理对象存储的资源，必须将对象清理结果纳入对应完成条件，不能只凭向量删除成功就宣布整个资源删除完成。**

### 5.8 FR-17-008：删除失败与重试

**优先级：P0**

**失败原因至少区分**：Python 服务不可用 / MQ 投递失败 / 命令消费失败 / **部分向量清理失败** / **对象存储删除失败** / 关联数据缺失 / ACK 发送失败 / Java 状态确认失败 / **命令版本冲突** / **资源清理范围核验失败**。

**处理要求**：

1. 保留失败原因。
2. 保留最后处理阶段。
3. 支持**幂等重试**。
4. 支持失败任务查询。
5. 支持必要的人工介入。
6. 超过重试策略仍失败时，进入**可审计的异常处理状态**。
7. **未完成清理的资源保持撤权。**
8. **不允许用「重试次数达到上限」替代删除完成。**

### 5.9 FR-17-009：删除结果对账

**优先级：P0**

**对账目标**：

- 找出 Java 已发出但 Python 未确认的删除命令。
- 找出 Python 已完成但 Java 未收到 ACK 的删除。
- 找出部分清理失败的资源。
- 找出命令和 ACK 版本不一致的情况。
- 找出长期处于 `DELETING` 的资源。
- **找出 Java 已标记完成但执行侧仍有未清理项目的异常情况。**

**对账要求**：

1. 使用**稳定 `commandId` 和有界 cursor**。
2. Python 提供其执行侧事实。
3. Java 负责修复管理状态投影。
4. **不允许跨库读取对方数据库。**
5. **对账不能重复执行非幂等清理。**
6. 对账结果必须保留审计信息。
7. 无法自动确定的冲突进入人工处理。

### 5.10 FR-17-010：Document 与 Generation 生命周期

**优先级：P0**

**规则**：

1. **DocumentVersion 表示原始文档版本。**
2. **Index Generation 表示由固定处理配置生成的索引版本。**
3. 新 profile、Embedding 维度或切片策略应生成**新的 Generation**。
4. **新 Generation 未完成构建和核验前不得激活。**
5. **Java 管理 active generation 指针。**
6. Python 负责索引构建、核验、检索投影和派生数据清理。
7. **删除 Document 时，必须阻止其旧版本和旧 Generation 继续被检索。**
8. **删除命令必须包含足够的版本信息，防止误删其他有效资源。**
9. **删除旧 Generation 不得影响仍被合法引用的活动 Generation**，除非整个资源进入删除流程。
10. **删除期间旧向量即使仍存在，也不得进入 ANN 召回结果。**

### 5.11 FR-17-011：Conversation 与 Memory 生命周期

**优先级：P0**

**删除要求**：

1. Conversation 删除由 Java 校验所有权和权限。
2. **Java 立即撤销该 Conversation 的读取权限。**
3. Python 清理关联 Message、Context、Summary 和 **Memory**。
4. **关联 Memory Vector 必须纳入清理范围。**
5. **清理命令不得越过当前用户及租户隔离边界。**
6. ACK 必须能**证明**目标 Conversation 的清理处理结果。
7. **删除后不得通过旧 Run 恢复读取已删除记忆。**
8. **删除后不得通过其他会话的 Memory 检索重新召回已删除内容。**
9. **管理员查看 Trace 或审计记录，不自动获得查看私有消息正文的权限。**

> **独立 Memory 删除必须明确其资源范围和关联关系，不能只删除 Memory 元数据而遗留向量内容。**

### 5.12 FR-17-012：Run、Checkpoint 与执行数据生命周期

**优先级：P1**

**涉及**：Execution / Attempt / Checkpoint / Step / Execution Event / Tool 执行结果 / 临时上下文 / 中间结果。

**管理原则**：

1. Java 管理 Run 的创建、授权、取消/恢复意图和状态投影。
2. Python 管理实际 Execution、Attempt 和 Checkpoint。
3. **运行终态不能直接推断所有执行数据已删除。**
4. **Checkpoint 清理不得破坏仍需恢复的合法运行。**
5. **正在执行、等待审批或等待恢复的 Run 不得被普通到期清理误删。**
6. 清理执行数据时必须考虑**旧 Worker、租约和 fencing 约束**。
7. 运行数据的保留期必须与**排障、恢复和审计需求协调**。
8. **执行事实清理不能绕过 Java 对 Run 的授权状态。**

> 具体 Run、Checkpoint 和 Event 的保留期限，以及终态后是否支持主动删除，待技术设计和运营策略确认。

### 5.13 FR-17-013：Trace、Context 与观测数据生命周期

**优先级：P1**

**约束**：

1. **Trace 查看必须经过授权。**
2. **Trace 中的资源引用不能绕过原资源 ACL。**
3. **查看 Context 必须重新校验原资源权限。**
4. **删除原资源后，不能通过 Trace 继续获取已撤权正文。**
5. 日志和 Trace 不得包含秘密、完整 Key 或不必要的敏感正文。
6. Trace 的保留期限必须独立评审。
7. **删除 Trace 原始内容与保留必要审计元数据应区分处理。**
8. **不能因为保留 Trace 就重新赋予用户读取已删除资源的权限。**

> 本需求**不要求 Trace 保存完整 Prompt、消息正文或工具敏感参数**。

### 5.14 FR-17-014：Usage 与账单数据生命周期

**优先级：P1**

**涉及**：Python 原始 Usage 事实 / Java Usage Ledger / 费用核算结果 / 价格版本引用 / Usage 补报记录 / 账单导入原始记录 / 对账结果 / 修正和审计记录。

**规则**：

1. **Java Usage Ledger 仍是唯一正式计费账本。**
2. **Python 原始 Usage 不得作为第二套可编辑账本。**
3. **原始计量事实与正式费用账本应分别管理生命周期。**
4. **删除 Run 或执行上下文不能自动推断正式费用账本可以删除。**
5. **费用修正及对账关联必须保持可追溯。**
6. 计费数据保留期应与 **PRD-16** 的账务追溯要求协调。
7. 账单原始数据和审计记录的保留策略应独立评审。
8. **任何删除不得造成账本金额无法解释或历史费用无法追溯。**

> 具体保留期限及依法删除、业务审计之间的处理规则，需由治理与运营决策确认。

### 5.15 FR-17-015：对象存储生命周期

**优先级：P0**

**涉及**：原始上传文件 / DocumentVersion 对象 / 解析中间文件 / 派生文件 / 临时处理文件 / 其他与 Document 或业务资源关联的对象。

**约束**：

1. **Java 管理原始对象归属及生命周期。**
2. Python 可以按受控任务处理对象。
3. **Python 不得绕过 Java 资源授权任意删除对象。**
4. **对象 Key 必须能追溯到所属租户和业务资源。**
5. **删除 Document 时必须识别关联对象。**
6. 删除失败必须可记录和重试。
7. **对象删除 ACK 必须能与 `commandId` 关联。**
8. **不得仅删除数据库引用而遗留未受管理的对象。**
9. **不得仅根据文件名或用户输入路径构造删除目标。**
10. **对象清理完成前，Java 不得将依赖对象删除的资源错误标记为完整删除。**

### 5.16 FR-17-016：删除审计与操作追踪

**优先级：P0**

**至少包括**：创建删除请求 / 删除权限校验结果 / 资源进入 `DELETING` / 命令创建和投递 / Python 开始清理 / 清理成功或失败 / ACK 接收 / ACK 核验 / 对账发现差异 / 重试操作 / 人工处理 / 最终 `DELETED` 状态。

**审计记录应包含**：操作主体 / `tenantId` / `resourceType` / `resourceId` / `commandId` / 操作时间 / 操作结果 / 失败原因或错误码 / 必要的关联 Trace ID。

> **审计日志不得为了保留操作证据而存储不必要的完整消息正文、Prompt 或秘密。**

### 5.17 FR-17-017：生命周期管理工作台

**优先级：P1**

**至少支持查看**：资源生命周期状态 / 资源到期状态 / 保留策略 / 待删除任务 / 正在清理任务 / **清理失败任务** / **ACK 等待任务** / **长时间未完成删除的资源** / 对账异常 / 最近处理结果。

**有权限的运维或管理员可以**：查询删除任务 / 查看失败原因 / **发起受控重试** / 查看清理结果 / 处理需要人工介入的异常。

> **人工重试不能绕过原资源授权、租户隔离或幂等约束。**

**合计：17 条功能需求（`FR-17-001`~`FR-17-017`）**---

## 6. 核心业务流程

### 6.1 Document 删除流程

```text
React        Java Platform      Outbox/MQ      Python AI Engine     Object Storage
  │                │                 │                 │                   │
  ├─DELETE Doc────>│                 │                 │                   │
  │                │ 1.校验租户与删除权限                 │                   │
  │                │ 2.状态→DELETING  │                 │                   │
  │                │ 3.立即撤销ACL/检索可见性             │                   │
  │                ├─写DeleteDocument命令─>│              │                   │
  │<──202 Accepted─┤                 │                 │                   │
  │                │                 ├─投递删除命令────>│                   │
  │                │                 │  4.校验commandId与资源范围             │
  │                │                 │  5.清理Chunk/Embedding/Generation     │
  │                │                 │  6.清理关联Context和派生产物           │
  │                │                 │  7.按授权范围删除关联对象──>│          │
  │                │                 │                 │<──对象清理结果────┤
  │                │                 │  8.核验清理结果  │                   │
  │                │<──DocumentDeleted ACK─────────────┤                   │
  │                │ 9.核验ACK与清理范围                │                   │
  │                │ 10.更新最终状态 DELETED            │                   │
```

**关键要求**：

- **Java 撤权发生在异步清理之前。**
- **ACK 必须与原始 `commandId` 对应。**
- **对象清理失败不能返回完整成功 ACK。**
- **清理过程中旧向量不能被召回。**

### 6.2 Conversation 删除流程

```text
React        Java Platform         MQ        Python AI Engine
  │                │                │               │
  ├─DELETE Conv───>│                │               │
  │                │ 1.校验所有权及删除权限          │
  │                │ 2.标记 DELETING │               │
  │                │ 3.撤销消息和会话读取权限        │
  │                ├─发布DeleteConversation─>│       │
  │<──202 Accepted─┤                ├─投递─────────>│
  │                │                │  4.清理 Message
  │                │                │  5.清理 Context/Summary
  │                │                │  6.清理 Memory/Memory Vector
  │                │                │  7.核验关联清理范围
  │                │<──ConversationDeleted ACK──────┤
  │                │ 8.核验ACK       │               │
  │                │ 9.更新 DELETED  │               │
```

### 6.3 删除失败与对账流程

```text
Java 创建删除命令
  ↓
Outbox 可靠投递
  ↓
Python 消费命令 → 执行幂等清理
  ↓
所有目标是否清理成功?
  ├─ 是 → 发送成功 ACK
  │        ↓
  │   Java 是否收到 ACK?
  │    ├─ 是 → 核验命令和清理范围
  │    │        ├─ 通过 → 最终标记 DELETED
  │    │        └─ 不通过 → 进入重试/人工处理
  │    └─ 否 → 等待重投或对账 → 查询 Python 执行事实 → 重新核验
  └─ 否 → 记录部分失败/失败原因 → 进入重试或人工处理
```

### 6.4 保留策略到期流程

```text
生命周期调度扫描
  ↓
读取有效保留策略
  ↓
计算资源是否到期
  ├─ 否 → 继续保留
  └─ 是 → 校验资源状态和依赖
           ├─ 不允许清理 → 记录待处理/阻塞原因
           └─ 允许清理 → 生成生命周期处理任务
                          ↓
                     按资源类别执行归档或删除
                          ↓
                     记录结果和审计
```

---

## 7. 数据模型需求

> **本节定义逻辑实体，不表示当前数据库已经存在这些表。** 具体表名、字段类型、索引、约束和数据库归属由数据字典及 DB 设计文档确认。

### 7.1 生命周期管理实体

| 逻辑实体 | 职责 | 建议归属 |
|---|---|---|
| RetentionPolicy | 保留策略定义与版本 | Java |
| ResourceLifecycleRecord | 资源生命周期状态 | 资源管理责任方 |
| DeletionCommandRecord | 删除命令管理及投递状态 | Java |
| DeletionTaskRecord | 清理任务状态 | Java / Python 各自记录执行事实 |
| DeletionAckRecord | 删除 ACK 管理记录 | Java |
| CleanupManifest | 清理范围及结果清单 | 按执行事实归属 |
| LifecycleAuditRecord | 生命周期操作审计 | Java |
| LifecycleReconciliationRecord | 删除对账结果 | Java |

### 7.2 ResourceLifecycleRecord 关键字段

| 字段 | 说明 |
|---|---|
| `id` | 生命周期记录 ID |
| `tenant_id` | 租户 ID |
| `resource_type` | 资源类型 |
| `resource_id` | 资源 ID |
| `lifecycle_status` | 生命周期状态 |
| `retention_policy_id` | 保留策略 ID |
| `expires_at` | 预计到期时间 |
| `deletion_command_id` | 当前删除命令 ID |
| `deletion_requested_at` | 删除请求时间 |
| `deletion_completed_at` | 删除完成时间 |
| `row_version` | 乐观锁版本 |
| `created_at` | 创建时间 |
| `updated_at` | 更新时间 |

> ⚠️ **关键设计决策**：**具体是否采用独立生命周期表，或复用各业务资源自身状态字段，需要在 DB 设计阶段确定，不能重复维护两个互相冲突的状态真源。**

### 7.3 DeletionCommandRecord 关键字段

| 字段 | 说明 |
|---|---|
| `command_id` | **稳定删除命令 ID** |
| `tenant_id` | 租户 ID |
| `resource_type` | 资源类型 |
| `resource_id` | 目标资源 ID |
| `resource_version` | 目标资源版本（适用时） |
| `deletion_scope` | 清理范围 |
| `command_status` | 命令状态 |
| `retry_count` | 重试次数 |
| `issued_at` | 命令发出时间 |
| `last_attempt_at` | 最近执行时间 |
| `completed_at` | 完成时间 |
| `error_code` | 错误码 |
| `row_version` | 状态版本 |

### 7.4 Deletion ACK 关键字段

| 字段 | 说明 |
|---|---|
| `command_id` | 对应命令 ID |
| `tenant_id` | 租户 ID |
| `resource_type` | 资源类型 |
| `resource_id` | 目标资源 ID |
| `cleanup_status` | 清理结果 |
| `cleaned_items` | 已清理项目摘要 |
| `failed_items` | 失败项目摘要 |
| `manifest_hash` | **清理范围摘要** |
| `completed_at` | 执行完成时间 |
| `error_code` | 错误码 |

### 7.5 数据库归属

**Java `platform_db`**：保留策略 / Java 管理资源的生命周期状态 / 删除命令与投递状态 / ACK 接收记录 / 删除对账记录 / 生命周期审计。

**Python `ai_engine_db`**：执行侧清理任务事实 / 清理阶段和错误记录 / 删除命令消费状态 / 执行侧 ACK 生成事实 / 清理范围核验信息。

**对象存储**：原始上传文件 / DocumentVersion 对象 / 受控派生对象。

> **两套 PostgreSQL 数据库之间保持独立账号、独立事务和独立数据边界。**

---

## 8. API 与事件需求

> **本节定义业务契约要求，不代表对应接口已经实现。** 具体 URL、Schema、错误码和版本由 API 契约文档统一维护。

### 8.1 Java 公网 API

| 方法 | 能力 | 说明 |
|---|---|---|
| `DELETE` | 删除 Document | 撤权并异步清理 |
| `DELETE` | 删除 Conversation | 撤权并异步清理 |
| `GET` | 查询删除任务 | 查看生命周期处理状态 |
| `GET` | 查询资源生命周期 | 查看资源当前状态 |
| `GET` | 查询保留策略 | 查看有权访问的策略 |
| `POST` | 创建或更新保留策略 | 受权管理员操作 |
| `GET` | 查询清理失败任务 | 生命周期运营治理 |
| `POST` | 受控重试清理任务 | 有权限人员执行 |

**已有 API 契约中已定义**（✅ 已核实）：

- 契约 L29：`POST / DELETE /api/v1/documents/{id}/reindex、/api/v1/documents/{id}` — **「202任务，DELETING立即撤权，完成需 Python ACK」**
- 契约 L39：`DELETE /api/v1/conversations/{id}` — **「撤访问 + Python 正文/记忆清理 ACK」**

> **新增的策略管理、通用生命周期查询和重试接口需要后续统一进入 API 契约评审。**

### 8.2 Java → Python 删除命令

事件名称可以沿用已有契约中的 **`DeleteDocument`**，其他资源类型按统一命名规则扩展。

**命令至少包含**：`schemaVersion` / `commandId` / `tenantId` / `resourceType` / `resourceId` / `deletionScope` / `resourceVersion` / `issuedAt` / `deadline` / `traceparent`

> ✅ 契约 L105 命令清单中**已含 `DeleteDocument`**。

### 8.3 Python → Java 删除结果事件

**现有契约已定义 `DocumentDeleted` 等事实事件**（✅ 契约 L105 已含 `DocumentDeleted`）。

后续应统一核实是否需要扩展：`DocumentDeleted` / `ConversationDeleted` / `MemoryDeleted`（是否独立删除待确认）/ `CleanupFailed` / `CleanupProgress`（如确有工作台实时展示需求）。

**事件必须遵循**：

1. 稳定事件 ID。
2. 至少一次投递。
3. Java 幂等消费。
4. 乱序状态保护。
5. **ACK 与 `commandId` 关联。**
6. 可重放和可对账。
7. 错误信息脱敏。

### 8.4 对账接口

沿用 API 契约已有的**内部 reconciliation 机制**（✅ 契约 L60：`GET /internal/v1/reconciliation` — 「返回 event/usage/**删除 ACK** 等事实以补投影」）。

**对账应支持有界 cursor，并能按资源类型、Run 或删除命令范围查询执行侧事实。**

> **不允许通过直接访问 `ai_engine_db` 修复 `platform_db` 中的删除状态。**

---

## 9. 前端需求

### 9.1 资源生命周期展示

当前生命周期状态 / 创建时间 / 保留策略 / 到期时间（适用时）/ 删除请求时间 / 清理任务状态 / 删除完成时间 / **最近失败原因**。

### 9.2 删除确认与结果反馈

**删除操作应明确提示**：删除目标 / **删除范围** / **删除后无法继续访问的影响** / **是否为异步删除** / 当前处理状态。

> **提交删除请求后展示 `DELETING`，不得直接显示为删除完成。**

### 9.3 生命周期运营视图（P1）

待清理任务 / 清理中任务 / 失败任务 / **长时间未完成任务** / **ACK 丢失或待核验任务** / 对账异常 / 保留策略列表 / 到期资源统计。

### 9.4 权限要求

- 普通用户只能查看自身有权访问的资源状态。
- 企业管理员只能管理本企业范围内的数据生命周期。
- 平台管理员根据平台授权查看跨租户治理数据。
- **Trace 和审计详情不能自动展示原始消息正文。**

---

## 10. 安全要求

1. **删除命令必须由可信 Java 服务创建。**
2. **Python 必须校验服务身份、签名及 delegation。**
3. delegation 必须限定 audience、tenant、resource scope 和允许动作。
4. **已过期 delegation 必须拒绝。**
5. 删除命令必须限定资源 ID 和版本。
6. **Python 不得接受任意对象存储路径作为删除指令。**
7. **对象删除必须经过受控对象归属校验。**
8. **删除期间立即撤销检索和读取权限。**
9. **Context、Trace、引用查看仍需原资源权限。**
10. Memory 必须按 tenant 和 user 隔离。
11. 删除 ACK 不得暴露不必要的原始正文。
12. 所有清理操作必须可审计。
13. **不得通过恢复旧 Run 或旧 Checkpoint 绕过删除状态。**
14. **不得让旧 Worker 在撤权或清理后重新提交有效的旧数据。**
15. **不得将清理失败作为重新开放资源的理由。**

---

## 11. 异常与边界场景

| 场景 | 预期行为 |
|---|---|
| 删除命令重复投递 | Python 幂等处理 |
| ACK 重复到达 | Java 幂等消费 |
| **ACK 丢失** | **通过重投或对账恢复** |
| Python 服务不可用 | **资源保持撤权，等待清理** |
| MQ 中断 | Outbox 保留命令，恢复后重投 |
| **部分 Chunk 删除失败** | **不返回完整成功 ACK** |
| **向量已删除、对象未删除** | **保持未完成状态** |
| 对象已删除、ACK 丢失 | 对账确认实际结果 |
| **旧 Generation 仍有向量** | **不得被召回** |
| **新 Generation 已激活** | **旧版本清理不能误删新版本** |
| **Conversation 删除后恢复旧 Run** | **不得重新读取已删除 Memory** |
| **Memory 向量残留** | **不得进入其他会话召回** |
| 删除时 Run 正在执行 | 依据资源关系及授权规则阻止后续访问 |
| Checkpoint 正在被恢复 | 不得让恢复操作绕过删除状态 |
| **删除 ACK 版本不匹配** | **拒绝确认并记录异常** |
| 租户 ID 不匹配 | 拒绝清理 |
| **删除任务超过重试上限** | **进入异常处理，不标记成功** |
| 保留策略被修改 | 按已确认的策略变更规则处理 |
| **Usage 账本关联 Run 被删除** | **不自动删除正式账本** |
| **Trace 仍引用已删除 Document** | **不允许通过 Trace 获取原文** |

---

## 12. 非功能需求

### 12.1 一致性

- **Java 是管理元数据、权限和最终生命周期状态的权威。**
- **Python 是 AI 执行侧清理事实的权威。**
- 跨服务清理采用**异步最终一致性**。
- **不要求跨库分布式事务。**
- **删除命令必须幂等。**
- **ACK 必须能够关联原命令。**
- **最终状态必须经过核验。**

### 12.2 可恢复性

- **Outbox 保证删除命令可重投。**
- Python 清理失败可以安全重试。
- **ACK 丢失可以通过对账恢复。**
- 部分清理结果必须持久化。
- **删除任务不能因服务重启而丢失。**
- **不得仅依赖 MQ 消息重投发现所有遗漏任务。**

### 12.3 可审计性

所有删除请求、清理操作、ACK、重试和人工介入必须可以追溯。

> **审计记录不能成为绕过原资源 ACL 的读取入口。**

### 12.4 可观测性

**至少应监控**：`DELETING` 资源数量 / 删除命令积压量 / 清理失败数量 / **ACK 等待数量** / 删除任务处理耗时 / **对账差异数量** / 超过处理期限的任务数量。

> 具体告警阈值由 **PRD-12** 和运维设计统一确定。

### 12.5 性能与容量

> **删除流程是异步流程，不要求删除请求同步等待所有物理数据清理完成。**

删除请求应**快速完成权限撤销和任务受理**；实际清理耗时应单独监控。

> 清理吞吐、批次大小、并发度和最大重试窗口需要在技术设计与容量测试阶段确定。

---

## 13. 验收标准

### 13.1 权限撤销

**Document 进入 `DELETING` 后立即不可检索** / **Conversation 进入 `DELETING` 后立即不可读取** / **删除期间旧向量仍存在也不能召回** / **删除后旧 Run 不得恢复读取已删除 Memory** / Trace 和 Context 查看仍受原资源权限约束

### 13.2 异步清理

Java 能生成稳定删除命令 / Python 能按命令范围清理 / **重复命令不会重复产生破坏性副作用** / 清理结果能够生成 ACK / **部分失败不能被认定为完整成功** / **ACK 与原始命令能够准确关联**

### 13.3 最终删除确认

**Java 收到并核验成功 ACK 后才能最终标记 `DELETED`** / **ACK 丢失时可以通过对账恢复** / **对象存储清理结果纳入适用资源的完成条件** / **旧版本 ACK 不能确认新版本资源删除** / **清理失败不会重新开放资源访问**

### 13.4 保留策略

能够定义资源类别的保留策略 / 能识别到期资源 / **到期状态与删除完成状态明确区分** / 不同数据类别可以采用不同保留策略 / 策略变更有审计记录 / **未确定的保留期限不会被误报为已经冻结**

---

## 14. 测试用例映射

本 PRD 重点对应总 PRD 测试验收矩阵中的 **`DOC-03`、`MEM-01`**，并关联 **`EVT-02`、`OPS-01`、`OPS-02`**。

> ✅ **五项均已逐字核实**：
> - **`DOC-03`（L35）**：「删除期间检索/漏删/ACK丢失 | **Java 立即拒访问，Python 幂等清理、ACK 对账，旧向量存在仍不可见**」
> - **`MEM-01`（L44）**：「私有会话/窗口 tool pair/跨 user/删除记忆 | Java 所有权 + Python 检索范围，call/result 完整；**删除后无法召回并 ACK**」
> - **`EVT-02`（L21）**：「事务后未发布、发布后未标 SENT、消费者宕机 | Outbox 至少一次补发、DEAD/DLQ 可查；**结果可从 Python cursor 对账**」
> - **`OPS-01`（L56）**：「Python 停止/Java 授权不可用/MQ 中断 | **Java 管理仍可用**；AI 明确异常，**不绕授权继续**；任务/事件/usage 可对账」
> - **`OPS-02`（L57）**：「两库+对象备份恢复、generation/checkpoint 错版本 | **hash/授权/索引核验后开放**；不能用错误版本继续 run 或激活未知向量」

| 测试 ID | 来源测试项 | 测试场景 | 预期结果 |
|---|---|---|---|
| `LIFE-01` | `DOC-03` | 删除期间检索 | Java 立即拒绝访问 |
| `LIFE-02` | `DOC-03` | 向量残留 | 旧向量不能被召回 |
| `LIFE-03` | `DOC-03` | 删除 ACK 丢失 | 对账后恢复正确状态 |
| `LIFE-04` | `DOC-03` | 部分清理失败 | 不标记完整删除 |
| `LIFE-05` | `DOC-03` | 重复删除命令 | 幂等处理 |
| `LIFE-06` | `DOC-03` | 对象存储删除失败 | 保持待清理状态 |
| `LIFE-07` | `DOC-02`/`DOC-03` | Generation 版本冲突 | 不误删新 Generation |
| `LIFE-08` | `MEM-01` | Conversation 删除 | 消息及上下文不能继续读取 |
| `LIFE-09` | `MEM-01` | Memory 删除 | 删除后无法召回并返回 ACK |
| `LIFE-10` | `MEM-01` | 跨用户 Memory 检索 | 不允许跨用户访问 |
| `LIFE-11` | `EVT-02` | Outbox 未发布或重复发布 | 删除命令可恢复且不重复产生副作用 |
| `LIFE-12` | `OPS-01` | Python 停止或 MQ 中断 | Java 保持撤权，任务可恢复 |
| `LIFE-13` | `OPS-02` | 两库和对象备份恢复 | 恢复后核验资源、授权和索引状态 |
| `LIFE-14` | 生命周期策略 | 到期扫描重复执行 | 不重复创建破坏性清理任务 |
| `LIFE-15` | 生命周期策略 | 资源到期但仍有有效运行依赖 | 按明确规则阻止错误清理 |
| `LIFE-16` | 审计 | 人工重试清理 | 操作人、原因和结果可追溯 |

> **说明：`LIFE-01`～`LIFE-16` 是本 PRD 建议的细化测试用例编号，不代表它们已经登记在当前仓库测试矩阵中。**

---

## 15. 与其他 PRD 的职责边界

| 关联 PRD | 关联内容 | 本 PRD 的边界 |
|---|---|---|
| PRD-01 平台基础与核心能力 | 多租户、资源基础管理 | 本 PRD 定义数据生命周期 |
| PRD-04 知识库与文档管理 | KB、Document、DocumentVersion | **本 PRD 定义删除、保留和清理闭环** |
| PRD-05 RAG 检索与问答 | Generation、Chunk、Embedding、Context | **本 PRD 定义检索数据的删除及撤权要求** |
| PRD-06 Agent 管理与运行 | Agent 执行与上下文 | 本 PRD 定义执行数据保留边界 |
| PRD-08 Workflow 编排与运行 | Workflow 执行及恢复 | 本 PRD 定义执行数据生命周期约束 |
| PRD-09 Conversation 会话管理 | 会话所有权、消息、记忆 | **本 PRD 定义会话删除及关联清理** |
| PRD-10 Task 管理与异步执行 | Run、Attempt、Checkpoint、Event | **本 PRD 定义运行数据保留和删除协作** |
| PRD-11 评估与 AI 质量管理 | Evaluation 结果和执行事实 | 本 PRD 定义评估数据保留边界 |
| PRD-12 运营、监控与审计 | 监控、告警、审计 | 本 PRD **提供生命周期事件和异常事实** |
| PRD-13 安全与权限治理 | ACL、撤权、数据保护 | **本 PRD 负责具体生命周期操作流程** |
| PRD-15 配置、版本发布与环境管理 | 配置版本和发布生命周期 | 本 PRD **不重新定义通用配置发布流程** |
| PRD-16 Usage 计量与费用管理 | Usage Ledger、账单和费用 | **本 PRD 定义其保留与删除边界，不改变唯一账本职责** |
| **`02-系统架构/ADR/ADR-203`（`CONFIRMED`）** | **双库隔离约束（TR-018）** | **删除命令与 ACK 通过 Outbox/MQ 跨库协作，禁止跨库读取对方数据库修复删除状态（§3.4、§5.9 的直接依据）** | ✅ **2026-12-14 补引** |

---

## 16. 需求来源与依据

### 16.1 总 PRD V2.0-DUAL

- Java 管理 KB/document metadata、ACL、**原始对象生命周期**和 active 版本指针。
- Python 负责文档解析、切片、Embedding、Generation。
- **删除先 Java 撤权，Python 异步清理后 ACK。**
- **Java 维护最终管理状态。**
- Java 管理 Conversation 私有所有权、删除和保留。
- Python 存储消息、上下文、摘要和 Memory。
- **长期 Memory 按用户和租户隔离，并支持真实删除。**
- Task 支持 Python 租约和检查点，Java 管理取消及恢复意图。

### 16.2 Java-Python 职责边界

- Java 管理 KB/Document 元数据、ACL、对象归属、生命周期与版本指针。
- Python 负责文档处理、索引和检索。
- Java 管理 Conversation 所有权、可读范围、删除及保留政策。
- Python 负责消息、上下文、摘要、长期记忆策略和清理执行。
- **删除命令通过 Java → MQ → Python。**
- **删除 ACK 通过 Python → MQ → Java。**
- **`DELETING` 立即阻止授权和检索可见集合。**
- **Java 收到 ACK 后才最终标记 `DELETED`。**
- 清理失败保留待办。
- **generation 和授权前置白名单阻止旧数据继续访问。**

### 16.3 数据字典（✅ 已核实）

| 依据 | 数据字典原文 |
|---|---|
| `ai_knowledge_base` | 含 active generation 关联 |
| **`ai_document`（L34）** | `kb_id/name/active_version_id/status/deleted_at` — **「ref ai_knowledge_base；删除先撤权」** |
| `ai_document_version` | 关联原始对象 |
| `document_chunk` / `embedding_record` | 存储执行侧知识产物 |
| `engine_message` | 保存会话消息 |
| `memory_record` | 保存记忆及过期信息 |
| **数据字典 L85** | **「Java 文档 DELETING 立即撤授权；Python 以幂等命令删 chunk/embedding/对象产物/Context 引用并 ACK，Java 才最终 DELETED。权限数据投影仅用于加速，执行/输出前 Java 复查 epoch；**删除漏项通过 manifest/Outbox 对账修复**」 |

> **L85 是本篇最强的一致性证据**——它把「撤权→幂等清理→ACK→最终 DELETED→manifest 对账」整条链路写在了数据字典里，与 PRD-17 §3.2 完全同构。

### 16.4 API 契约（✅ 已核实）

- 契约 L29：Document 删除返回异步任务；进入 `DELETING` 后立即撤权；**完成删除需要 Python ACK**。
- 契约 L39：Conversation 删除需要撤访问并清理正文和 Memory。
- 契约 L60：reconciliation 支持补齐 **event、usage 和删除 ACK** 等事实。
- 契约 L105：命令含 `DeleteDocument`，事实含 `DocumentDeleted`。

### 16.5 测试验收矩阵（✅ 已核实）

`DOC-03` / `MEM-01` / `OPS-01` / `OPS-02` / `EVT-02` — 原文见 §14。

---

## 17. 待确认事项

| 编号 | 待确认事项 | 需要确认的内容 |
|---|---|---|
| `LIFE-OPEN-01` | 各类数据保留期限 | Message、Memory、Trace、Run、Checkpoint、Usage、审计记录的期限 |
| `LIFE-OPEN-02` | 保留策略粒度 | 平台级、租户级、用户级及资源级策略优先级 |
| `LIFE-OPEN-03` | 策略变更影响 | 新策略是否影响已经到期或已进入 `DELETING` 的资源 |
| `LIFE-OPEN-04` | **Knowledge Base 删除规则** | **删除 KB 时是否递归删除所有 Document 及 Generation** |
| `LIFE-OPEN-05` | Document 版本清理 | 删除单个版本与删除整个 Document 的范围差异 |
| `LIFE-OPEN-06` | Generation 垃圾回收 | 非活动 Generation 的引用检查和清理时机 |
| `LIFE-OPEN-07` | Conversation 与 Memory 关系 | 是否允许独立删除 Memory，以及关联会话的处理规则 |
| `LIFE-OPEN-08` | Run 执行中删除 | 执行中、审批等待、恢复等待的 Run 如何处理 |
| `LIFE-OPEN-09` | Trace 清理边界 | 原始 Trace、Context 引用、脱敏审计元数据的保留边界 |
| `LIFE-OPEN-10` | Usage 与账单保留 | 正式账本、原始事实、补报记录和账单原始文件的保留期限 |
| `LIFE-OPEN-11` | 对象存储清理 | 原始对象与派生对象的清理责任及 ACK 粒度 |
| `LIFE-OPEN-12` | 删除命令重试策略 | 重试间隔、最大次数、人工处理条件 |
| `LIFE-OPEN-13` | 清理完成判定 | 不同资源类型必须核验的清理项目清单 |
| `LIFE-OPEN-14` | **备份中的删除数据** | **备份恢复后如何重新应用已完成删除的状态** |
| `LIFE-OPEN-15` | 归档能力 | 哪些数据允许归档，归档后是否允许恢复读取 |

### 17.1 特别需要冻结的三个问题（本篇最高优先级）

#### 问题一：删除 KB 是否递归删除 Document？

> 需要明确 KB、Document、DocumentVersion、Generation 的**级联关系**。**不能简单假定删除 KB 就能安全地级联删除所有对象。**

#### 问题二：删除 Run 是否删除 Usage Ledger？

> **建议保持 PRD-16 的唯一账本和历史追溯原则。** 删除运行执行数据**不应自动删除**正式 Usage Ledger。两者需要**独立生命周期策略**。

#### 问题三：备份恢复如何处理已经删除的数据？

> 如果备份恢复后重新出现已删除的 Document、Memory 或旧向量，**就可能绕过原来的撤权和删除结果**。恢复流程**必须重新核验 Java 权限状态、删除记录、Generation 和 Checkpoint 版本**，不能直接开放恢复后的数据。

---

## 18. 完成条件

1. 与总 PRD V2.0-DUAL 的 Document、Conversation、Memory 生命周期要求逐项核对。
2. **与 TR-023 原始需求逐字段核对。**
3. 与 PRD-04 的 Document 删除及版本管理边界完成核对。
4. 与 PRD-09 的 Conversation 和 Memory 删除边界完成核对。
5. 与 PRD-10 的 Run、Checkpoint、Event 生命周期完成核对。
6. **与 PRD-16 的 Usage Ledger 和账单保留边界完成核对。**
7. 与 Java-Python 职责边界核对。
8. 与数据字典核对实体归属及关联关系。
9. 与 API 契约核对删除命令、ACK 和 reconciliation。
10. 与 `DOC-03`、`MEM-01`、`OPS-01`、`OPS-02` 测试项核对。
11. 明确保留策略和删除完成判定的待确认事项。
12. **不存在删除期间仍可检索、跨库直接访问、ACK 丢失导致错误完成等设计冲突。**

---

## 19. 与既有技术文档的核对（2026-12-14 建档时）

### 19.1 ✅ 五处来源全部逐字核实

| 来源 | 原文摘要 | 结果 |
|---|---|---|
| **追踪矩阵 L91（TR-023）** | 「删除、撤权、对象/向量/记忆清理与 ACK \| PRD §7、§8、§12 \| … \| `ai_document.deleted_at`；`document_chunk`、`embedding_record`、`memory_record` \| API：DELETE documents/conversations；`DocumentDeleted` 事件 \| M4.1; M4.x」 | ✅ **TR-023 原文已给出全部关键表与接口** |
| 契约 L29 | 「202任务，**DELETING 立即撤权，完成需 Python ACK**」 | ✅ |
| 契约 L39 | 「**撤访问 + Python 正文/记忆清理 ACK**」 | ✅ |
| 契约 L105 | 命令 `DeleteDocument`；事实 `DocumentDeleted` | ✅ |
| 契约 L60 | reconciliation 返回「event/usage/**删除 ACK**」 | ✅ |

**测试项 5 处**：`DOC-03` / `MEM-01` / `OPS-01` / `OPS-02` / `EVT-02` — 全部核实，原文见 §14。

### 19.2 ⭐ 最强一致性证据：数据字典 L85

数据字典 L85 原文：

> 「Java 文档 **DELETING 立即撤授权**；Python 以**幂等命令**删 chunk/embedding/对象产物/Context 引用并 **ACK**，Java 才**最终 DELETED**。权限数据投影仅用于加速，执行/输出前 Java 复查 epoch；**删除漏项通过 manifest/Outbox 对账修复**。」

**这一句话覆盖了 PRD-17 §3.2 的全部 8 个步骤**，且额外给出了两条 PRD-17 未明说的约束：

1. **「权限数据投影仅用于加速，执行/输出前 Java 复查 epoch」** — 这与 PRD-13 的权限投影机制呼应，说明**撤权后仍有二次复查**。
2. **「删除漏项通过 manifest/Outbox 对账修复」** — 明确了 `manifest` 是漏项检测的载体，对应 §7.1 的 `CleanupManifest`。

### 19.3 ⚠️ 生命周期状态机未登记（新发现）

`SPEC-STATE-001` 现有 18 项状态机中，**没有「资源生命周期」这一项**。

**已有部分覆盖**：

| 现有状态机 | 覆盖范围 | 与本篇的关系 |
|---|---|---|
| #10 Conversation（4 态） | PRD-09 §10.1 | 会话自身状态 |
| #11 Generation（9 态） | PRD-04 §9.4 | **含 `DELETING`/`DELETED`**（PRD-04 L224-225 已核实） |

**PRD-17 §4.2 的 6 态**（`ACTIVE`/`EXPIRED`/`DELETING`/`DELETE_FAILED`/`DELETED`/`ARCHIVED`）是**跨资源的逻辑模型**，而 PRD-04 的 Generation 9 态是**具体资源的状态机**。

> **两者不是同一个东西**：§4.2 明确说「具体实体可以使用自身状态枚举，**不要求所有表采用完全相同的字段**」。
>
> **但有一个真实风险**：`DELETING` / `DELETED` 在两个层次都出现，如果 DB 设计时既建 `ResourceLifecycleRecord.lifecycle_status` 又在 `ai_document.status` 存一份，就会产生**双状态真源**——§7.2 已明确警告这一点（「不能重复维护两个互相冲突的状态真源」）。

已登记 `DEP-PRD-086`（判定：**不新增第 19 个状态机**，但须在 DB 设计时明确「生命周期状态存哪一份」）。

### 19.4 ⚠️ 数据表覆盖情况

| PRD-17 实体 | 数据字典 |
|---|---|
| `ai_document.deleted_at` + `status` | ✅ L34（**含 `deleted_at` 与「删除先撤权」注释**） |
| `document_chunk` / `embedding_record` / `memory_record` | ✅ 均存在 |
| `engine_message` | ✅ 存在 |
| `ai_knowledge_base`（active generation） | ✅ 存在 |
| `engine_outbox` / `platform_outbox` | ✅ 存在（删除命令载体） |
| **RetentionPolicy** | ❌ 无表 |
| **ResourceLifecycleRecord** | ❌ 无表（且需决定是否复用各资源 `status`） |
| **DeletionCommandRecord** | ⚠️ 可由 `platform_outbox` 部分承载，但**无独立 `command_status`/`retry_count`/`deletion_scope` 字段** |
| **DeletionAckRecord** | ❌ 无表（ACK 到达后如何持久化未定） |
| **CleanupManifest** | ❌ 无表 |
| **LifecycleAuditRecord** | ✅ 可复用 `ai_audit_log` |
| **LifecycleReconciliationRecord** | ❌ 无表 |

**核心删除载体（Outbox）存在，但生命周期管理的 6 类对象无表**。已登记 `DEP-PRD-087`。

### 19.5 ⚠️ 生命周期域动作缺口

扫描 `AUTH-SPEC-001`：

| 关键词 | 命中 |
|---|---|
| `retention` | ✅ 有 `retention:manage`（此前 PRD-12 轮已补，**CRITICAL**） |
| `lifecycle` | **0** |
| `deletion` / `delete` | 部分（各资源的 `document:delete` 等） |
| `cleanup` | **0** |
| `reconcile` | **0** |

**关键判断**：**`document:delete` / `conversation:delete` 这类具体资源删除动作应已存在**（PRD-04/09 已覆盖）。真正缺的是**跨资源的治理动作**：

| Action Code | 说明 | 风险 |
|---|---|---|
| `retention:manage` | 管理保留策略 | ✅ **已存在，CRITICAL** |
| `lifecycle:view` | 查看生命周期状态与删除任务 | LOW |
| `lifecycle:retry` | **受控重试清理任务** | **HIGH**（FR-17-017 要求，误重试可能产生破坏性副作用） |
| `lifecycle:reconcile` | 触发对账 | MEDIUM |
| `deletion:force_complete` | 人工强制标记完成 | **CRITICAL**（**建议不提供**——违反 FR-17-007/008「不允许用重试上限替代删除完成」） |

> **特别注意**：**不应提供 `deletion:force`**。PRD-17 §5.8 第 8 条明确「**不允许用『重试次数达到上限』替代删除完成**」，若提供强制完成动作，等于打开后门。

已登记 `DEP-PRD-088`。

### 19.6 本文件未覆盖、属其他域的内容

| 内容 | 归属 |
|---|---|
| 具体保留天数 | `LIFE-OPEN-01` |
| KB 递归删除规则 | `LIFE-OPEN-04` |
| 备份恢复流程 | 部署运维 + `LIFE-OPEN-14` |
| 归档能力 | `LIFE-OPEN-15` |
| 告警阈值 | PRD-12 |
| 计费账本保留 | PRD-16 + `LIFE-OPEN-10` |

---

## 20. 修订历史

| 版本 | 日期 | 修订内容 | 状态 |
|---|---|---|---|
| V1.0-DRAFT | 2026-12-14 | 初始版本；**17 条功能需求**（`FR-17-001`~`017`）、5 条治理原则、4 条核心流程、8 类逻辑实体、15 项待决策、4 组验收、16 条 `LIFE-*` 子用例；**TR-023 逐字段核实**（追踪矩阵 L91）、契约 4 处（L29/L39/L60/L105）、测试矩阵 5 项（`DOC-03`/`MEM-01`/`OPS-01`/`OPS-02`/`EVT-02`）；新增 §19 核对（**数据字典 L85 为最强一致性证据；发现生命周期状态双真源风险、6 类治理对象无表、治理动作缺 3 个且不应提供 `deletion:force`**） | DRAFT |

---

**当前状态：V1.0-DRAFT。**

本文件是产品需求草案，**不代表删除链路、保留策略、对象清理或数据库清理功能已经实现**，也**不代表 `DOC-03`、`MEM-01`、`OPS-01`、`OPS-02` 已通过全栈验收**。

---

## 附录：四个容易造成真实数据事故的边界（承接原稿）

### ① 删除范围是否闭合

Document 删除是否覆盖 **所有** DocumentVersion、Generation、Chunk、Embedding、原始对象和派生产物。

> **「所有」是关键词**。漏掉任一类，就会出现「删除后仍能被召回」的事故。§5.6 列了 7 项清理范围，但 `LIFE-OPEN-13` 承认「不同资源类型必须核验的清理项目清单」**尚未冻结**。

### ② 删除完成条件是否可验证

**ACK 不能只表示「命令已执行」**，必须能证明**约定清理范围**已经处理完毕。

> §7.4 的 `manifest_hash`（清理范围摘要）正是为此设计——它让 Java 能核验「Python 声称清理的范围」与「Java 期望清理的范围」是否一致。

### ③ 执行数据与账本是否分离

**删除 Run 不应自动删除 PRD-16 的正式 Usage Ledger。**

> §5.14 规则 4 + §17.1 问题二已明确。这条如果做错，会造成**财务数据永久丢失**且无法追溯。

### ④ 备份恢复是否尊重删除结果

**恢复旧备份后，不能让已经撤权或删除的资源重新可访问。**

> §17.1 问题三。这是最隐蔽的事故路径——备份本身是对的，但**恢复动作绕过了删除状态**。