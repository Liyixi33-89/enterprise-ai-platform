# CONTRACT-009《Usage 计量、Token 消耗与成本归集契约》

**文档编号**：CONTRACT-009  
**文档名称**：Usage 计量、Token 消耗与成本归集契约  
**版本**：V1.0-DRAFT  
**所属项目**：Enterprise AI Agent / RAG Platform  
**所属阶段**：07-接口与事件契约  
**适用服务**：React、Java Platform、Python AI Engine  
**文档状态**：V1.0-DRAFT  
**规范级别**：跨服务计量、成本与消费核算契约

---

## 1. 文档目标

### 1.1 建设目标

统一平台对模型调用、Embedding、Rerank、Agent、Workflow、Tool 和其他 AI 执行资源的 Usage 计量与成本归集规则。

重点解决：

1. 哪个服务负责记录实际资源消耗。
2. Token、请求次数、执行时长等计量单位如何统一。
3. 模型供应商返回的 Usage 如何转换为平台标准 Usage。
4. 流式调用、失败调用、重试和缓存命中如何计量。
5. 同一模型调用如何避免重复计入 Usage。
6. 模型价格发生变化后，历史成本如何保持可追溯。
7. Provider 成本、平台内部成本和租户消费金额如何区分。
8. Usage 事实丢失、重复投递和延迟补报如何处理。
9. Usage 未知、部分未知和结果不确定时如何记账。
10. 如何支持租户预算、成本分析、计费和审计。

### 1.2 核心原则

本契约确定：

- Python AI Engine 是执行 Usage 原始事实的生产方。
- Java Platform 是唯一 Usage 账本的管理方。
- Python 不维护平台最终计费账本。
- Java 不根据 Run 状态推测 Token 消耗。
- 每次真实模型调用必须有独立调用标识。
- 同一调用的重试 Attempt 必须可以区分。
- Usage 未知使用 NULL 或明确的 UNKNOWN 状态，不得以 0 代替。
- 计量事实、成本计算和租户收费必须分层。
- 历史计价必须绑定价格快照，不随当前价格变化。
- 消息重复投递不得产生重复账目。

### 1.3 非目标

本契约不负责：

- 定义完整模型供应商配置结构。
- 定义 Provider Adapter 的具体实现。
- 定义模型路由和负载均衡算法。
- 定义租户套餐与合同管理的完整业务模型。
- 定义支付渠道和发票系统。
- 定义完整预算审批工作流。
- 定义数据库最终 DDL。
- 定义各 Provider 所有私有 Usage 字段。

相关内容分别由模型配置、Adapter、数据库和计费业务文档负责。

---

## 2. Usage 领域对象

### 2.1 核心对象

| 对象 | 定义 | 主要责任方 |
|---|---|---|
| Usage Event | 一次资源消耗的原始事实事件 | Python |
| Usage Record | Java 唯一账本中的标准化计量记录 | Java |
| Usage Dimension | Usage 的计量维度 | 双方遵循统一契约 |
| Pricing Snapshot | 计价时使用的不可变价格快照 | Java |
| Cost Record | 根据 Usage 和价格计算的成本记录 | Java |
| Charge Record | 面向租户的消费金额记录 | Java |
| Usage Summary | 按租户、Run、模型等维度聚合的统计视图 | Java |
| Reconciliation Record | Usage 对账及补报记录 | Java |

### 2.2 数据流

```text
Provider / Model
       |
       v
Python AI Engine
       |
       +---- Provider Raw Usage
       |
       +---- Normalized Usage Event
       |
       v
engine_usage_event
       |
       v
Python Outbox
       |
       v
engine.platform.events
       |
       v
Java Inbox
       |
       v
Usage Validation / Deduplication
       |
       v
platform_db
       |
       +---- Unique Usage Ledger
       |
       +---- Pricing Snapshot
       |
       +---- Cost Calculation
       |
       +---- Tenant Charge
       |
       v
Usage Summary / Budget / Audit
       |
       v
React Management Workbench
```

### 2.3 职责边界

**Python AI Engine：**

- 识别实际发生的模型调用。
- 采集 Provider 返回的 Usage。
- 记录平台可可靠计算的 Usage。
- 保存调用标识和 Attempt。
- 标记 Usage 来源和可信程度。
- 记录模型调用失败及计量不确定性。
- 生成 Usage Event。
- 通过 Outbox 可靠发送 Usage 事实。

**Java Platform：**

- 验证 Usage 事件来源。
- 验证租户、Run 和 Execution 关联。
- 进行幂等去重。
- 标准化计量字段。
- 绑定价格快照。
- 计算成本。
- 根据租户合同计算消费金额。
- 维护唯一 Usage 账本。
- 提供预算、计费和审计查询。

---

## 3. Usage 计量范围

### 3.1 模型调用

至少覆盖：

| 类型 | 计量内容 |
|---|---|
| Chat Completion | Input Tokens、Output Tokens |
| Reasoning Model | Input、Output、Reasoning 等可获得维度 |
| Embedding | Input Tokens、请求次数 |
| Rerank | 输入文档数、Query 数、请求次数或 Provider 返回的计量值 |
| Image Generation | 图片数量、尺寸或 Provider 计费单位 |
| Audio Input | 音频时长、Token 或 Provider 计量单位 |
| Audio Output | 音频时长、Token 或 Provider 计量单位 |
| Video / Multimodal | Provider 支持的实际计量维度 |

具体维度由模型能力与 Provider Adapter 决定。

不得假设所有模型都返回相同的 Token 统计字段。

### 3.2 Agent 和 Workflow

Agent、Workflow 本身不是模型 Token 的直接计量来源。

其成本应通过内部调用和资源事实归集：

```text
Run
  |
  +-- Agent Execution
        |
        +-- Model Call A
        |
        +-- Tool Call B
        |
        +-- Model Call C
              |
              +-- Usage Event A
              +-- Usage Event C
```

