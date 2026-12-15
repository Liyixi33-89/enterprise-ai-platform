# CONTRACT-013《模型调用、Embedding、Rerank 与 Provider 计量契约》

**文档编号**：CONTRACT-013  
**文档名称**：模型调用、Embedding、Rerank 与 Provider 计量契约  
**版本**：V1.0-DRAFT  
**所属阶段**：07-接口与事件契约  
**适用系统**：Enterprise AI Agent / RAG Platform  
**适用服务**：Java Platform、Python AI Engine  
**关联文档**：

- CONTRACT-001《契约产物清单与目录映射》
- CONTRACT-002《公共基础 Schema 与统一响应契约》
- CONTRACT-003《Delegation 与授权上下文安全契约》
- CONTRACT-004《Manifest 与执行配置快照契约》
- CONTRACT-006《Tool Adapter、MCP 与外部系统连接器契约》
- CONTRACT-008《Run、Task、Execution 与状态投影契约》
- CONTRACT-009《Usage 计量、Token 消耗与成本归集契约》
- CONTRACT-012《RAG 检索、证据引用与上下文安全契约》
- ARCH-003《Python AI Engine 详细架构设计》
- ARCH-011《API 契约、内部服务通信与接口治理架构设计》
- DB-003《模型供应商与模型配置数据库设计》
- DB-009《Python AI Engine 执行数据库设计》
- DB-010《RAG、Chunk、Embedding 与 Generation 数据库设计》

---

## 1. 文档目的

本文定义平台模型调用与计量相关的跨服务契约，统一以下能力：

1. Chat / Completion 模型调用。
2. Embedding 向量生成。
3. Rerank 检索结果重排序。
4. Provider Adapter 与模型供应商接入。
5. 模型能力、版本与配置快照。
6. Provider 凭据与 Secret Lease。
7. 超时、重试、限流、熔断与取消。
8. Streaming 流式调用。
9. Provider 请求标识与调用 Attempt 记录。
10. 原始 Usage 事实采集及 Java Usage 账本对接。

本文的目标不是规定某一个供应商的 SDK，而是建立统一的模型服务边界，使不同 Provider 能够通过统一接口接入，并且不会破坏平台的安全授权、RAG Generation 兼容性和 Usage 计量完整性。

### 1.1 核心原则

| 原则 | 约束 |
|---|---|
| 配置治理归 Java | Provider、Model、凭据引用、路由策略由 Java 管理 |
| 模型执行归 Python | 实际 Provider 请求由 Python 发起 |
| 凭据不进入快照 | Manifest 不包含 API Key、Secret 或长期凭据 |
| 授权动态校验 | 模型调用前必须满足当前授权状态 |
| Attempt 独立计量 | 每次实际 Provider 请求必须能够独立识别 |
| Usage 单一账本 | Java 是平台唯一 Usage 账本 |
| 原始事实不丢失 | Python 保存实际调用产生的原始 Usage 事实 |
| 不虚构计量 | 未知 Usage 不得按零计费 |
| 向量配置不可混用 | Embedding Profile 必须与 Generation 保持兼容 |
| 输出默认不可信 | 模型返回内容不能直接获得系统权限 |

### 1.2 非目标

本文不负责：

- 定义具体 Provider 的商业定价。
- 冻结具体模型供应商名单。
- 冻结所有模型的默认参数。
- 实现模型路由算法。
- 定义完整的 Prompt 模板管理规则。
- 定义完整的 RAG 检索算法。
- 定义模型评测数据集与评测指标。
- 规定所有模型请求都必须使用相同的重试次数。
- 规定所有供应商都必须提供完整 Token Usage。
- 声明已经完成 Provider Adapter 或 API 实现。

---

## 2. 服务职责边界

### 2.1 Java Platform 职责

Java Platform 是模型配置与治理中心。

负责：

1. Provider 注册、启用、禁用和生命周期管理。
2. Provider 连接配置管理。
3. Model 注册和版本管理。
4. Model Capability 管理。
5. 模型调用权限与租户授权。
6. 模型路由策略管理。
7. 模型版本发布与配置快照。
8. 凭据引用和 Secret Lease 签发。
9. Pricing Snapshot 管理。
10. 模型使用配额、预算和策略治理。
11. Usage 账本、成本归集与统计。
12. 审计和管理端操作记录。

Java 不直接执行 Python AI Engine 内部的模型推理流程。

### 2.2 Python AI Engine 职责

Python AI Engine 是模型执行中心。

负责：

1. Provider Adapter 注册和加载。
2. Provider SDK / HTTP API 调用。
3. Chat / Completion 执行。
4. Embedding 执行。
5. Rerank 执行。
6. 模型请求参数转换。
7. 流式响应处理。
8. Provider 请求标识采集。
9. 超时、重试、限流和熔断执行。
10. 实际调用 Attempt 记录。
11. 原始 Usage 事实采集。
12. 模型调用结果与执行事件持久化。
13. 向 Java 发送 UsageMeasured 等运行事件。

Python 不负责：

- 创建或修改平台模型配置。
- 管理租户的模型授权。
- 决定最终租户收费价格。
- 维护平台唯一 Usage 账本。
- 在没有授权的情况下使用其他租户的模型凭据。

### 2.3 React 前端职责

React 只调用 Java Public API。

负责：

- 展示 Provider 和 Model 配置。
- 配置模型参数。
- 展示模型能力。
- 发起模型测试请求。
- 展示模型调用结果。
- 展示 Usage 与成本统计。
- 展示模型路由和调用记录。

禁止：

- 直接调用 Python 内部模型执行 API。
- 在浏览器保存 Provider API Key。
- 直接读取 Secret Lease。
- 将 Provider 凭据写入前端日志或请求 URL。

### 2.4 职责边界矩阵

| 能力 | Java Platform | Python AI Engine |
|---|---|---|
| Provider 注册 | 权威管理 | 读取执行快照 |
| Model 注册 | 权威管理 | 读取执行快照 |
| Model Capability | 管理与发布 | 执行前校验 |
| 模型路由策略 | 定义与授权 | 按快照执行 |
| Secret 管理 | 权威管理 | 使用短期 Lease |
| Chat 调用 | 授权与调度 | 实际执行 |
| Embedding | Profile 配置 | 实际执行 |
| Rerank | 模型配置 | 实际执行 |
| Provider Retry | 定义策略 | 执行策略 |
| Provider Request ID | 接收记录 | 采集 |
| 原始 Usage | 接收和归集 | 采集 |
| Usage Ledger | 唯一账本 | 不负责 |
| Pricing Snapshot | 权威管理 | 不负责最终定价 |
| Tenant Charge | 权威管理 | 不负责 |

---

## 3. 核心领域对象

### 3.1 Provider

Provider 表示一个模型供应商或模型服务提供方。

逻辑字段：

| 字段 | 类型 | 说明 |
|---|---|---|
| providerId | string | 平台 Provider ID |
| providerCode | string | 稳定供应商编码 |
| providerName | string | 展示名称 |
| providerType | string | 服务类型 |
| status | string | 启用状态 |
| adapterType | string | Adapter 类型 |
| configVersion | string | 配置版本 |
| capabilitySet | array | 支持能力 |
| createdAt | datetime | 创建时间 |
| updatedAt | datetime | 更新时间 |

`providerCode` 是平台内部稳定标识，不应直接使用供应商可变的展示名称作为唯一标识。