一个 Run 可以关联多次模型调用。

每次模型调用分别产生 Usage 事实，最终按 Run、Task、Execution 和租户归集。

### 3.3 Tool 调用

Tool 调用是否产生费用取决于实际服务：

- 免费内部 Tool：可以只记录调用次数。
- 外部 SaaS Tool：可以记录请求次数或外部返回的费用事实。
- 数据库 Tool：可以记录执行次数、耗时和资源量。
- 按调用收费的外部 API：应保存可验证的计费单位。
- 有副作用的 Tool：计量事实应与业务副作用核验记录关联。

不能将所有 Tool 调用都折算为 Token。

### 3.4 平台基础设施成本

以下成本可以纳入平台内部成本核算，但不应与 Provider Token Usage 混为一谈：

- GPU 时间。
- CPU 时间。
- 内存使用。
- 对象存储空间。
- 网络流量。
- 向量数据库资源。
- 文档解析资源。
- 任务执行时长。

每种资源必须有独立计量单位和价格模型。

---

## 4. Usage 标准化模型

### 4.1 标准 Usage 字段

建议标准化字段：

| 字段 | 类型 | 说明 |
|---|---|---|
| usageEventId | string | Usage 事件唯一标识 |
| tenantId | string | 租户标识 |
| runId | string | Run 标识 |
| taskId | string/null | Task 标识 |
| executionId | string | Execution 标识 |
| callId | string | 逻辑调用标识 |
| attemptNo | integer | 调用尝试序号 |
| providerId | string | Provider 标识 |
| modelVersionId | string | 模型版本标识 |
| providerRequestId | string/null | Provider 请求标识 |
| usageSource | string | Usage 来源 |
| metricType | string | 计量类型 |
| inputTokens | integer/null | 输入 Token |
| outputTokens | integer/null | 输出 Token |
| cachedInputTokens | integer/null | 缓存输入 Token |
| reasoningTokens | integer/null | 推理 Token |
| requestCount | integer/null | 请求次数 |
| unitQuantity | decimal/null | 其他资源数量 |
| unitCode | string/null | 计量单位 |
| occurredAt | datetime | 实际发生时间 |
| reportedAt | datetime | 事实记录时间 |

以上字段是逻辑契约。

实际 Schema 应根据不同模型能力定义可选字段，不能为了统一而强行填充不存在的数据。

### 4.2 计量来源

建议使用以下来源：

| 标识 | 含义 | 可信度说明 |
|---|---|---|
| PROVIDER_RESPONSE | Provider 正式响应返回 | 优先采用 |
| PROVIDER_USAGE_API | Provider Usage 查询接口 | 需关联原调用 |
| ENGINE_CALCULATED | Python 根据实际输入计算 | 属于估算或平台计算 |
| PROVIDER_BILLING_EXPORT | Provider 账单或对账文件 | 用于财务对账 |
| MANUAL_ADJUSTMENT | 经授权的人工调整 | 必须保留审计 |

Usage 来源不能仅通过字段名称推断，必须明确记录。

### 4.3 Usage 可信度

建议分为：

| 状态 | 说明 |
|---|---|
| VERIFIED | 已获得可信 Usage 事实 |
| ESTIMATED | 通过平台算法估算 |
| PARTIAL | 仅部分计量维度可确定 |
| UNKNOWN | 无法确定实际用量 |
| RECONCILED | 已通过权威账单或对账结果核实 |

ESTIMATED 不能伪装成 VERIFIED。

PARTIAL 不能将缺失维度自动补为 0。

UNKNOWN 不能进入确定性成本统计并被误认为零成本。

### 4.4 NULL 与 0

必须严格区分：

- `0`：已确认该维度实际消耗为零。
- `NULL`：该维度未知或无法获得。
- `UNKNOWN`：整个计量结果无法确定。
- `PARTIAL`：部分维度确定，部分维度未知。

示例：

```json
{
  "inputTokens": 1200,
  "outputTokens": null,
  "cachedInputTokens": 200,
  "usageStatus": "PARTIAL"
}
```

不能把 `outputTokens` 改为 0。

---

## 5. Token 计量规则

### 5.1 Input Tokens

Input Tokens 表示一次模型调用实际计量的输入 Token。

通常包括：

- System Prompt。
- Developer Prompt。
- User Message。
- Conversation History。
- Tool Result。
- RAG Context。
- 模型调用时附加的其他输入内容。

具体计量边界由 Provider 的 Token 定义决定。

### 5.2 Output Tokens

Output Tokens 表示模型调用产生的输出 Token。

可能包含：

- 普通文本。
- 结构化输出。
- Tool Call 参数。
- 模型内部推理 Token（视 Provider 统计口径而定）。

平台必须遵守 Provider 的实际字段语义，不能自行将所有输出类型重复累加。

### 5.3 Cached Input Tokens

如果 Provider 提供缓存输入 Token，应单独记录。

需要区分：

- 总输入 Token。
- 缓存命中的输入 Token。
- 非缓存输入 Token。

只有当 Provider 对字段语义有明确说明时，才能计算：

```text
non_cached_input_tokens
    = input_tokens - cached_input_tokens
```

必须验证：

```text
0 <= cached_input_tokens <= input_tokens
```

如果 Provider 的缓存 Token 是额外统计项，而不是总输入的子集，则不得套用上述公式。

### 5.4 Reasoning Tokens

Reasoning Tokens 可能属于 Provider 对 Output Tokens 的细分统计。

如果 Provider 明确规定其包含在 Output Tokens 内：

```text
reasoning_tokens <= output_tokens
```

不能执行：

```text
total_tokens = input_tokens
             + output_tokens
             + reasoning_tokens
```

否则会重复计算。

平台必须保存 Provider 原始字段语义和标准化映射规则。

### 5.5 Total Tokens

如果 Provider 明确返回 Total Tokens：