### 3.2 Model

Model 表示平台注册的一个模型逻辑实体。

逻辑字段：

| 字段 | 类型 | 说明 |
|---|---|---|
| modelId | string | 平台模型 ID |
| providerId | string | 所属 Provider |
| modelCode | string | 平台内部模型编码 |
| providerModelName | string | Provider 侧模型名称 |
| modelType | string | CHAT / EMBEDDING / RERANK 等 |
| capabilities | object | 模型能力集合 |
| contextWindow | integer/null | 上下文窗口 |
| maxOutputTokens | integer/null | 最大输出 Token |
| embeddingDimensions | integer/null | 向量维度 |
| status | string | 模型状态 |
| modelVersion | string | 平台配置版本 |

以上字段是逻辑契约，不代表数据库已经具有完全相同的物理列。

### 3.3 Model Version

Model Version 是不可变的模型配置版本。

发布后的 Model Version 不允许原地修改。

如果需要改变以下配置，应创建新版本：

- Provider Model Name。
- API Endpoint。
- 模型参数约束。
- Capability。
- 默认参数。
- Embedding Dimensions。
- Tokenizer 或模型相关配置。
- 供应商兼容性配置。

运行中的 Execution 必须使用其 Manifest 中绑定的版本。

### 3.4 Model Capability

Capability 表示模型可以执行的能力。

建议能力枚举：

| Capability | 说明 |
|---|---|
| CHAT | 对话生成 |
| COMPLETION | 文本补全 |
| STREAMING | 流式生成 |
| TOOL_CALLING | 工具调用 |
| STRUCTURED_OUTPUT | 结构化输出 |
| JSON_MODE | JSON 输出模式 |
| VISION | 图像输入 |
| AUDIO_INPUT | 音频输入 |
| AUDIO_OUTPUT | 音频输出 |
| EMBEDDING | 向量生成 |
| RERANK | 检索重排序 |
| REASONING | 推理能力标记 |

能力枚举不代表所有 Provider 都支持所有能力。

必须通过实际 Provider 配置和模型版本确认能力，不能仅根据模型名称推断。

### 3.5 Model Call

Model Call 表示一次逻辑模型调用。

一个 Model Call 可以包含多个实际 Provider Attempt。

例如：

- 第一次请求遇到连接失败。
- 第二次请求成功。

上述情况是一个逻辑 Model Call、两个实际 Attempt。

### 3.6 Provider Attempt

Provider Attempt 表示一次实际发往 Provider 的请求尝试。

每一个可能产生供应商费用的实际请求，都必须可以被单独识别和记录。

不能将多个实际请求合并成一个 Attempt。

### 3.7 Embedding Profile

Embedding Profile 表示一套不可随意变更的向量生成配置。

建议包含：

| 字段 | 说明 |
|---|---|
| profileId | Profile 标识 |
| modelVersionId | Embedding 模型版本 |
| dimensions | 向量维度 |
| distanceMetric | 距离度量 |
| normalization | 是否归一化 |
| tokenizerVersion | Tokenizer 版本 |
| preprocessingVersion | 文本预处理版本 |
| chunkPolicyHash | Chunk 策略哈希 |
| profileHash | Profile 配置哈希 |

Embedding Profile 的定义必须与 CONTRACT-012 的 Generation / Retrieval Profile 约束一致。

### 3.8 Rerank Profile

Rerank Profile 表示一套不可变的重排序配置。

建议包含：

- Rerank Model Version。
- 输入格式版本。
- 最大候选数量。
- 最大文本长度。
- 输出分数类型。
- 超时策略。
- 版本哈希。

Rerank Profile 不改变文档 ACL，不改变 Generation，也不产生新的 Evidence。

---

## 4. Provider Adapter 契约

### 4.1 Adapter 设计原则

Python AI Engine 使用统一 Provider Adapter 抽象屏蔽不同供应商的 API 差异。

推荐逻辑结构：

```text
Model Gateway
    |
    +-- Provider Adapter Registry
            |
            +-- Provider Adapter A
            |
            +-- Provider Adapter B
            |
            +-- Provider Adapter C
            |
            +-- Custom Provider Adapter
```

Provider Adapter 负责协议转换，不负责绕过平台授权。

### 4.2 Adapter 接口

建议定义统一抽象接口：

```python
class ProviderAdapter:

    async def initialize(self, config):
        ...

    async def health_check(self):
        ...

    async def validate_configuration(self, config):
        ...

    async def get_capabilities(self):
        ...

    async def chat(self, request):
        ...

    async def stream_chat(self, request):
        ...

    async def embed(self, request):
        ...

    async def rerank(self, request):
        ...

    async def cancel(self, request_context):
        ...

    async def close(self):
        ...
```

说明：

1. 不支持的能力必须明确返回 UNSUPPORTED_CAPABILITY。
2. Adapter 不得静默将一种模型能力替换成另一种能力。
3. Adapter 不得绕过 Model Version。
4. Adapter 不得自行读取其他租户的凭据。
5. Adapter 不得自行决定最终租户收费价格。
6. Adapter 不得将 Provider 原始异常直接暴露给前端。

### 4.3 Adapter Registry

Adapter Registry 只允许加载受信任的实现。

禁止：

- 由模型输出指定 Python 模块路径。
- 由用户输入任意 Python 类名并动态加载。
- 从不受信任 URL 下载代码并执行。
- 通过模型参数指定本地任意文件路径。
- 在运行时执行未经审核的 Python 插件代码。

新增 Adapter 必须经过注册、版本管理和安全验证。

### 4.4 Provider 原始响应

Provider Adapter 可以保留必要的原始响应元数据用于排错和 Usage 解析。

但是：

- 不得默认完整保存模型 Prompt。
- 不得默认完整保存模型响应。
- 不得保存 API Key。
- 不得将供应商原始错误正文直接暴露给用户。
- 必须遵循日志脱敏和数据保留策略。

---

## 5. 模型调用公共契约

### 5.1 Model Call Request

统一逻辑请求：

```json
{
  "schemaVersion": "1.0",
  "requestId": "req_01",
  "tenantId": "tenant_01",
  "userId": "user_01",
  "runId": "run_01",
  "executionId": "exec_01",
  "operationId": "op_01",
  "purpose": "AGENT_CHAT",
  "modelVersionId": "model_version_01",
  "manifestHash": "sha256:...",
  "parameters": {
    "temperature": 0.2,
    "maxOutputTokens": 2048
  },
  "messages": [
    {
      "role": "user",
      "content": "请解释什么是向量数据库。"
    }
  ],
  "stream": false
}
```

说明：

- `requestId` 是请求关联标识。
- `operationId` 用于标识逻辑操作，不能代替 Provider Attempt ID。
- `tenantId`、`userId`、`runId` 等绑定关系必须与 Delegation 和 Manifest 一致。
- `modelVersionId` 必须与 Manifest 中的模型配置一致。
- `manifestHash` 必须经过校验。
- 实际服务间请求还必须携带有效的服务身份和 Delegation。
- 上述示例中的 ID 和参数仅用于说明契约。

### 5.2 参数校验

模型调用前必须校验：

1. Model Version 存在。
2. Model Version 已发布且允许使用。
3. Provider 状态允许调用。
4. Model Capability 满足请求。
5. 当前租户具备模型使用权限。
6. Delegation 允许对应动作。
7. Manifest 绑定的模型版本一致。
8. 参数符合模型版本约束。
9. Token 和上下文预算符合限制。
10. Secret Lease 可用。
11. 当前授权未被撤销。
12. 当前 Run 状态允许继续执行。

参数不合法时不得发送 Provider 请求。

### 5.3 模型调用目的

建议 `purpose` 枚举：

| 值 | 说明 |
|---|---|
| AGENT_CHAT | Agent 对话 |
| WORKFLOW_NODE | Workflow 节点调用 |
| RAG_QUERY_REWRITE | RAG Query Rewrite |
| RAG_GENERATION | RAG 回答生成 |
| EMBEDDING_DOCUMENT | 文档 Embedding |
| EMBEDDING_QUERY | 查询 Embedding |
| RERANK | Rerank |
| EVALUATION | 模型评测 |
| MODEL_TEST | 管理端模型测试 |

用途用于策略、审计和 Usage 维度区分。

用途本身不代表授权。实际授权仍由 Java 当前授权状态和 Delegation 决定。

---

## 6. Chat / Completion 契约

### 6.1 Chat Request

统一消息结构：

```json
{
  "messages": [
    {
      "role": "system",
      "content": "你是一个企业知识助手。"
    },
    {
      "role": "user",
      "content": "请总结这份文档。"
    }
  ],
  "parameters": {
    "temperature": 0.2,
    "topP": 0.9,
    "maxOutputTokens": 2048,
    "stop": []
  },
  "responseFormat": {
    "type": "text"
  },
  "stream": false
}
```

### 6.2 消息角色

建议统一角色：

- system
- developer
- user
- assistant
- tool

Provider 不支持某种角色时，由 Adapter 按明确的兼容规则处理。

不得静默删除关键安全指令，也不得将不可信消息提升为系统指令。

### 6.3 参数约束

参数必须经过 Model Capability 和 Model Version 校验。

例如：

- temperature 的取值范围由模型版本约束。
- topP 的取值范围由模型版本约束。
- maxOutputTokens 不得超过模型限制。
- stop 序列必须满足 Provider 限制。
- responseFormat 必须受模型能力支持。
- tool calling 必须经过能力校验。

不能假设所有模型都具有相同的参数名称、默认值和参数范围。

### 6.4 Chat Response

统一逻辑响应：

```json
{
  "callId": "call_01",
  "status": "SUCCEEDED",
  "modelVersionId": "model_version_01",
  "providerRequestId": "provider_req_01",
  "output": {
    "type": "text",
    "content": "向量数据库用于存储和检索向量数据。"
  },
  "finishReason": "STOP",
  "usage": {
    "inputTokens": 100,
    "outputTokens": 50,
    "totalTokens": 150,
    "usageStatus": "VERIFIED"
  }
}
```

注意：

- `callId` 表示逻辑调用。
- `providerRequestId` 是供应商侧请求标识，可为空。
- Usage 字段可为空或部分缺失。
- `usageStatus` 表示 Usage 数据的可信状态。
- Python 的响应不能直接决定 Java 最终账单金额。

### 6.5 Finish Reason

建议统一：

| 值 | 说明 |
|---|---|
| STOP | 正常结束 |
| LENGTH | 达到长度限制 |
| TOOL_CALL | 请求工具调用 |
| CONTENT_FILTER | 内容过滤 |
| PROVIDER_STOP | 供应商特定终止原因 |
| UNKNOWN | 无法确定结束原因 |

Adapter 必须保留必要的 Provider 原始结束原因映射信息，以支持后续排错。

---

## 7. Streaming 流式调用契约

### 7.1 流式事件

建议统一事件：

| 事件 | 说明 |
|---|---|
| MESSAGE_STARTED | 消息开始 |
| CONTENT_DELTA | 文本增量 |
| TOOL_CALL_DELTA | 工具调用增量 |
| USAGE_DELTA | 增量 Usage（若供应商支持） |
| MESSAGE_COMPLETED | 消息完成 |
| MESSAGE_FAILED | 消息失败 |

### 7.2 事件示例

```json
{
  "eventType": "CONTENT_DELTA",
  "callId": "call_01",
  "attemptNo": 1,
  "sequence": 12,
  "occurredAt": "2026-12-15T08:00:00Z",
  "payload": {
    "text": "向量数据库"
  }
}
```

### 7.3 流式规则

1. Provider 流式响应由 Python 接收。
2. Python 负责将 Provider 事件转换为统一事件。
3. Java 负责向 React 暴露受控 SSE 接口。
4. Python 不向浏览器暴露内部 Provider API。
5. 流式事件应具备稳定的执行关联标识和顺序信息。
6. 需要恢复的运行事件必须先持久化，再进行下游推送。
7. 客户端必须能够处理重复事件。
8. 流式连接中断不代表 Provider 调用已经停止。
9. 用户取消必须经过 Java 授权和 Python 执行取消流程。
10. 无法确认 Provider 是否已经完成请求时，应保留不确定状态。

### 7.4 流式 Usage

部分 Provider 只在流式响应结束时提供 Usage。

因此：

- 不得将最后一个 Usage Delta 缺失解释为零消耗。
- 必须区分增量 Usage 与最终 Usage。
- 如果供应商在结束后提供最终 Usage，以其权威结果为准。
- 如果请求中断且无法取得最终 Usage，记录 UNKNOWN 或 PARTIAL。
- 同一调用的增量 Usage 和最终 Usage 不得重复计入账本。

---

## 8. Embedding 契约

### 8.1 Embedding Request

```json
{
  "requestId": "emb_req_01",
  "tenantId": "tenant_01",
  "runId": "run_01",
  "purpose": "EMBEDDING_DOCUMENT",
  "modelVersionId": "embedding_model_version_01",
  "profileId": "embedding_profile_01",
  "profileHash": "sha256:...",
  "input": [
    {
      "inputId": "chunk_01",
      "text": "这是需要生成向量的文本。"
    }
  ]
}
```

### 8.2 Embedding Response

```json
{
  "callId": "call_emb_01",
  "status": "SUCCEEDED",
  "profileId": "embedding_profile_01",
  "profileHash": "sha256:...",
  "dimensions": 1536,
  "items": [
    {
      "inputId": "chunk_01",
      "index": 0,
      "embedding": [0.012, -0.023, 0.034]
    }
  ],
  "usage": {
    "inputTokens": 12,
    "usageStatus": "VERIFIED"
  }
}
```

向量数组仅为结构示意，不代表平台冻结了 1536 维配置。

### 8.3 Embedding 强制规则

1. Embedding Model Version 必须与 Profile 绑定。
2. Embedding 输出维度必须与 Profile 一致。
3. 实际向量维度与声明不一致时，拒绝写入 Generation。
4. 不同维度的向量不得混入同一不兼容的物理索引。
5. 不同模型版本不能默认视为向量空间兼容。
6. 不同预处理策略可能导致向量语义变化。
7. 更换 Embedding Model 时，应建立新的 Profile / Generation。
8. 旧 Generation 在新 Generation 激活前仍按原有生命周期处理。
9. 重试产生的重复 Embedding 结果不得重复写入同一个逻辑 Chunk。
10. Embedding 失败不能被解释为生成了零向量。

### 8.4 Embedding Batch

允许批量输入，但必须限制：

- 单批最大文本数量。
- 单条文本最大长度。
- 总 Token 预算。
- 请求体大小。
- Provider 单次请求限制。
- 总执行时间。