- 优先保存 Provider 原始值。
- 标准化计算值需要标明计算规则。
- 必须验证各维度关系。
- 不得将不同统计口径直接相加。

建议区分：

- `providerTotalTokens`
- `normalizedInputTokens`
- `normalizedOutputTokens`
- `normalizedTotalTokens`

只有当输入和输出维度完整且统计口径一致时，才允许计算：

```text
normalizedTotalTokens
    = inputTokens + outputTokens
```

### 5.6 Token 估算

Provider 未返回 Usage 时，Python 可以按明确的 Tokenizer 和输入数据估算。

必须记录：

- tokenizer 名称。
- tokenizer 版本。
- 估算输入范围。
- 估算时间。
- 估算算法版本。
- 估算结果。
- `usageSource=ENGINE_CALCULATED`。
- `usageStatus=ESTIMATED`。

估算结果不能伪装为 Provider 实际计量结果。

---

## 6. 一次调用与 Attempt

### 6.1 callId

`callId` 标识一次逻辑模型调用。

例如 Agent 在同一个 Step 中发起一次模型请求，这个逻辑调用拥有一个稳定 callId。

### 6.2 attemptNo

`attemptNo` 标识该逻辑调用的实际尝试序号。

例如：

```text
callId = call-1001

Attempt 1 -> Provider Timeout
Attempt 2 -> Provider Success
```

必须分别保留两个 Attempt 的事实。

### 6.3 唯一约束

Usage 唯一性建议采用：

```text
UNIQUE (tenant_id, call_id, attempt_no)
```

该约束必须与 Java 唯一 Usage 账本保持一致。

不能只使用 runId 作为唯一键，因为一个 Run 可以发生多次模型调用。

不能只使用 providerRequestId，因为部分 Provider 不返回该标识，而且它可能不具备平台范围内的唯一性。

### 6.4 Retry 计量

每次真实发生的 Provider 调用都应单独计量。

例如：

| callId | attemptNo | 结果 | Input Tokens | Output Tokens |
|---|---:|---|---:|---:|
| call-1001 | 1 | Timeout，Usage 未知 | NULL | NULL |
| call-1001 | 2 | Success | 1000 | 300 |

不能因为第二次调用成功就删除第一次调用记录。

如果第一次调用实际已经产生 Provider 成本，但 Usage 尚未返回，应保留 UNKNOWN，后续允许补账。

### 6.5 应用层重试与网络重试

必须区分：

- Python 内部逻辑重试。
- Provider SDK 自动重试。
- HTTP 客户端自动重试。
- MQ 命令重投。

每一次真实发往 Provider 并可能产生费用的请求，都必须能被识别。

SDK 内部发生多次实际请求时，不得只生成一个虚假的 Attempt 记录。

---

## 7. 流式调用计量

### 7.1 基本原则

流式响应的中间 Token Delta 不一定等于 Provider 最终确认的 Usage。

不能简单地将前端收到的字符数或 Delta 数量当作最终 Token 消耗。

### 7.2 流式完成

当 Provider 在流结束时提供 Usage：

1. Python 收集最终 Usage。
2. 将最终 Usage 与原 callId、attemptNo 关联。
3. 持久化 Usage Event。
4. 通过 Outbox 发布。
5. Java 写入唯一账本。

### 7.3 流中断

如果流式响应中断：

- 不能假设没有产生费用。
- 不能直接将 Usage 记为 0。
- 如果已获得可信的部分 Usage，记录 PARTIAL。
- 如果没有任何可信 Usage，记录 UNKNOWN。
- 如果 Provider 支持查询原请求 Usage，进入后续对账。

### 7.4 增量事件

不建议将每个 Token Delta 都写入 Usage 账本。

可以在运行事件中记录必要的流式进度，但正式 Usage 记录应以调用级最终计量事实为主。

如果 Provider 明确提供增量计量能力，必须单独定义累计值与增量值语义，防止重复累计。

---

## 8. 缓存计量

### 8.1 Provider Prompt Cache

Provider Prompt Cache 属于模型调用内部的计量维度。

如果 Provider 返回缓存命中 Token，应按其价格规则独立计算。

### 8.2 平台语义缓存

平台可能在调用模型之前直接返回缓存结果。

这种情况：

- 不产生新的模型调用 Usage。
- 可以记录缓存命中次数。
- 可以记录缓存资源消耗。
- 不得伪造一条模型调用记录。
- 如业务需要，可将缓存命中与原始 Run 关联。

### 8.3 Embedding Cache

如果 Embedding 结果命中平台缓存：

- 不产生新的 Provider Embedding 调用。
- 不应重复计入 Provider Token 成本。
- 可以单独统计缓存命中和存储成本。

### 8.4 缓存价格

Provider 缓存 Token 可能使用不同价格。

必须由 Pricing Snapshot 明确其价格维度。

不能直接用普通 Input Token 单价计算缓存 Token。

---

## 9. Pricing Snapshot 契约

### 9.1 定义

Pricing Snapshot 是一次计价所依据的不可变价格快照。

价格快照由 Java Platform 管理。

它必须能够回答：

- 使用哪个 Provider。
- 使用哪个模型版本。
- 采用哪一个价格版本。
- 使用什么币种。
- 每种计量维度的单价是多少。
- 价格适用时间范围是什么。
- 本次计价采用什么舍入规则。

### 9.2 价格维度

建议支持：

| 价格维度 | 说明 |
|---|---|
| INPUT_TOKEN | 输入 Token |
| OUTPUT_TOKEN | 输出 Token |
| CACHED_INPUT_TOKEN | 缓存输入 Token |
| REASONING_TOKEN | 推理 Token，前提是独立计价 |
| EMBEDDING_TOKEN | Embedding Token |
| RERANK_REQUEST | Rerank 请求次数 |
| IMAGE_UNIT | 图片数量或图片单位 |
| AUDIO_UNIT | 音频单位 |
| REQUEST | 请求次数 |
| EXECUTION_SECOND | 执行秒数 |
| STORAGE_GB_HOUR | 存储资源 |
| NETWORK_GB | 网络流量 |