具体阈值由配置和 Provider Capability 确定，不在本文冻结。

批量响应必须能将每个输出映射回对应 `inputId`。

当批次中部分数据失败时，必须明确记录成功与失败的条目，不能将整个批次标记为全部成功。

### 8.5 Embedding 幂等性

Embedding 结果的业务写入应绑定：

- Tenant。
- Knowledge Base。
- Document Version。
- Generation。
- Chunk。
- Embedding Profile Hash。

Provider 请求可能被重复执行，但业务结果写入必须具备幂等保护。

不能仅依靠 Provider 请求 ID 保证业务幂等。

---

## 9. Rerank 契约

### 9.1 Rerank Request

```json
{
  "requestId": "rerank_req_01",
  "tenantId": "tenant_01",
  "runId": "run_01",
  "profileId": "rerank_profile_01",
  "modelVersionId": "rerank_model_version_01",
  "query": "什么是向量数据库？",
  "documents": [
    {
      "documentId": "doc_01",
      "chunkId": "chunk_01",
      "text": "向量数据库用于存储和检索向量。"
    },
    {
      "documentId": "doc_02",
      "chunkId": "chunk_02",
      "text": "关系数据库使用结构化表保存数据。"
    }
  ]
}
```

### 9.2 Rerank Response

```json
{
  "callId": "call_rerank_01",
  "status": "SUCCEEDED",
  "items": [
    {
      "documentId": "doc_01",
      "chunkId": "chunk_01",
      "score": 0.92,
      "rank": 1
    },
    {
      "documentId": "doc_02",
      "chunkId": "chunk_02",
      "score": 0.41,
      "rank": 2
    }
  ],
  "usage": {
    "inputTokens": 100,
    "usageStatus": "VERIFIED"
  }
}
```

### 9.3 Rerank 安全规则

1. Rerank 只能处理已经通过授权过滤的候选集合。
2. Rerank 不得增加候选文档。
3. Rerank 不得绕过 Tenant Filter。
4. Rerank 不得修改 Document ACL。
5. Rerank 不得改变 Generation 归属。
6. Rerank 不得自行构造 Evidence ID。
7. Rerank 分数不能作为授权依据。
8. Rerank 输出只能改变候选排序。
9. 原始 Chunk 与 Locator 必须保留。
10. Rerank 不得将模型生成内容伪装成原始文档内容。

如果 Rerank 失败，是否降级为原始检索排序，必须由 RAG 执行策略明确决定并记录，不能由 Adapter 静默决定。

### 9.4 Rerank 分数

不同 Rerank Provider 的分数可能具有不同含义。

因此：

- 不得假设不同模型的分数可以直接比较。
- 不得假设所有分数都处于 0 到 1。
- 不得直接将一个 Provider 的阈值应用于另一个 Provider。
- 需要记录 Rerank Model Version 和 Profile。
- 分数归一化必须作为明确的后处理策略，而不是隐式转换。

---

## 10. Model Gateway 与模型路由

### 10.1 Model Gateway

Python AI Engine 内部通过 Model Gateway 统一调度 Provider Adapter。

逻辑职责：

1. 接收标准化模型请求。
2. 校验 Manifest 模型绑定。
3. 校验模型能力。
4. 获取受限 Secret Lease。
5. 选择授权范围内的 Provider。
6. 创建 Model Call。
7. 创建 Provider Attempt。
8. 执行实际调用。
9. 处理响应。
10. 采集 Usage。
11. 持久化执行事实。
12. 上报运行事件。

### 10.2 路由边界

模型路由策略由 Java 管理，Python 按已发布快照执行。

可配置路由条件包括：

- 模型能力。
- 租户授权。
- Provider 可用性。
- 模型版本。
- 成本策略。
- 延迟策略。
- 区域或合规约束。
- 请求用途。
- 任务类型。

以上是可支持的策略维度，不代表所有路由算法已经确定。

### 10.3 路由与 Manifest

Manifest 必须记录实际运行需要的非敏感配置快照。

至少应绑定：

- Model Version ID。
- Provider ID / Provider Version。
- Capability Snapshot。
- Routing Policy Version。
- 参数配置版本。
- 相关配置哈希。

Manifest 不得包含：

- Provider API Key。
- Secret。
- 长期 Access Token。
- Secret Lease 的可重放凭据。
- 私钥。
- 其他长期认证材料。

### 10.4 路由回退

路由回退必须遵守：

1. 回退目标必须在允许的模型集合中。
2. 目标模型必须满足当前用途所需能力。
3. 目标模型必须获得当前租户授权。
4. 目标模型必须符合 Manifest 允许的版本范围。
5. 涉及 Embedding 时必须满足 Profile 兼容约束。
6. 不得在运行时静默替换模型并继续写入原 Generation。
7. 回退行为必须产生审计和调用记录。
8. 可能改变输出语义的回退必须对调用方可观察。

对于绑定了固定模型版本的 Run，不得自行切换到未经 Manifest 授权的模型版本。

---

## 11. Secret Lease 与凭据安全

### 11.1 凭据管理

Provider 凭据由 Java Platform 统一管理。

Python 不持有长期 Provider API Key。

### 11.2 Secret Lease

Java 在授权通过后签发短期、受限的 Secret Lease。

Lease 应绑定：

- tenantId。
- providerId。
- modelVersionId 或受控 Provider 范围。
- runId。
- executionId（适用时）。
- purpose。
- 允许的操作范围。
- 签发时间。
- 过期时间。
- Lease ID。

实际字段以安全契约最终 Schema 为准。

### 11.3 Secret 使用规则

1. Secret Lease 只能用于指定 Provider 调用。
2. 不得跨租户复用。
3. 不得跨不相关 Run 复用。
4. 不得写入 Manifest。
5. 不得写入 Outbox / Inbox 事件。
6. 不得写入 Prompt。
7. 不得返回 React。
8. 不得写入普通日志。
9. 不得作为模型输入。
10. 不得通过异常信息泄露。

### 11.4 Secret Lease 过期

Lease 过期时：

- 尚未发起的请求应重新申请授权和 Lease。
- 已经发起的 Provider 请求不能因为 Lease 过期就被认定为未发生。
- 正在执行的请求按 Provider 和连接生命周期策略处理。
- 如果请求结果不确定，必须保留 UNKNOWN 状态。
- 不得为了获得新 Lease 而无条件重放不确定的外部请求。

### 11.5 凭据轮换

凭据轮换由 Java 管理。

Python 应支持安全更新执行凭据，但不能将新凭据写入长期执行记录。

轮换不应导致已有 Run 的授权范围扩大。

---

## 12. Provider Attempt 与调用状态

### 12.1 标识关系

建议采用以下关系：

```text
Model Call
    |
    +-- Provider Attempt 1
    |
    +-- Provider Attempt 2
    |
    +-- Provider Attempt 3
```

字段定义：

| 字段 | 说明 |
|---|---|
| callId | 逻辑模型调用 ID |
| attemptNo | 当前逻辑调用中的实际尝试序号 |
| providerRequestId | Provider 返回的请求 ID |
| executionId | 所属 Execution |
| operationId | 逻辑操作标识 |
| modelVersionId | 模型版本 |
| providerId | Provider |
| startedAt | 实际请求开始时间 |
| completedAt | 请求完成时间 |
| status | Attempt 状态 |

### 12.2 状态枚举

建议 Model Call 状态：