具体价格维度由 Provider 和模型能力定义。

### 9.3 价格快照字段

建议包括：

| 字段 | 说明 |
|---|---|
| pricingSnapshotId | 快照 ID |
| providerId | Provider |
| modelVersionId | 模型版本 |
| pricingVersion | 价格版本 |
| currency | 币种 |
| effectiveFrom | 生效时间 |
| effectiveTo | 失效时间 |
| pricingDimensions | 价格维度 |
| unitPrices | 单价 |
| roundingPolicy | 舍入规则 |
| snapshotHash | 快照 Hash |
| createdAt | 创建时间 |

### 9.4 不可变要求

- 已用于正式计价的 Pricing Snapshot 不得原地修改。
- 价格变化必须创建新版本。
- 历史 Usage 必须保留原价格快照引用。
- 历史成本不得因当前模型价格更新而自动变化。
- 修正历史成本必须产生可审计调整记录。

### 9.5 价格缺失

如果某个模型没有已确认的价格：

- 可以保存 Usage 事实。
- 不得伪造成本。
- Cost 状态应为 `PENDING_PRICING`。
- 不得将金额写为 0 并解释为免费。
- 价格补齐后可以执行补充计价。

---

## 10. 成本与消费金额

### 10.1 三种金额

必须区分：

**Provider Cost：**

平台向 Provider 或资源供应商承担的成本。

**Platform Cost：**

平台自身资源成本，可以包含 Provider Cost 和基础设施成本。

**Tenant Charge：**

平台依据租户套餐、合同、折扣和计费规则向租户归集的消费金额。

三者不能混用。

### 10.2 Provider Cost 计算

对于按 Token 计价的模型：

```text
provider_cost
    = input_tokens_cost
    + output_tokens_cost
    + cached_input_tokens_cost
    + other_usage_cost
```

每个维度必须根据对应价格快照计算。

例如：

```text
input_tokens_cost
    = input_tokens / input_price_unit
      * input_unit_price
```

其中 `input_price_unit` 可以是每百万 Token 或每千 Token，必须由价格快照明确。

不得在计算时默认所有 Provider 使用相同计价单位。

### 10.3 Tenant Charge 计算

租户消费金额可以基于：

- Provider Cost 加成。
- 平台内部定价。
- 租户套餐。
- 固定请求价格。
- Token 阶梯价格。
- 月度资源包。
- 合同折扣。
- 预算和超额规则。

建议抽象为独立计费策略。

不能直接将 Provider Cost 等同于 Tenant Charge。

### 10.4 金额精度

金额必须使用 Decimal 语义。

数据库金额字段遵循项目数据字典约定：

- `NUMERIC(20,8)`。
- 金额必须带 currency。
- API 使用 Decimal 字符串。
- 禁止使用二进制浮点数作为最终金额计算依据。

### 10.5 舍入

舍入必须由价格或计费策略明确。

建议：

- 中间计算保留足够精度。
- 在规定的计价边界统一舍入。
- 不允许每个 Token 先舍入再累计。
- 历史记录保存舍入规则版本。
- 调整金额必须保留原始金额与调整金额。

---

## 11. UNKNOWN 与补账

### 11.1 UNKNOWN 定义

UNKNOWN 表示平台不能确认某次实际调用的完整计量事实。

常见场景：

- Provider 已收到请求，但客户端超时。
- 流式连接中断。
- Provider 返回不完整响应。
- Worker 在接收响应后、持久化 Usage 前宕机。
- SDK 重试导致实际请求次数不明确。
- Provider 账单尚未生成。

### 11.2 UNKNOWN 处理

UNKNOWN 必须保留：

- callId。
- attemptNo。
- providerId。
- modelVersionId。
- providerRequestId（如有）。
- executionId。
- 请求时间。
- 已知计量维度。
- 未知维度。
- 原因。
- 后续核验状态。

UNKNOWN 不能直接转换成 0。

### 11.3 补账

后续获得可信 Usage 时：

1. 根据原 callId、attemptNo 定位原记录。
2. 验证 Provider Request ID（如有）。
3. 验证租户、模型和时间关联。
4. 保存补报来源。
5. 更新允许修正的计量状态，或追加正式修正记录。
6. 重新计算成本。
7. 记录原始值、修正值和修正原因。
8. 产生审计事件。

补账不得创建一条无法与原调用关联的新记录，导致重复计费。

### 11.4 不可覆盖原则

已确认的原始 Usage 事实应保留来源和历史版本。

如果发现原始 Usage 错误：

- 保留原始值。
- 追加更正事实。
- 保存更正依据。
- 记录更正时间和操作者。
- 重新计算账目。
- 不允许静默覆盖历史账目。

### 11.5 UNKNOWN 与自动重试

如果一次外部调用的副作用或计量结果未知：

- 不得仅因为客户端超时就假定调用失败。
- 不得无条件重复产生新的外部调用。
- 应优先使用 Provider Request ID 或外部业务键核验。
- 无法核验时保留 UNKNOWN，并交由明确的恢复策略处理。

---

## 12. Java 唯一 Usage 账本

### 12.1 所有权

Java Platform 是唯一 Usage Ledger 所有者。

账本必须能够追溯：

- 租户。
- Run。
- Task。
- Execution。
- 模型调用。
- Attempt。
- Provider。
- 模型版本。
- 计量来源。
- 价格快照。
- 成本金额。
- 币种。
- 计量状态。
- 补账记录。

### 12.2 账本唯一性

建议唯一键：

```text
UNIQUE (tenant_id, call_id, attempt_no)
```

如果未来一个调用需要拆分多个独立计量项目，应通过明确的明细维度扩展唯一性模型，而不是重复插入同一调用记录。

### 12.3 账本不可重复入账

Java 消费 Usage Event：