- CREATED
- VALIDATING
- RUNNING
- SUCCEEDED
- FAILED
- CANCELLED
- TIMED_OUT
- UNKNOWN

建议 Provider Attempt 状态：

- CREATED
- DISPATCHED
- RUNNING
- SUCCEEDED
- FAILED
- CANCELLED
- TIMED_OUT
- UNKNOWN

### 12.3 UNKNOWN 状态

以下情况可能导致 UNKNOWN：

- 请求已经发送，但连接中断。
- Provider 已经执行，但响应未成功返回。
- 客户端超时，无法确认 Provider 是否完成。
- 流式连接中断，最终结果无法确认。
- Provider 返回不完整响应。
- 执行进程崩溃，无法确定请求结果。

UNKNOWN 的含义：

> 已经无法确认请求的最终执行结果或计量结果。

UNKNOWN 不代表：

- 请求一定失败。
- Provider 一定没有处理请求。
- 没有发生费用。
- Usage 为零。
- 可以安全重试。

### 12.4 SDK 隐式重试

Provider SDK 可能内部自动重试。

平台必须：

1. 优先关闭无法观测的隐式重试。
2. 如果 SDK 自动重试无法关闭，必须确认能否取得每次实际请求信息。
3. 能取得时，必须将每次实际请求纳入 Attempt 记录。
4. 无法取得时，不得宣称实现了完整的逐 Attempt 计量。
5. 对无法识别的隐式重试风险必须形成适配器限制或明确的风险记录。

这是 Usage 计量完整性的强制要求。

---

## 13. 超时、重试、限流与熔断

### 13.1 超时层次

应区分：

- Java Public API 请求超时。
- Java 到 Python 内部 API 超时。
- Python Model Gateway 总超时。
- Provider 连接超时。
- Provider 响应超时。
- 单次流式读取超时。
- 整个 Run Deadline。

不同超时不能混为一个参数。

### 13.2 重试分类

| 场景 | 建议处理 |
|---|---|
| 请求发送前参数校验失败 | 不重试 |
| Secret Lease 失效且未发送请求 | 重新授权后可重新发起 |
| 明确的连接建立失败 | 按策略判断可重试 |
| Provider 明确返回限流 | 按 Retry-After 和策略判断 |
| Provider 明确返回服务错误 | 按策略判断 |
| 请求发送后连接中断 | UNKNOWN，先判断能否确认结果 |
| 非幂等操作结果未知 | 禁止盲目重试 |
| Embedding 请求失败 | 先识别 Attempt 和业务写入状态 |
| 流式响应中断 | 先确认 Provider 处理状态 |

### 13.3 重试基本要求

1. 每次实际 Provider 请求都创建独立 Attempt。
2. 不得覆盖前一次 Attempt。
3. 保留前一次 Provider Request ID。
4. 每次 Attempt 使用可关联的调用上下文。
5. 重试次数受 Run Deadline 限制。
6. 重试不得扩大模型授权范围。
7. 重试不得切换到未经授权的模型。
8. 重试必须考虑费用重复发生。
9. 对可能产生外部副作用的调用，结果 UNKNOWN 时不得盲目重试。

对于纯模型生成请求，是否可重试也必须考虑 Provider 是否已经产生费用以及是否可能出现重复输出。重试不等于原请求未发生。

### 13.4 Retry-After

如果 Provider 返回 Retry-After：

- Adapter 应解析其可识别格式。
- 不得忽略明确的限流窗口。
- 等待时间必须受 Run Deadline 和平台最大等待策略限制。
- 不允许无限等待。

### 13.5 限流

至少需要区分：

- Tenant 限流。
- Provider 限流。
- Model 限流。
- API 并发限流。
- Token 速率限流。
- Embedding Batch 限流。

实际限流阈值由治理配置确定，不在本文冻结。

### 13.6 熔断

熔断状态建议：

- CLOSED
- OPEN
- HALF_OPEN

熔断只代表 Provider / Adapter 的运行健康状态。

熔断不得：

- 直接修改租户授权。
- 自动授予其他 Provider 使用权限。
- 直接将请求路由到不兼容模型。
- 代替 Java 的模型配置管理。

---

## 14. Usage 计量契约

本章与 CONTRACT-009 保持一致。

### 14.1 计量职责

| 数据 | 责任方 |
|---|---|
| Provider 原始 Usage | Python |
| Provider Request ID | Python |
| Attempt 记录 | Python |
| Usage 事件 | Python |
| Usage 标准化 | Java |
| Pricing Snapshot | Java |
| Usage Ledger | Java |
| Provider Cost | Java |
| Tenant Charge | Java |
| Usage 报表 | Java |

Python 是 Usage 原始事实的产生方，不是平台唯一账本的维护方。

### 14.2 计量标识

每条 Usage 事实至少应能关联：

- tenantId。
- runId。
- executionId。
- callId。
- attemptNo。
- providerId。
- modelVersionId。
- providerRequestId（如果可获得）。
- purpose。
- usageSource。
- occurredAt。

逻辑唯一约束应与 CONTRACT-009 的 `(tenant_id, call_id, attempt_no)` 保持一致。

### 14.3 Token 维度

建议支持：

| 字段 | 说明 |
|---|---|
| inputTokens | 输入 Token |
| outputTokens | 输出 Token |
| totalTokens | 总 Token |
| cachedInputTokens | 缓存输入 Token |
| reasoningTokens | 推理 Token |
| audioInputTokens | 音频输入 Token |
| audioOutputTokens | 音频输出 Token |
| imageUnits | 图像计量单位 |
| videoUnits | 视频计量单位 |

不同 Provider 返回的字段可能不同。

必须保留原始字段含义，不能将不同供应商的计量口径直接视为完全一致。

### 14.4 NULL 与零值

必须区分：

| 值 | 含义 |
|---|---|
| `0` | 已确认该维度消耗为零 |
| `NULL` | 当前没有可靠数据 |
| UNKNOWN | 无法确认最终 Usage |
| PARTIAL | 已取得部分 Usage |
| ESTIMATED | 估算结果 |
| VERIFIED | 已验证的实际 Usage |

不能把 NULL 自动转换为 0。

不能因为 Provider 没有返回 Usage，就认定请求没有产生费用。

### 14.5 Usage 来源

沿用 CONTRACT-009：

- PROVIDER_RESPONSE
- PROVIDER_USAGE_API
- ENGINE_CALCULATED
- PROVIDER_BILLING_EXPORT
- MANUAL_ADJUSTMENT

Python 应尽可能保留 Provider 原始 Usage 来源和必要的原始字段映射。

### 14.6 Attempt 级计量

每一个实际 Provider Attempt 都必须能够独立记录 Usage。

例如：

```text
call_001
    attempt_1 -> FAILED
    attempt_2 -> SUCCEEDED
```

不能因为最终只有一个成功结果，就丢弃第一次 Attempt 的计量事实。

第一次 Attempt 如果没有可确认 Usage，应保留 UNKNOWN 或相应的不完整状态。

### 14.7 Usage 去重

必须区分：

- Provider 实际请求重复。
- Usage 事件重复投递。
- Java 账本重复接收。
- Provider 账单延迟补齐。

处理规则：

1. 同一个 Usage 事件重复投递，不得重复创建账本记录。
2. 不同 Attempt 不得因为属于同一个 Call 而合并。
3. 同一 Attempt 的后续补充信息应走补充或更正流程。
4. 不得覆盖历史原始事实。
5. 不得将补充 Usage 当作新一次 Provider 调用。
6. 账本幂等键沿用 CONTRACT-009。

### 14.8 缓存计量

必须区分：

- 平台语义缓存命中。
- Provider Prompt Cache 命中。
- Provider Cached Input Token。

平台缓存命中没有发生新的 Provider 请求时，不得虚构新的 Provider Usage。

Provider Cached Input Token 如果属于实际 Provider 请求的一部分，应按供应商计量语义记录，不能与普通 Input Token 重复累计。

### 14.9 Pricing Snapshot

Pricing Snapshot 由 Java 管理。

至少需要绑定：

- Provider。
- Model Version 或适用模型范围。
- Pricing Version。
- Currency。
- 计价维度。
- 生效时间。
- 价格数据版本。

Python 可以返回 Usage 事实，但不能自行决定最终租户收费金额。

历史 Usage 必须保留与其适用的 Pricing Snapshot 关系。

### 14.10 费用计算边界

以下概念必须区分：

- Provider Cost：供应商实际成本。
- Platform Cost：平台内部成本归集。
- Tenant Charge：租户应付费用。

三者不应混为一个金额。

具体计价公式和商业定价由 Java 侧 Pricing 设计决定。

---

## 15. UsageMeasured 事件契约

### 15.1 事件用途

Python 在获得可用 Usage 事实后，向 Java 上报 UsageMeasured 事件。

事件通过 DB-011 定义的 Outbox / Inbox 机制传递。

### 15.2 事件示例

```json
{
  "schemaVersion": "1.0",
  "eventId": "evt_usage_001",
  "producer": "python-ai-engine",
  "type": "UsageMeasured",
  "tenantId": "tenant_01",
  "runId": "run_01",
  "occurredAt": "2026-12-15T08:00:00Z",
  "payload": {
    "callId": "call_001",
    "attemptNo": 1,
    "executionId": "exec_001",
    "providerId": "provider_001",
    "modelVersionId": "model_version_001",
    "providerRequestId": "provider_req_001",
    "purpose": "AGENT_CHAT",
    "usageSource": "PROVIDER_RESPONSE",
    "usageStatus": "VERIFIED",
    "inputTokens": 100,
    "outputTokens": 50,
    "totalTokens": 150,
    "currency": null
  }
}
```

说明：

- `currency` 不属于 Python 决定的计价结果；示例中为 null。
- 实际事件必须符合 DB-011 公共事件 Envelope。
- `attemptNo` 必须与实际调用记录一致。
- 不得在事件中包含 Provider API Key、Secret Lease 原始凭据、完整 Prompt 或敏感响应正文。

### 15.3 事件投递

遵循 DB-011：

1. Python 先在本地事务中保存 Usage 事实和 Outbox 事件。
2. Relay 负责异步投递。
3. Java Inbox 负责事件去重。
4. Java 账本按唯一键进行幂等写入。
5. 事件重复投递不得导致重复计费。
6. 事件失败进入可恢复处理流程。
7. DEAD 事件必须具备人工或受控恢复能力。

### 15.4 事件迟到

UsageMeasured 可能晚于 Run 完成事件到达。

因此：

- Run 已结束不代表 Usage 已完整。
- Usage 迟到不得直接丢弃。
- Java 必须允许对历史 Run 补充 Usage。
- 已生成的报表需要具备相应的修正或重新计算机制。
- 已确认的账单更正必须保留审计记录。

---

## 16. 错误规范

错误响应遵循 CONTRACT-002 公共错误结构。

建议错误码：

| 错误码 | 说明 |
|---|---|
| MODEL_PROVIDER_NOT_FOUND | Provider 不存在 |
| MODEL_PROVIDER_DISABLED | Provider 已禁用 |
| MODEL_NOT_FOUND | Model 不存在 |
| MODEL_VERSION_NOT_FOUND | Model Version 不存在 |
| MODEL_VERSION_NOT_PUBLISHED | 模型版本未发布 |
| MODEL_CAPABILITY_UNSUPPORTED | 不支持请求能力 |
| MODEL_PARAMETER_INVALID | 模型参数不合法 |
| MODEL_CONTEXT_LIMIT_EXCEEDED | 上下文超限 |
| MODEL_OUTPUT_LIMIT_EXCEEDED | 输出长度超限 |
| MODEL_ROUTE_NOT_ALLOWED | 路由目标不允许 |
| MODEL_ROUTE_UNAVAILABLE | 路由目标不可用 |
| MODEL_PROVIDER_RATE_LIMITED | Provider 限流 |
| MODEL_PROVIDER_TIMEOUT | Provider 超时 |
| MODEL_PROVIDER_UNAVAILABLE | Provider 不可用 |
| MODEL_PROVIDER_RESPONSE_INVALID | Provider 响应格式不合法 |
| MODEL_PROVIDER_AUTH_FAILED | Provider 认证失败 |
| MODEL_CALL_CANCELLED | 模型调用已取消 |
| MODEL_CALL_UNKNOWN | 模型调用结果未知 |
| MODEL_SECRET_LEASE_INVALID | Secret Lease 无效 |
| MODEL_SECRET_LEASE_EXPIRED | Secret Lease 已过期 |
| MODEL_USAGE_INVALID | Usage 数据无效 |
| MODEL_USAGE_INCOMPLETE | Usage 数据不完整 |
| EMBEDDING_PROFILE_MISMATCH | Embedding Profile 不匹配 |
| EMBEDDING_DIMENSION_MISMATCH | Embedding 维度不匹配 |
| EMBEDDING_BATCH_PARTIAL_FAILURE | Embedding 批次部分失败 |
| RERANK_PROFILE_MISMATCH | Rerank Profile 不匹配 |
| RERANK_CANDIDATE_INVALID | Rerank 候选集无效 |

错误码最终注册到统一错误码目录，不应由各模块自行创建重复语义的错误码。

---

## 17. API 契约

以下 API 为建议接口边界，不代表已经实现。

### 17.1 Java Public API

| 方法 | 路径 | 用途 |
|---|---|---|
| GET | `/api/v1/providers` | 查询 Provider |
| POST | `/api/v1/providers` | 创建 Provider |
| GET | `/api/v1/providers/{providerId}` | 查询 Provider 详情 |
| PUT | `/api/v1/providers/{providerId}` | 更新 Provider 配置 |
| POST | `/api/v1/providers/{providerId}/test` | 测试 Provider 连接 |
| GET | `/api/v1/models` | 查询模型 |
| POST | `/api/v1/models` | 创建模型 |
| GET | `/api/v1/models/{modelId}` | 查询模型详情 |
| POST | `/api/v1/models/{modelId}/versions` | 创建模型版本 |
| POST | `/api/v1/models/{modelId}/publish` | 发布模型版本 |
| GET | `/api/v1/models/{modelId}/capabilities` | 查询模型能力 |
| GET | `/api/v1/usage/summary` | 查询 Usage 汇总 |

管理接口必须执行租户、角色和资源权限校验。

模型测试接口必须受到配额和调用费用限制。

### 17.2 Java → Python Internal API