1. 验证生产方。
2. 验证 Schema。
3. 验证 tenantId。
4. 验证 Run/Execution 关联。
5. 验证 callId 和 attemptNo。
6. 验证 Usage 字段范围。
7. 检查账本唯一键。
8. 绑定价格快照。
9. 计算成本（条件满足时）。
10. 事务写入账本和消费记录。

重复事件必须幂等处理。

### 12.4 账本与事件去重

Usage Event 的 eventId 和 Usage Ledger 的业务唯一键解决不同问题：

- eventId：识别同一条事件是否重复投递。
- tenantId + callId + attemptNo：识别同一调用 Attempt 是否重复入账。

两种去重必须同时存在。

---

## 13. Python Usage Event 契约

### 13.1 事件类型

建议统一事件：

`UsageMeasured`

如果 Usage 事实需要后续更正，可以增加：

- `UsageCorrected`
- `UsageReconciled`
- `UsageUnavailable`

具体事件名称和 Schema Version 必须登记在事件契约清单。

### 13.2 UsageMeasured 示例

以下 JSON 为逻辑示例，不代表最终 JSON Schema：

```json
{
  "schemaVersion": "1.0",
  "eventId": "evt-usage-1001",
  "eventType": "UsageMeasured",
  "producer": "python-ai-engine",
  "tenantId": "10001",
  "runId": "20001",
  "taskId": "30001",
  "executionId": "40001",
  "manifestHash": "sha256:example",
  "usage": {
    "callId": "call-1001",
    "attemptNo": 1,
    "providerId": "provider-01",
    "modelVersionId": "model-version-01",
    "providerRequestId": "provider-request-01",
    "usageSource": "PROVIDER_RESPONSE",
    "usageStatus": "VERIFIED",
    "metricType": "CHAT_COMPLETION",
    "inputTokens": 1200,
    "outputTokens": 300,
    "cachedInputTokens": 200,
    "reasoningTokens": null,
    "occurredAt": "2026-12-15T08:00:00Z"
  }
}
```

### 13.3 事件约束

- 不得包含 Provider Key。
- 不得包含长期用户 Token。
- 不得包含完整 Prompt。
- 不得包含完整模型响应正文。
- 不得包含不必要的敏感用户输入。
- 必须包含稳定的调用关联 ID。
- 必须标记计量来源。
- 必须标记计量可信度。
- 必须能够关联 Manifest Hash。
- 必须遵守公共 Event Envelope。

### 13.4 事件发布时间

Python 应在 Usage 事实持久化成功后发布事件。

Usage 事实与 Outbox 事件应通过同一数据库事务或等效可靠机制保证一致性。

不能先发布消息，再尝试异步保存 Usage 事实。

---

## 14. 价格版本与计价时间

### 14.1 价格适用规则

必须明确区分：

- Usage 实际发生时间。
- Usage 到达 Java 的时间。
- 价格版本生效时间。
- 计价执行时间。

不能使用 Java 收到事件的时间直接推断实际调用使用的价格。

### 14.2 价格绑定

建议根据以下规则确定价格：

1. 以调用时已确定的模型版本和计价策略为依据。
2. 价格快照必须有明确的生效时间。
3. Usage 事实必须保存实际发生时间。
4. 价格选择结果必须持久化。
5. 后续价格更新不能自动修改已绑定快照。

### 14.3 迟到事件

如果 Usage Event 延迟到达：

- 仍按实际发生时间和既定价格策略处理。
- 不应直接使用当前最新价格。
- 无法确认历史价格时进入 `PENDING_PRICING`。
- 必须保留事件迟到信息。
- 补充计价后记录计价时间和价格依据。

### 14.4 价格策略版本

除了 Provider 价格，还可能存在：

- 租户合同版本。
- 套餐版本。
- 折扣策略版本。
- 加价策略版本。
- 免费额度策略版本。

正式 Tenant Charge 必须能追溯实际使用的计费策略版本。

---

## 15. 多币种处理

### 15.1 币种

每条金额记录必须明确 currency。

不得仅保存一个无币种的金额数字。

### 15.2 Provider Cost

Provider Cost 应保留 Provider 实际计价币种。

如果 Provider 提供美元账单，不能仅因为租户使用人民币就直接改写为人民币金额。

### 15.3 汇率

如果需要跨币种归集：

- 保存原币种金额。
- 保存目标币种。
- 保存汇率。
- 保存汇率来源。
- 保存汇率生效时间。
- 保存汇率版本。
- 保存换算金额。

历史换算不能随实时汇率变化自动重算。

### 15.4 汇总

不同币种的金额不能直接求和。

Usage Summary 必须：

- 按币种分组；或
- 按明确的换算规则转换到统一币种。

---

## 16. Usage Summary 与预算

### 16.1 汇总维度

建议支持：

- tenantId。
- userId。
- runId。
- taskId。
- executionId。
- providerId。
- modelVersionId。
- Agent Version。
- Workflow Version。
- 时间区间。
- Usage 类型。
- 计量状态。
- currency。

### 16.2 汇总指标

建议提供：

| 指标 | 说明 |
|---|---|
| totalCalls | 调用次数 |
| successfulCalls | 成功调用次数 |
| failedCalls | 失败调用次数 |
| unknownCalls | UNKNOWN 调用次数 |
| inputTokens | 输入 Token |
| outputTokens | 输出 Token |
| cachedInputTokens | 缓存输入 Token |
| estimatedTokens | 估算 Token |
| providerCost | Provider 成本 |
| tenantCharge | 租户消费金额 |
| pendingPricingCount | 待计价数量 |
| unreconciledCount | 未对账数量 |

未知值不得作为 0 计入已确认用量汇总。

汇总接口应明确返回未知和待处理数量。

### 16.3 预算检查

预算检查必须区分：

- 已确认消费。
- 已预留预算。
- 估算消费。
- 未知消费。
- 待结算金额。

UNKNOWN 不代表可以忽略预算风险。