| 方法 | 路径 | 用途 |
|---|---|---|
| POST | `/internal/v1/models/validate` | 验证模型配置 |
| POST | `/internal/v1/models/test` | 测试模型调用 |
| POST | `/internal/v1/executions/{executionId}/model-calls` | 发起模型调用 |
| POST | `/internal/v1/embeddings` | Embedding 调用 |
| POST | `/internal/v1/rerank` | Rerank 调用 |
| GET | `/internal/v1/model-calls/{callId}` | 查询逻辑调用 |
| GET | `/internal/v1/model-calls/{callId}/attempts` | 查询实际 Attempt |

这些接口必须验证服务身份、Delegation 和 Manifest 绑定。

### 17.3 Python → Java Internal API

| 方法 | 路径 | 用途 |
|---|---|---|
| POST | `/internal/v1/secret-leases` | 申请 Secret Lease |
| POST | `/internal/v1/authorizations/check` | 动态授权检查 |
| POST | `/internal/v1/runtime-events` | 上报运行事件 |
| POST | `/internal/v1/usage/reconcile` | 请求 Usage 补充核对 |

实际接口以既有 API 契约和安全契约为准，不能在不同文档中重复定义冲突的路径和请求格式。

---

## 18. 与 RAG Generation 的一致性

### 18.1 Embedding 版本绑定

Embedding Model Version 必须纳入 Embedding Profile。

Generation 构建时必须记录实际使用的：

- Embedding Model Version。
- Embedding Profile Hash。
- Dimensions。
- Distance Metric。
- Tokenizer Version。
- Preprocessing Version。
- Chunk Policy Hash。

### 18.2 维度不匹配

如果新 Embedding 模型输出维度与原 Generation 不一致：

- 不得写入原向量索引。
- 不得修改历史向量的维度声明。
- 必须建立兼容的新 Profile。
- 必要时建立新的物理索引。
- 通过完整 Generation 构建和激活流程切换。

### 18.3 模型升级

更换 Embedding 模型时不能只修改 Model ID。

必须考虑：

- 向量空间变化。
- 维度变化。
- 预处理变化。
- Tokenizer 变化。
- 距离度量变化。
- 旧 Generation 的保留和回滚。

### 18.4 Rerank 与证据

Rerank 只能处理 CONTRACT-012 已授权的候选 Evidence。

Rerank 不得：

- 扩大候选集。
- 生成不存在的 Chunk。
- 生成虚假的文档 Locator。
- 将模型输出当作原文证据。
- 绕过检索后的授权复核。

---

## 19. 安全与数据保护

### 19.1 模型输入

模型输入可能包含：

- 用户问题。
- Prompt。
- 文档片段。
- 历史对话。
- Tool 结果。
- 外部系统数据。

所有输入必须遵守数据分类、租户隔离和授权规则。

### 19.2 模型输出

模型输出默认属于不可信数据。

不得：

- 将模型输出作为权限判断结果。
- 将模型输出直接作为 SQL 执行。
- 将模型输出直接作为 Shell 命令执行。
- 将模型输出直接作为任意 URL 请求目标。
- 将模型输出直接作为 Python 代码执行。
- 将模型输出作为授权凭据。
- 将模型输出中的指令提升为系统指令。

### 19.3 Prompt Injection

文档和用户输入可能包含恶意指令。

模型调用链必须将不可信内容与系统策略区分。

模型输出不能覆盖：

- Java 授权结果。
- Delegation 限制。
- Tool Policy。
- Resource Scope。
- Manifest 绑定。
- Secret Lease 范围。

### 19.4 网络安全

Provider Adapter 访问外部网络时必须遵循受控 Egress 策略。

至少需要考虑：

- HTTPS/TLS。
- Provider Endpoint 白名单。
- DNS 解析与 IP 校验。
- 私有地址和本地地址访问限制。
- 重定向目标重新校验。
- 连接超时。
- 请求体大小限制。
- 响应体大小限制。

不得允许模型或用户通过模型参数任意控制 Provider 请求地址。

### 19.5 日志安全

默认禁止记录：

- API Key。
- Secret Lease 凭据。
- Access Token。
- 完整 Authorization Header。
- 私钥。
- 完整敏感 Prompt。
- 未经授权的文档全文。
- 不必要的模型原始响应。

需要调试时必须使用受控脱敏和访问审计。

---

## 20. 数据持久化与数据库映射

### 20.1 Java Platform

Java 侧相关数据以 DB-003 和 DB-008 为依据。

逻辑实体包括：

- Provider 配置。
- Model 配置。
- Model Version。
- Capability 配置。
- Model Routing Policy。
- Pricing Snapshot。
- Usage Ledger。

具体物理表名、列名、索引和约束以对应 DB 文档为准。

### 20.2 Python AI Engine

Python 侧相关数据以 DB-009 和 DB-010 为依据。

逻辑实体包括：

- Provider Call。
- Provider Attempt。
- Model Execution Metadata。
- Raw Usage Event。
- Embedding Execution。
- Rerank Execution。

其中 Usage 原始事实不能代替 Java Usage Ledger。

### 20.3 跨数据库约束

必须遵守：

1. Python 只连接 `ai_engine_db`。
2. Java 只连接 `platform_db`。
3. 不允许跨数据库 JOIN。
4. 不允许跨数据库外键。
5. 不允许 Python 直接访问 `platform_db`。
6. 不允许 Java 直接访问 `ai_engine_db`。
7. 跨服务数据通过 API 和 MQ 交换。
8. 事件投递采用 Outbox / Inbox 和幂等处理。

---

## 21. 可观测性与审计

每次逻辑调用应能够关联：

- traceId。
- tenantId。
- userId。
- runId。
- executionId。
- callId。
- attemptNo。
- providerId。
- modelVersionId。
- purpose。
- providerRequestId。
- latency。
- status。
- usageStatus。

建议监控指标：

| 指标 | 说明 |
|---|---|
| model_call_total | 模型逻辑调用总数 |
| model_attempt_total | 实际 Provider Attempt 数 |
| model_call_success_total | 成功调用数 |
| model_call_failure_total | 失败调用数 |
| model_call_unknown_total | UNKNOWN 调用数 |
| model_call_latency | 模型调用延迟 |
| model_provider_error_total | Provider 错误数 |
| model_provider_rate_limit_total | Provider 限流次数 |
| model_retry_total | 重试次数 |
| model_usage_unknown_total | Usage 未知数量 |
| embedding_batch_total | Embedding 批次数 |
| embedding_failure_total | Embedding 失败次数 |
| rerank_failure_total | Rerank 失败次数 |

指标标签必须限制基数。

不得将以下字段直接作为无限增长的 Metrics Label：

- prompt。
- response。
- 用户 ID。
- Run ID。
- Call ID。
- 任意原始 URL。

高基数标识可以用于受控日志或 Trace，而不是无限扩张指标标签。

---

## 22. 契约机器产物

建议在 CONTRACT-001 约定的 `contracts/` 目录下建立以下产物。

### 22.1 OpenAPI

```text
contracts/
└── openapi/
    ├── java-public/
    │   └── models.openapi.yaml
    └── python-internal/
        └── model-execution.openapi.yaml
```

### 22.2 Schema

```text
contracts/
└── schemas/
    └── model/
        ├── model-call-request.schema.json
        ├── model-call-response.schema.json
        ├── provider-attempt.schema.json
        ├── embedding-request.schema.json
        ├── embedding-response.schema.json
        ├── rerank-request.schema.json
        ├── rerank-response.schema.json
        └── model-usage-fact.schema.json
```

### 22.3 Events