如果预算控制需要预留额度，应由 Java 根据调用前策略执行，而不是等待 Usage Event 到达后再控制。

### 16.4 预算超限

当预算接近或达到限制时：

- Java 负责预算判断。
- Java 根据权限和策略决定是否拒绝新 Run。
- Python 在执行边界执行动态授权检查。
- 已开始执行的调用不能仅通过修改预算显示值假装停止。
- 对已产生外部成本的调用必须保留 Usage 事实。

---

## 17. Usage 更正与财务对账

### 17.1 对账来源

可使用：

- Provider Usage API。
- Provider 账单导出。
- Provider 月度账单。
- 平台内部调用记录。
- 人工授权调整。

### 17.2 对账匹配

优先依据：

1. Provider Request ID。
2. 平台 callId 与 Provider Request ID 映射。
3. Provider、模型、发生时间和租户范围。
4. 其他经过验证的供应商对账字段。

仅凭 Token 数量和日期相同不能认定为同一调用。

### 17.3 对账差异

建议分类：

| 差异 | 说明 |
|---|---|
| MISSING_PROVIDER_USAGE | 平台有调用，Provider 账单无记录 |
| MISSING_PLATFORM_USAGE | Provider 有费用，平台无 Usage |
| TOKEN_MISMATCH | Token 数量不一致 |
| PRICE_MISMATCH | 价格不一致 |
| CURRENCY_MISMATCH | 币种不一致 |
| DUPLICATE_PROVIDER_CHARGE | Provider 账单重复 |
| UNKNOWN_CALL | 无法匹配调用 |
| LATE_USAGE | 延迟出现的 Usage |

### 17.4 人工调整

人工调整必须：

- 具备专门权限。
- 填写调整原因。
- 关联原始账目。
- 保存调整前后金额。
- 保存操作人。
- 保存审批记录（如策略要求）。
- 生成审计记录。
- 不删除原始 Usage。

---

## 18. 数据库映射

本节为逻辑映射，最终表结构以 DB-008、DB-009 和数据库统一设计为准。

### 18.1 Java Platform

现有数据字典已定义：

`ai_usage_record`

其核心字段包括：

- run_id
- call_id
- attempt_no
- model_version_id
- usage_source
- tokens
- pricing_snapshot
- amount
- currency

并要求：

- 按 tenant、call、attempt 建立唯一约束。
- 由 Java 维护唯一账本。
- 支持补账。
- 支持 UNKNOWN。

后续字段扩展必须保持与该既有设计一致。

建议进一步明确逻辑信息：

| 逻辑信息 | 说明 |
|---|---|
| usage_status | VERIFIED / ESTIMATED / PARTIAL / UNKNOWN / RECONCILED |
| execution_id | 关联 Python Execution |
| provider_id | Provider |
| provider_request_id | Provider 请求标识 |
| pricing_snapshot_id | 价格快照 |
| cost_status | 计价状态 |
| correction_ref | 更正记录关联 |
| occurred_at | 实际发生时间 |
| reported_at | 上报时间 |

以上是字段完善建议，不代表当前数据库已经包含这些字段。

### 18.2 Python AI Engine

现有数据字典已定义：

`engine_usage_event`

其核心字段包括：

- execution_id
- call_id
- attempt
- provider_request_id
- usage_source
- input_tokens
- output_tokens
- price_version

该表保存执行计量事实，不是第二个计费账本。

### 18.3 数据库边界

必须遵守：

1. `platform_db` 由 Java 访问。
2. `ai_engine_db` 由 Python 访问。
3. Python 不写入 `ai_usage_record`。
4. Java 不直接读取 `engine_usage_event`。
5. 跨服务通过 Outbox/Inbox、API 和事件传输。
6. 两边使用相同的 callId、attemptNo 关联计量事实。
7. Java 账本唯一性必须通过数据库约束保障。
8. Redis 不能成为 Usage 唯一事实存储。

---

## 19. API 与查询契约

### 19.1 Java Public API

建议提供：

| 操作 | API | 说明 |
|---|---|---|
| 查询 Usage 汇总 | GET /api/v1/usage/summary | 租户 Usage 汇总 |
| 查询 Usage 记录 | GET /api/v1/usage/records | 分页查询账本 |
| 查询 Run Usage | GET /api/v1/runs/{runId}/usage | Run 消耗明细 |
| 查询模型成本 | GET /api/v1/usage/models | 按模型归集 |
| 查询成本趋势 | GET /api/v1/usage/trends | 时间趋势 |
| 查询预算 | GET /api/v1/usage/budgets | 预算和消费状态 |
| 创建预算 | POST /api/v1/usage/budgets | 创建预算策略 |
| 查询对账记录 | GET /api/v1/usage/reconciliations | 对账记录 |
| 创建调整申请 | POST /api/v1/usage/adjustments | 受控调整 |

具体路径以正式 OpenAPI 为准。

### 19.2 查询权限

必须按当前授权检查：

- 租户管理员只能查看授权范围内的租户账目。
- 普通用户只能查看授权范围内的个人或业务记录。
- 账单详情和成本策略需要独立权限。
- 不能因为用户知道 runId 就获得成本和计费信息。
- 跨租户汇总只能由受控平台权限访问。

### 19.3 查询结果

金额使用 Decimal 字符串。

示例：

```json
{
  "data": {
    "currency": "USD",
    "totalCalls": 120,
    "verifiedCalls": 115,
    "unknownCalls": 3,
    "pendingPricingCount": 2,
    "inputTokens": "120000",
    "outputTokens": "35000",
    "providerCost": "1.28450000",
    "tenantCharge": "1.65000000"
  },
  "traceId": "trace-example"
}
```

该示例只展示响应语义，不代表最终 Schema 已冻结。

### 19.4 查询性能

- 汇总优先使用 Java 侧聚合视图或汇总表。
- 不应在每次页面查询时扫描 Python 执行表。
- 明细查询必须支持分页。
- 账本记录应支持时间和租户范围索引。
- 统计数据必须能够区分已确认、估算和未知状态。

---

## 20. 错误码

以下为建议错误码，最终以 CONTRACT-002 和 API-015 注册表为准。

| 错误码 | 含义 | 处理 |
|---|---|---|
| USAGE_EVENT_INVALID | Usage Event 非法 | 拒绝并记录 |
| USAGE_SOURCE_INVALID | Usage 来源无效 | 拒绝或隔离 |
| USAGE_DUPLICATE | Usage 重复 | 幂等忽略 |
| USAGE_IDEMPOTENCY_CONFLICT | 同一唯一键内容冲突 | 拒绝并审计 |
| USAGE_TENANT_MISMATCH | 租户不匹配 | 拒绝并审计 |
| USAGE_RUN_BINDING_MISMATCH | Run 关联不匹配 | 拒绝 |
| USAGE_EXECUTION_BINDING_MISMATCH | Execution 关联不匹配 | 拒绝 |
| USAGE_INVALID_TOKEN_VALUE | Token 数量非法 | 拒绝或隔离 |
| USAGE_PARTIAL | Usage 部分未知 | 保留部分事实 |
| USAGE_UNKNOWN | Usage 未知 | 进入核验 |
| USAGE_PRICE_NOT_FOUND | 价格缺失 | PENDING_PRICING |
| USAGE_PRICE_VERSION_INVALID | 价格版本无效 | 拒绝计价 |
| USAGE_CURRENCY_MISMATCH | 币种不一致 | 拒绝计价 |
| USAGE_COST_CALCULATION_FAILED | 成本计算失败 | 保留 Usage，等待重算 |
| USAGE_RECONCILIATION_REQUIRED | 需要对账 | 进入核验 |
| USAGE_CORRECTION_UNAUTHORIZED | 无权更正账目 | 拒绝 |
| USAGE_ADJUSTMENT_CONFLICT | 调整状态冲突 | 返回冲突 |
| USAGE_SUMMARY_STALE | 汇总数据延迟 | 返回延迟状态 |

---

## 21. 安全、隐私与保留

### 21.1 敏感数据

Usage 事件和账本不得保存：

- Provider API Key。
- Secret Lease 内容。
- 用户长期 Token。
- 完整 Prompt。
- 完整模型响应正文。
- 不必要的用户个人数据。

### 21.2 访问控制

- Usage 查询必须经过 Java 当前授权。
- Usage 更正必须具备独立权限。
- 价格配置和租户收费策略必须有管理权限。
- 对账文件和账单必须限制访问。
- 跨租户统计必须执行平台级权限检查。

### 21.3 数据保留

Usage 事实、成本记录和审计记录必须具有明确保留策略。

删除 Run 或 Conversation 不应未经评估就删除财务和审计所需的 Usage 账目。

数据生命周期遵循 PRD-17、DB-008 和 DB-012 的相关约束。

### 21.4 日志脱敏

日志中不得输出：

- Provider Key。
- 完整请求正文。
- 完整响应正文。
- Secret Lease。
- Delegation Token。

排查问题应使用 callId、attemptNo、providerRequestId 和 traceId 等受控标识。

---

## 22. 与其他契约的依赖关系

| 契约 | 依赖内容 |
|---|---|
| CONTRACT-001 | 契约产物目录与治理 |
| CONTRACT-002 | 公共 Schema、事件信封、金额和时间格式 |
| CONTRACT-003 | Delegation 与动态授权 |
| CONTRACT-004 | Manifest 和模型版本快照 |
| CONTRACT-005 | Tool 策略与资源范围 |
| CONTRACT-006 | Provider Adapter 与外部连接器 |
| CONTRACT-007 | Workflow 节点和 Attempt |
| CONTRACT-008 | Run、Task、Execution 关联 |
| API-001 | 通用接口规范 |
| API-004 | 模型供应商与模型配置 API |
| API-009 | 审批、Usage 与审计 API |
| API-010 | Python 内部 API |
| API-011 | Python 回调与事件 |
| API-012 | Outbox、Inbox 与消息事件 |
| API-015 | 错误码、异常和重试规范 |
| DB-003 | 模型供应商与模型配置数据库 |
| DB-008 | 审批、Usage、计费与审计数据库 |
| DB-009 | Python AI Engine 执行数据库 |
| DB-011 | Outbox、Inbox 与事件持久化数据库 |
| DB-012 | 文件和数据生命周期 |

必须复用已有的 Usage 表和事件基础结构，不得另行创建互相冲突的第二套计量账本定义。

---

## 23. 待决策事项

| 编号 | 决策事项 | 待明确内容 |
|---|---|---|
| USG-DEC-001 | Usage 标准维度 | Token、请求、时长和资源单位的完整清单 |
| USG-DEC-002 | Usage 来源优先级 | Provider Response、Usage API、账单的优先级 |
| USG-DEC-003 | Tokenizer 标准 | 各模型估算使用的 Tokenizer 和版本 |
| USG-DEC-004 | Attempt 生成规则 | SDK 自动重试如何暴露每次真实请求 |
| USG-DEC-005 | Usage UNKNOWN | UNKNOWN 的核验和最终关闭规则 |
| USG-DEC-006 | 补账机制 | 更正、补报和历史账目修正方式 |
| USG-DEC-007 | Pricing Snapshot | 价格快照生成和绑定时机 |
| USG-DEC-008 | 价格生效时间 | 价格变更与迟到 Usage 的处理 |
| USG-DEC-009 | 成本币种 | Provider Cost 的标准币种策略 |
| USG-DEC-010 | 汇率来源 | 汇率服务、时间和版本管理 |
| USG-DEC-011 | 租户计费模型 | 按量、套餐、加价或组合模式 |
| USG-DEC-012 | 成本舍入 | 中间精度和最终舍入规则 |
| USG-DEC-013 | 缓存计价 | Provider Cache 和平台 Cache 的分别处理 |
| USG-DEC-014 | Reasoning Token | 不同 Provider 的统计口径映射 |
| USG-DEC-015 | 基础设施成本 | GPU、CPU、存储、网络的计量模型 |
| USG-DEC-016 | Usage 保留周期 | 账本、明细、汇总和对账记录的保留期 |
| USG-DEC-017 | 预算预留 | 执行前预算估算和预留策略 |
| USG-DEC-018 | Provider 对账 | 账单导入和差异处理方式 |