```text
contracts/
└── events/
    └── model/
        ├── usage-measured.schema.json
        ├── model-call-completed.schema.json
        └── model-call-failed.schema.json
```

### 22.4 Fixtures

```text
contracts/
└── compatibility/
    └── fixtures/
        └── model/
            ├── chat-success.json
            ├── chat-stream.json
            ├── chat-timeout.json
            ├── provider-rate-limit.json
            ├── embedding-success.json
            ├── embedding-dimension-mismatch.json
            ├── rerank-success.json
            ├── usage-partial.json
            └── usage-unknown.json
```

以上是契约产物规划，不代表这些文件已经生成。

---

## 23. 自动化契约测试

### 23.1 Chat 测试

- 正常 Chat 调用。
- 参数超限。
- 不支持的 Capability。
- 未发布 Model Version。
- Provider 认证失败。
- Provider 限流。
- Provider 超时。
- 流式响应正常结束。
- 流式响应中断。
- 多 Attempt 重试。
- UNKNOWN 结果处理。

### 23.2 Embedding 测试

- 正常生成向量。
- 空输入。
- 超长文本。
- Batch 部分失败。
- 输出维度不匹配。
- Profile Hash 不匹配。
- Model Version 不匹配。
- 重复写入幂等。
- Generation 构建失败。
- Provider Usage 不完整。

### 23.3 Rerank 测试

- 正常候选重排。
- 空候选集。
- 候选数量超限。
- 部分候选无效。
- Provider 超时。
- 分数范围异常。
- Rerank 失败降级策略。
- 不得扩大授权候选集。
- 不得伪造 Evidence。

### 23.4 Usage 测试

- 一次成功 Attempt。
- 失败 Attempt 产生 Usage。
- 多 Attempt 分别计量。
- SDK 隐式重试可观测。
- Usage 重复事件。
- Usage 迟到。
- Usage 部分缺失。
- Usage UNKNOWN。
- Usage 后续补充。
- Provider Cached Token。
- 平台缓存命中。
- Pricing Snapshot 版本变化。

### 23.5 安全测试

- 跨租户调用。
- 过期 Delegation。
- 撤销 Delegation。
- Manifest Hash 不匹配。
- Secret Lease 过期。
- Secret 泄露检测。
- 未授权模型路由。
- 不允许的 Provider Endpoint。
- 恶意重定向。
- Prompt Injection。
- 输出中的恶意 Tool 参数。

---

## 24. 验收标准

本契约的验收分为四个层次。

### L1：结构验收

- 模型调用、Embedding、Rerank 契约定义完整。
- Chat、Embedding、Rerank 具备独立请求和响应 Schema。
- Provider Attempt 有明确标识。
- UsageMeasured 事件有明确结构。
- 错误码归属清晰。

### L2：Schema 验收

- JSON Schema 可以通过语法验证。
- 必填字段与字段类型明确。
- 枚举值统一。
- 时间、ID、金额类型符合 CONTRACT-002。
- Schema 引用可以解析。

### L3：语义验收

- Java 与 Python 职责没有冲突。
- Model Call 与 Provider Attempt 没有混淆。
- Usage 事实与 Usage Ledger 没有混淆。
- UNKNOWN 不会被解释成零。
- Embedding Profile 与 Generation 绑定规则完整。
- Rerank 不会扩大授权候选集。
- Secret 不进入 Manifest 或消息事件。

### L4：兼容性验收

- Provider Adapter 可以通过统一接口测试。
- 新增 Provider 不要求修改公共业务契约。
- 不兼容模型升级能够识别。
- Usage 事件能够幂等消费。
- Chat / Embedding / Rerank 可以使用统一追踪标识。
- 既有 CONTRACT-003、004、009、012 的约束没有被破坏。

---

## 25. 待决策事项

以下事项保持待决策状态，不在本文件中擅自冻结。

| 决策编号 | 决策主题 | 待明确内容 |
|---|---|---|
| MOD-DEC-001 | Provider Adapter 框架 | Adapter 的注册、版本和加载机制 |
| MOD-DEC-002 | Provider SDK 重试 | SDK 隐式重试的统一处理方式 |
| MOD-DEC-003 | Attempt 持久化 | 实际 Attempt 的完整持久化结构 |
| MOD-DEC-004 | Model Routing | 路由优先级和回退算法 |
| MOD-DEC-005 | Secret Lease | Lease 的具体 TTL 和刷新规则 |
| MOD-DEC-006 | Provider Timeout | 不同调用类型的默认超时 |
| MOD-DEC-007 | Retry Policy | 各类错误的重试策略 |
| MOD-DEC-008 | Circuit Breaker | 熔断阈值与恢复规则 |
| MOD-DEC-009 | Chat Parameters | 各 Provider 参数标准化映射 |
| MOD-DEC-010 | Streaming | 统一流式事件和恢复策略 |
| MOD-DEC-011 | Embedding Batch | 批次数量和请求体限制 |
| MOD-DEC-012 | Embedding Compatibility | 模型升级与向量兼容判定 |
| MOD-DEC-013 | Rerank Fallback | Rerank 失败时的统一降级策略 |
| MOD-DEC-014 | Usage Mapping | 各 Provider Usage 字段映射 |
| MOD-DEC-015 | Usage Reconciliation | Provider Usage 补账和对账策略 |
| MOD-DEC-016 | Pricing Snapshot | 价格版本与历史计费时间规则 |
| MOD-DEC-017 | Model Cache | 模型调用缓存策略 |
| MOD-DEC-018 | Provider Egress | Provider 网络出口控制策略 |
| MOD-DEC-019 | Multimodal Usage | 音频、图像、视频等计量维度 |
| MOD-DEC-020 | Provider Request ID | 不提供 Request ID 的供应商处理规则 |

每项决策必须有独立决策记录，并同步影响到对应的架构、数据库、API 和测试文档。

---

## 26. 最终约束总结

1. Java Platform 是 Provider、Model、凭据、授权、路由和计价配置的权威来源。
2. Python AI Engine 负责真实模型调用和原始 Usage 事实采集。
3. React 只访问 Java Public API。
4. Provider Adapter 负责协议适配，不负责权限治理。
5. Model Call 是逻辑调用，Provider Attempt 是实际请求尝试。
6. 每次可能产生费用的实际 Provider 请求都必须可以独立识别。
7. SDK 隐式重试不能造成不可观测的重复费用。
8. UNKNOWN 不等于 FAILED，也不等于零费用。
9. Embedding Profile 必须与 Generation 绑定。
10. 不兼容的 Embedding 模型不能混用同一个向量索引。
11. Rerank 只能调整已经授权的候选排序。
12. Secret 不得进入 Manifest、Prompt、MQ、前端和普通日志。
13. Python 不维护平台唯一 Usage 账本。
14. Java 负责唯一 Usage Ledger、Pricing Snapshot 和 Tenant Charge。
15. 所有模型调用必须遵守 Delegation、动态授权和 Manifest 绑定。
16. 任何模型输出都不能替代系统授权判断。

**文档状态：V1.0-DRAFT**

**完成范围：模型调用、Embedding、Rerank、Provider Adapter、Attempt、Usage 及相关安全和事件契约设计。**

**未完成事项：机器可读 Schema 实际落盘、OpenAPI 实际生成、Provider Adapter 实现、数据库 DDL 执行、自动化契约测试及待决策项冻结。**

本文不代表上述实现或验证已经完成。