上述事项需要通过 ADR/DEC 或相应治理记录正式冻结。

---

## 24. 契约产物映射

建议机器可读产物：

| 路径 | 文件 | 用途 |
|---|---|---|
| contracts/usage/usage-event.schema.json | Usage Event Schema | Python 上报事实 |
| contracts/usage/usage-record.schema.json | Usage Record Schema | Java 唯一账本 |
| contracts/usage/usage-dimension.schema.json | Usage Dimension Schema | 计量维度 |
| contracts/usage/usage-status.schema.json | Usage Status Schema | 计量可信度 |
| contracts/usage/usage-correction.schema.json | Usage Correction Schema | Usage 更正 |
| contracts/usage/pricing-snapshot.schema.json | Pricing Snapshot Schema | 价格快照 |
| contracts/usage/cost-record.schema.json | Cost Record Schema | 成本记录 |
| contracts/usage/charge-record.schema.json | Charge Record Schema | 租户消费记录 |
| contracts/usage/usage-summary.schema.json | Usage Summary Schema | 汇总查询 |
| contracts/usage/reconciliation.schema.json | Reconciliation Schema | 对账 |
| contracts/usage/README.md | Usage 契约索引 | 产物说明 |

### 24.1 产物治理

- Usage Event 复用公共 Event Envelope。
- Usage Record 复用公共金额、ID 和时间 Schema。
- Pricing Snapshot 必须有版本和 Hash。
- 成本计算必须能引用对应价格快照。
- 更正记录必须可追溯。
- Java OpenAPI 和 Python 事件 Schema 必须引用同一套计量字段定义。
- 兼容性测试必须覆盖 NULL、UNKNOWN、PARTIAL 和重复事件。

上述路径是契约产物规划，不表示文件已经创建或已写入仓库。

---

## 25. 验收标准

### 25.1 计量事实

- [ ] 每次真实模型调用都有稳定 callId。
- [ ] 每次实际调用尝试都有 attemptNo。
- [ ] 不同 Attempt 的 Usage 独立保存。
- [ ] Provider 原始 Usage 与标准化 Usage 可区分。
- [ ] Token 统计口径有明确来源。
- [ ] 未知字段使用 NULL，不以 0 代替。
- [ ] 估算值不会伪装为 Provider 实际 Usage。

### 25.2 唯一账本

- [ ] Java 是唯一 Usage Ledger 所有者。
- [ ] Python 不写 Java Usage 账本。
- [ ] 相同 eventId 重复投递不会重复入账。
- [ ] 相同 tenantId、callId、attemptNo 不会重复入账。
- [ ] 相同业务唯一键但内容不同会触发冲突。
- [ ] Usage 与 Run、Task、Execution 的关联可验证。

### 25.3 计价

- [ ] 每条正式成本记录能够追溯 Pricing Snapshot。
- [ ] 历史价格更新不会自动改变历史成本。
- [ ] 金额使用 Decimal。
- [ ] 金额始终带币种。
- [ ] 不同币种不会直接相加。
- [ ] Provider Cost 与 Tenant Charge 分开保存。
- [ ] 价格缺失时不会将成本记为 0。

### 25.4 UNKNOWN 和补账

- [ ] 超时不被直接认定为零成本。
- [ ] 流中断不会被直接认定为零消耗。
- [ ] UNKNOWN 能关联原始 callId 和 Attempt。
- [ ] 后续补账不会重复创建原调用记录。
- [ ] 更正操作保留原始事实。
- [ ] UNKNOWN 未核验前不会被当成确定性零消费。

### 25.5 预算和查询

- [ ] Usage Summary 能区分 VERIFIED、ESTIMATED、PARTIAL 和 UNKNOWN。
- [ ] 预算判断由 Java 执行。
- [ ] 查询执行当前权限检查。
- [ ] 租户统计不能跨租户泄露。
- [ ] 汇总延迟可以被识别。
- [ ] 账本、成本和审计记录可追溯。

---

## 26. 最终约束总结

本契约确定以下原则：

1. Python AI Engine 负责生产真实 Usage 事实。
2. Java Platform 负责唯一 Usage 账本。
3. Usage Event 与 Usage Ledger 是不同层次的数据。
4. 每次实际模型调用都必须可识别。
5. callId 标识逻辑调用，attemptNo 标识实际调用尝试。
6. 重试产生的实际消耗必须保留。
7. Provider Usage 与平台估算 Usage 必须区分。
8. NULL、0、PARTIAL 和 UNKNOWN 具有不同含义。
9. 流式中断不代表零消耗。
10. 缓存命中不能伪造新的 Provider 调用。
11. Pricing Snapshot 必须版本化且不可变。
12. Provider Cost、Platform Cost 和 Tenant Charge 必须区分。
13. 金额采用 Decimal 并带币种。
14. 价格缺失不能被解释为免费。
15. UNKNOWN 必须支持后续核验和补账。
16. Java 账本必须通过数据库唯一约束防止重复入账。
17. Outbox/Inbox 必须支持可靠传输和幂等消费。
18. 预算控制由 Java 负责。
19. 所有计量、成本和调整记录必须可审计。
20. 本契约不代表 Schema、OpenAPI、数据库 DDL 或业务代码已经实现。

**文档状态：V1.0-DRAFT。**

**实现状态：本文件定义跨服务计量与成本归集规则，不代表机器可读契约、数据库迁移或计费代码已经落地。**