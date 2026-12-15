# CONTRACT-004：Manifest 与执行配置快照契约

**版本：** V1.0-DRAFT  
**所属阶段：** 07-接口与事件契约  
**所属项目：** Enterprise AI Agent / RAG Platform  
**适用系统：** Java Platform、Python AI Engine  
**契约类型：** 执行配置快照、安全绑定与版本一致性契约  
**状态：** DRAFT  
**上游文档：** PRD、ARCH-001～ARCH-013、DB-001～DB-012、CONTRACT-001～CONTRACT-003  
**下游文档：** API-007、API-008、API-010、API-011、API-012、API-014

---

## 1. 文档目的

本契约定义 Enterprise AI Agent / RAG Platform 中 Manifest 的数据结构、生成规则、版本引用、内容完整性校验和运行时使用规则。

Manifest 是 Java Platform 在创建 Run 时生成的不可变执行配置快照。

Python AI Engine 接收 Manifest 后，根据快照中记录的配置版本和资源引用执行任务，不得在执行过程中自行读取最新配置并替换原始配置。

本契约解决以下问题：

1. Agent 发布后配置发生变化，已创建的 Run 是否受影响。
2. Prompt、Model、Tool、Workflow 等配置如何绑定具体版本。
3. Python AI Engine 如何确认收到的 Manifest 未被篡改。
4. Delegation 如何绑定到特定 Manifest。
5. 知识库 Generation 更新后，正在运行的任务如何保持版本一致。
6. 配置删除、停用或过期后，历史 Run 是否仍然可以恢复。
7. 如何区分不可变配置快照与动态授权状态。

### 1.1 核心原则

| 原则 | 约束 |
|---|---|
| Java 是配置权威 | Manifest 由 Java Platform 生成并管理 |
| Python 是执行方 | Python 根据 Manifest 执行，不自行替换配置 |
| 配置版本固定 | Run 创建后绑定具体配置版本 |
| Manifest 不可变 | 创建成功后不得原地修改 |
| 内容可校验 | 使用规范化内容计算 SHA-256 |
| 不包含密钥 | 仅允许记录 Secret Reference |
| 授权动态检查 | 不得将 Manifest 当作授权凭证 |
| 运行可恢复 | 历史 Run 所需配置版本应按保留策略保存 |

---

## 2. Manifest 的职责边界

### 2.1 Manifest 定义

Manifest 是一个 Run 执行所需要的配置快照。

它记录：

- 租户与 Run 身份。
- Agent 和 Workflow 的具体版本。
- Prompt 模板及版本。
- Model、Provider 和模型路由配置版本。
- Tool 定义、绑定关系与策略版本。
- Knowledge Base、Document、Generation 引用。
- 执行参数和上下文配置。
- 配置 Schema 版本。
- 版本引用和内容 Hash。

Manifest 不记录执行过程中不断变化的授权结论、审批结果、密钥明文和实时运行状态。

### 2.2 Manifest 与相关对象的关系

| 对象 | 职责 | 是否不可变 |
|---|---|---|
| Agent Definition | Agent 管理定义 | 取决于版本模型 |
| AgentVersion | 已发布 Agent 配置版本 | 是 |
| WorkflowVersion | 已发布 Workflow 版本 | 是 |
| PromptVersion | Prompt 发布版本 | 是 |
| ModelConfigVersion | 模型配置版本 | 是 |
| ToolVersion | Tool 定义版本 | 是 |
| Knowledge Generation | 知识库索引构建版本 | 激活后按版本管理 |
| Manifest | 单次 Run 的配置快照 | 是 |
| Authorization Context | 当前授权检查结果 | 否 |
| Delegation | Run 执行委托凭证 | 有效期内使用，可撤销 |
| Execution | Python 实际执行记录 | 按执行生命周期变化 |

### 2.3 Manifest 不负责的内容

Manifest 不承担以下职责：

1. 用户身份认证。
2. 用户实时权限判断。
3. Tenant ACL 实时校验。
4. 高风险操作审批。
5. Secret 明文传递。
6. Run 执行状态管理。
7. Provider 实际调用结果记录。
8. Usage 计量与最终计费。

上述职责分别由 Java Platform、Delegation、安全授权服务和 Python AI Engine 执行记录机制承担。

---

## 3. Manifest 生成流程

### 3.1 生成主体

Java Platform 是唯一允许正式生成和签发 Manifest 的系统。

Python AI Engine 不得自行创建具有平台授权效力的 Manifest。

### 3.2 生成流程

1. React 请求 Java Public API 创建 Run。
2. Java 验证用户身份和租户上下文。
3. Java 检查 Agent、Workflow、Prompt、Model 等配置的可用版本。
4. Java 检查创建 Run 所需的当前授权。
5. Java 解析配置依赖关系。
6. Java 生成 Manifest。
7. Java 对 Manifest 进行规范化处理。
8. Java 计算 Manifest SHA-256 Hash。
9. Java 持久化 Manifest 及其 Hash。
10. Java 签发绑定该 Hash 的 Delegation。
11. Java 将 Run 创建命令发送给 Python AI Engine。
12. Python 验证 Manifest、Hash、Delegation 绑定关系。
13. Python 执行 Manifest 中指定的配置版本。

### 3.3 流程约束

- Manifest 必须先持久化，再发送执行命令。
- Manifest Hash 必须在 Delegation 签发前确定。
- Delegation 的 `manifestHash` 必须与 Manifest 实际 Hash 一致。
- Python 必须拒绝 Hash 不一致的 Manifest。
- Python 必须拒绝绑定其他 Run 或 Tenant 的 Manifest。
- Manifest 验证失败不得进入实际执行阶段。

---

## 4. Manifest 顶层数据结构

### 4.1 顶层字段

Manifest 采用 JSON 数据结构。

建议结构如下：

```json
{
  "manifestSchemaVersion": "1.0",
  "manifestId": "string",
  "manifestVersion": 1,
  "createdAt": "2026-12-15T08:00:00Z",

  "identity": {},
  "agent": {},
  "workflow": {},
  "prompts": [],
  "models": [],
  "tools": [],
  "knowledge": [],
  "execution": {},
  "configurationReferences": [],
  "integrity": {}
}
```

以上是 V1.0-DRAFT 的建议结构，具体字段约束以最终 JSON Schema 为准。

### 4.2 字段说明

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| manifestSchemaVersion | string | 是 | Manifest Schema 版本 |
| manifestId | string | 是 | Manifest 唯一标识 |
| manifestVersion | integer | 是 | Manifest 自身版本 |
| createdAt | datetime | 是 | 创建时间，UTC |
| identity | object | 是 | Tenant、Run、User 标识 |
| agent | object | 是 | Agent 版本引用 |
| workflow | object | 否 | Workflow 版本引用 |
| prompts | array | 是 | Prompt 版本引用 |
| models | array | 是 | Model 配置引用 |
| tools | array | 是 | Tool 定义及绑定引用 |
| knowledge | array | 是 | 知识库和 Generation 引用 |
| execution | object | 是 | 执行参数快照 |
| configurationReferences | array | 是 | 完整配置依赖清单 |
| integrity | object | 是 | Hash 与规范化信息 |

---

## 5. Identity 身份绑定

### 5.1 数据结构

```json
{
  "identity": {
    "tenantId": "10001",
    "runId": "20001",
    "userId": "30001",
    "conversationId": "40001",
    "agentId": "50001"
  }
}
```

### 5.2 字段约束

| 字段 | 说明 |
|---|---|
| tenantId | Run 所属租户 |
| runId | 本次执行唯一标识 |
| userId | 发起 Run 的用户 |
| conversationId | 所属会话，可为空 |
| agentId | Agent 唯一标识 |

所有 ID 使用字符串，不使用 JSON 数字承载可能超过 JavaScript 安全整数范围的标识。

### 5.3 身份一致性

以下字段必须保持一致：

- Manifest.identity.tenantId = Delegation.tenantId
- Manifest.identity.runId = Delegation.runId
- Manifest.identity.userId = Delegation.userId
- Manifest.integrity.manifestHash = Delegation.manifestHash

Python 必须执行一致性校验。

注意：Manifest 中记录 User ID 只用于执行上下文绑定，不代表 Python 获得独立的用户认证或授权能力。

---

## 6. Agent 配置快照

### 6.1 数据结构

```json
{
  "agent": {
    "agentId": "50001",
    "agentVersionId": "51001",
    "version": "1.0.0",
    "contentHash": "sha256:...",
    "configSchemaVersion": "1.0",
    "publishedAt": "2026-12-15T07:00:00Z"
  }
}
```

### 6.2 约束

1. 必须引用已发布的 AgentVersion。
2. 不允许仅引用 Agent 当前配置。
3. 必须记录具体版本标识。
4. 必须记录版本内容 Hash。
5. Agent 发布后，历史版本不得原地修改。
6. 新版本发布不得改变已创建 Run 的 Manifest。

### 6.3 Agent 版本依赖

AgentVersion 可以依赖：

- PromptVersion。
- ModelConfigVersion。
- ToolVersion。
- WorkflowVersion。
- Knowledge Base / Generation。
- Context 配置。
- Memory 配置。

这些依赖必须进入 Manifest 的完整依赖清单。

---

## 7. Workflow 配置快照

### 7.1 数据结构

```json
{
  "workflow": {
    "workflowId": "60001",
    "workflowVersionId": "61001",
    "version": "1.0.0",
    "contentHash": "sha256:...",
    "graphSchemaVersion": "1.0"
  }
}
```

### 7.2 约束

1. Workflow 必须引用确定的版本。
2. Workflow 图结构必须具备内容 Hash。
3. Node、Edge、Condition 和执行策略应纳入版本内容。
4. Workflow 引用的 Tool、Prompt、Model 必须进入依赖清单。
5. 不允许执行过程中自动切换至最新 WorkflowVersion。

### 7.3 Workflow 动态数据

以下数据不属于 Workflow 静态配置：

- Node 实际执行状态。
- Node 输出。
- Retry 次数。
- Runtime Checkpoint。
- 临时上下文。
- 外部服务调用结果。

这些信息属于 Python Execution、Step、Attempt 和 Checkpoint 记录。

---

## 8. Prompt 配置快照

### 8.1 数据结构

```json
{
  "prompts": [
    {
      "promptId": "70001",
      "promptVersionId": "71001",
      "version": "2.0.0",
      "contentHash": "sha256:...",
      "configSchemaVersion": "1.0",
      "resolvedVariablesHash": "sha256:..."
    }
  ]
}
```

### 8.2 必须固定的内容

- Prompt 模板版本。
- System Prompt 内容版本。
- Template 变量定义版本。
- 模板渲染规则版本。
- 与该 Run 相关的非敏感变量快照或受控引用。
- 最终渲染内容的 Hash。

### 8.3 变量处理规则

Prompt 变量分为三类：

| 类型 | 处理方式 |
|---|---|
| 静态配置变量 | 纳入 Manifest 快照 |
| Run 创建时确定的业务变量 | 根据敏感等级保存快照或受控引用 |
| 执行期间动态生成变量 | 作为 Runtime Input 管理 |

敏感变量不得因为进入 Manifest 而绕过 Secret 管理机制。

如果某个 Prompt 变量属于密钥、访问令牌或密码，Manifest 只能记录受控 Secret Reference，不得保存明文。

### 8.4 渲染一致性

Python 应根据固定 PromptVersion 和约定的变量输入执行渲染。

如果平台采用预渲染 Prompt，则必须明确预渲染内容的保存位置、访问控制和 Hash 计算规则。

V1.0-DRAFT 建议同时保留：

- PromptVersion 引用。
- 变量快照或受控引用。
- 最终渲染内容 Hash。

具体采用 Python 渲染还是 Java 预渲染，属于待确认的实现决策。

---

## 9. Model 与 Provider 配置快照

### 9.1 数据结构

```json
{
  "models": [
    {
      "modelConfigId": "80001",
      "modelConfigVersionId": "81001",
      "providerConfigId": "82001",
      "providerConfigVersionId": "83001",
      "logicalModelCode": "default-chat",
      "providerCode": "provider-a",
      "modelCode": "model-x",
      "configSchemaVersion": "1.0",
      "contentHash": "sha256:...",
      "routingPolicyVersionId": "84001"
    }
  ]
}
```

### 9.2 必须固定的配置

- ModelConfigVersion。
- ProviderConfigVersion。
- 模型标识。
- 模型能力声明版本。
- 参数配置版本。
- 路由策略版本。
- 超时和重试策略版本。
- Rerank / Embedding 配置版本（适用时）。

### 9.3 密钥约束

Manifest 禁止出现：

- API Key 明文。
- Provider Secret 明文。
- OAuth Refresh Token。
- 数据库密码。
- 永久访问令牌。

允许出现：

```json
{
  "secretReferences": [
    {
      "secretRefId": "secret-ref-001",
      "purpose": "provider-auth"
    }
  ]
}
```

Secret Reference 只标识需要使用的受控密钥资源，不直接授予访问权限。

Python 需要通过受控 Secret Lease 机制获取短期使用权限。实际获取过程仍需执行身份、租户、Run 和授权校验。

### 9.4 模型路由变化

Run 创建后，Manifest 固定路由策略版本。

是否允许同一个固定策略版本内部根据实时健康状态选择不同 Provider，必须由路由策略明确规定。

建议区分：

- 静态路由规则：纳入 Manifest。
- 运行时健康状态：不纳入 Manifest。
- 实际选择的 Provider 和 Model：记录在 Python Attempt。
- 实际调用参数：按执行审计要求记录。

不能因为某个 Provider 临时不可用，就无记录地修改 Manifest 或切换到未授权的模型。

---

## 10. Tool 配置快照

### 10.1 数据结构

```json
{
  "tools": [
    {
      "toolId": "90001",
      "toolVersionId": "91001",
      "toolBindingId": "92001",
      "toolPolicyVersionId": "93001",
      "inputSchemaHash": "sha256:...",
      "outputSchemaHash": "sha256:...",
      "configSchemaVersion": "1.0",
      "contentHash": "sha256:..."
    }
  ]
}
```

### 10.2 固定内容

- Tool 定义版本。
- Agent 与 Tool 绑定关系。
- Input Schema。
- Output Schema。
- 参数映射规则。
- 执行超时。
- Retry 策略。
- 网络访问策略版本。
- 资源范围策略版本。
- Tool 风险分类。
- 幂等性声明。

### 10.3 Tool 授权边界

Manifest 中的 Tool Binding 仅代表该 AgentVersion 配置了对应 Tool。

它不代表用户在执行时一定有权调用该 Tool。

实际权限必须同时满足：

1. 当前用户授权。
2. AgentVersion Tool Binding。
3. Tool 当前策略。
4. Delegation.allowedActions。
5. Delegation.resourceScopes。
6. 当前资源 ACL。
7. 必要的审批要求。

任何一项不满足，都必须拒绝执行。

### 10.4 Tool 配置升级

Tool 新版本发布后：

- 新 Run 可以使用新版本。
- 已创建 Run 继续使用原版本。
- 原版本必须在其保留期限内可读取。
- 不允许静默升级已创建 Run 的 Tool。

---

## 11. Knowledge 与 RAG 配置快照

### 11.1 数据结构

```json
{
  "knowledge": [
    {
      "knowledgeBaseId": "100001",
      "knowledgeBaseVersionId": "100101",
      "generationId": "100201",
      "embeddingConfigVersionId": "100301",
      "retrievalConfigVersionId": "100401",
      "rerankConfigVersionId": "100501",
      "contentHash": "sha256:..."
    }
  ]
}
```

### 11.2 必须固定的内容

- Knowledge Base 标识。
- Knowledge Base 配置版本。
- Generation 标识。
- Embedding 配置版本。
- Retrieval 配置版本。
- Rerank 配置版本（如使用）。
- Chunking 配置版本（如与索引版本相关）。
- 查询策略版本。

### 11.3 Generation 规则

Manifest 必须明确引用具体 Generation。

禁止只引用：

```json
{
  "knowledgeBaseId": "100001",
  "generation": "latest"
}
```

因为 `latest` 会随着索引更新而变化，无法保证执行一致性。

建议使用：

```json
{
  "knowledgeBaseId": "100001",
  "generationId": "100201"
}
```

### 11.4 ACL 不冻结原则

Manifest 固定 Generation，不冻结资源授权。

每次 RAG 检索仍必须校验：

- Tenant。
- 用户当前 ACL。
- Document 当前访问状态。
- Document Version。
- Generation 是否仍可用。
- 当前资源授权策略。

必须在 ANN 检索前应用 Tenant、ACL、Generation 和 Document Version 过滤条件，并在结果输出前进行必要的授权复核。

如果 Document 被撤销访问或删除，即使历史 Manifest 引用了该 Document 所在的 Generation，也不能因此继续向用户暴露受保护内容。

### 11.5 Generation 生命周期

Generation 的物理保留与逻辑可访问性应分开管理。

- 历史 Run 可以保留 Generation 引用。
- Generation 被标记为不可访问时，Python 必须拒绝使用。
- Generation 已物理清理时，Run 不得自动切换到最新 Generation。
- 恢复任务应明确返回资源不可用错误，或进入受控恢复流程。

---

## 12. Execution 配置快照

### 12.1 数据结构

```json
{
  "execution": {
    "timeoutSeconds": 1800,
    "maxSteps": 100,
    "maxRetries": 3,
    "maxConcurrentToolCalls": 5,
    "memoryConfigVersionId": "110001",
    "contextConfigVersionId": "110101",
    "streamingEnabled": true,
    "configSchemaVersion": "1.0"
  }
}
```

### 12.2 配置分类

| 配置 | 是否进入 Manifest | 说明 |
|---|---|---|
| Run 超时 | 是 | 固定执行约束 |
| 最大 Step 数 | 是 | 固定执行约束 |
| 最大 Retry 数 | 是 | 固定执行约束 |
| Tool 并发上限 | 是 | 固定执行约束 |
| Context 策略 | 是 | 固定策略版本 |
| Memory 策略 | 是 | 固定策略版本 |
| Trace ID | 否 | 请求追踪信息 |
| 当前执行进度 | 否 | Runtime 状态 |
| 当前授权结果 | 否 | 动态授权上下文 |
| 当前审批结果 | 否 | 独立审批记录 |
| Worker 实例 ID | 否 | 执行基础设施信息 |

### 12.3 运行时安全限制

Manifest 中的执行参数不能突破平台安全上限。

例如：

- 最大并发不能超过系统级限制。
- 超时时间不能超过平台允许的最大值。
- Tool 网络访问不能突破当前安全策略。
- 资源使用量不能突破租户配额。

如果系统级限制发生变化，应按照明确的安全策略处理，不得把配置变化伪装成 Manifest 内容变化。

---

## 13. Configuration References 完整依赖清单

### 13.1 设计目的

Manifest 不能只记录 AgentVersion，而忽略其间接依赖。

必须能够回答：

> 这个 Run 实际依赖了哪些配置版本？这些配置版本的内容是否与创建 Run 时一致？

因此增加 `configurationReferences` 统一记录依赖。

### 13.2 数据结构

```json
{
  "configurationReferences": [
    {
      "resourceType": "AGENT_VERSION",
      "resourceId": "50001",
      "versionId": "51001",
      "contentHash": "sha256:...",
      "schemaVersion": "1.0"
    },
    {
      "resourceType": "PROMPT_VERSION",
      "resourceId": "70001",
      "versionId": "71001",
      "contentHash": "sha256:...",
      "schemaVersion": "1.0"
    },
    {
      "resourceType": "MODEL_CONFIG_VERSION",
      "resourceId": "80001",
      "versionId": "81001",
      "contentHash": "sha256:...",
      "schemaVersion": "1.0"
    }
  ]
}
```

### 13.3 resourceType 建议枚举

| 类型 | 说明 |
|---|---|
| AGENT_VERSION | Agent 版本 |
| WORKFLOW_VERSION | Workflow 版本 |
| PROMPT_VERSION | Prompt 版本 |
| MODEL_CONFIG_VERSION | 模型配置版本 |
| PROVIDER_CONFIG_VERSION | Provider 配置版本 |
| MODEL_ROUTING_VERSION | 模型路由版本 |
| TOOL_VERSION | Tool 版本 |
| TOOL_POLICY_VERSION | Tool 策略版本 |
| TOOL_BINDING_VERSION | Tool 绑定版本 |
| KB_CONFIG_VERSION | 知识库配置版本 |
| KNOWLEDGE_GENERATION | 知识库 Generation |
| EMBEDDING_CONFIG_VERSION | Embedding 配置版本 |
| RETRIEVAL_CONFIG_VERSION | 检索配置版本 |
| RERANK_CONFIG_VERSION | Rerank 配置版本 |
| CONTEXT_CONFIG_VERSION | 上下文配置版本 |
| MEMORY_CONFIG_VERSION | Memory 配置版本 |

### 13.4 完整性要求

1. 所有执行依赖必须可追溯。
2. 不允许存在未记录的隐式配置依赖。
3. 同一资源版本不得出现互相冲突的 Hash。
4. 引用必须能定位到对应配置版本。
5. 引用资源的 Schema 版本必须明确。
6. 不允许使用模糊的 `latest`、`current` 等版本标识。

---

## 14. Manifest Hash 与规范化规则

### 14.1 Hash 目的

Manifest Hash 用于：

- 检查 Manifest 内容完整性。
- 绑定 Delegation。
- 识别配置快照。
- 防止不同执行节点使用不同配置。
- 支持审计和问题追踪。

### 14.2 Hash 算法

V1.0-DRAFT 建议采用 SHA-256。

Hash 输出格式：

```text
sha256:<64位十六进制字符串>
```

### 14.3 规范化要求

不能直接依赖任意 JSON 序列化结果计算 Hash。

必须先执行确定性规范化。

建议采用 RFC 8785 JSON Canonicalization Scheme（JCS）作为规范化候选方案。

规范化应保证：

- 对象属性顺序确定。
- 字符串编码一致。
- 数字序列化规则一致。
- 不允许 NaN 和 Infinity。
- 不允许重复 JSON 属性名。
- 时间统一为 UTC ISO 8601 格式。
- ID 统一使用字符串。
- 不得在规范化过程中擅自改变数组顺序。

数组顺序必须由对应 Schema 定义：有序数组保留业务顺序；无序集合应在 Hash 前按明确的稳定键排序。

### 14.4 Hash 计算范围

Hash 输入为 Manifest 中除 `integrity` 外的全部字段。

建议结构：

```json
{
  "integrity": {
    "canonicalization": "RFC8785",
    "canonicalizationVersion": "1",
    "hashAlgorithm": "SHA-256",
    "manifestHash": "sha256:..."
  }
}
```

计算逻辑：

1. 取 Manifest 全部业务字段。
2. 排除 `integrity`。
3. 按约定的规范化标准生成 Canonical JSON。
4. 对 Canonical JSON 的 UTF-8 字节计算 SHA-256。
5. 将结果写入 `integrity.manifestHash`。

禁止将 `manifestHash` 本身纳入自身 Hash 输入。

### 14.5 Hash 与签名的区别

SHA-256 只能证明内容摘要一致，不能单独证明 Manifest 的来源可信。

Manifest 的可信来源还必须依赖：

- Java 服务身份。
- 服务间安全通信。
- Delegation 签名验证。
- Tenant、Run、Manifest Hash 绑定验证。

是否对 Manifest 单独增加数字签名，属于待确认安全决策。

---

## 15. Delegation 绑定规则

### 15.1 绑定字段

CONTRACT-003 定义的 Delegation 必须包含：

```json
{
  "runId": "20001",
  "tenantId": "10001",
  "userId": "30001",
  "manifestHash": "sha256:...",
  "allowedActions": [
    "model.invoke",
    "knowledge.retrieve",
    "tool.execute"
  ],
  "resourceScopes": []
}
```

### 15.2 强制校验

Python AI Engine 收到请求后必须检查：

1. Delegation 签名是否有效。
2. Issuer 是否可信。
3. Audience 是否匹配。
4. Delegation 是否过期。
5. Delegation 是否已撤销。
6. Tenant 是否一致。
7. User 是否一致。
8. Run 是否一致。
9. Manifest Hash 是否一致。
10. Action 是否允许。
11. Resource Scope 是否允许。

### 15.3 Manifest Hash 不等于授权

Manifest Hash 只证明配置快照身份。

即使 Manifest Hash 完全一致，也不能跳过：

- 当前用户授权检查。
- 当前 Tenant ACL 检查。
- 当前资源可访问性检查。
- Tool 风险策略检查。
- 高风险操作审批。

---

## 16. Manifest 与动态授权分离

### 16.1 两类数据的区别

| 维度 | Manifest | Authorization Context |
|---|---|---|
| 主要目的 | 固化配置 | 表达当前授权判断 |
| 产生主体 | Java Platform | Java 授权服务 |
| 数据性质 | 不可变 | 动态 |
| 是否可更新 | 不可原地修改 | 可以重新评估 |
| 是否包含 ACL 快照作为最终依据 | 否 | 可包含评估结果 |
| 是否决定当前能否执行 | 否 | 是 |
| 是否绑定 Run | 是 | 是 |
| 是否绑定 Manifest Hash | 是 | 是 |

### 16.2 必须动态检查的场景

- Run 启动。
- Model 调用。
- RAG 检索。
- Tool 执行。
- 高风险外部操作。
- 人工审批恢复。
- 长时间等待后恢复。
- Delegation 续期。
- 资源 ACL 发生变化后。
- 用户或租户权限撤销后。

### 16.3 Fail Closed

Java 授权服务不可用时：

- 不得默认 ALLOW。
- 不得使用无限期缓存授权结果。
- 不得将 Manifest 中的配置引用当作授权依据。
- 受保护操作必须拒绝或暂停。
- 应记录明确的授权不可用错误。

---

## 17. Manifest 生命周期

### 17.1 生命周期状态

建议定义：

| 状态 | 说明 |
|---|---|
| CREATED | 已创建 |
| VALIDATED | 已完成结构和引用校验 |
| ACTIVE | 已被 Run 使用 |
| RETAINED | Run 结束后保留 |
| EXPIRED | 超过保留期限 |
| PURGED | 已清理 |

上述状态用于生命周期管理，不允许通过修改 Manifest 业务内容改变状态。

Manifest 状态记录应与 Manifest 不可变内容分开管理。

### 17.2 版本变化

当 Agent、Prompt、Model、Tool 或 Workflow 发布新版本时：

- 新 Run 可以引用新版本。
- 旧 Run 继续引用旧版本。
- 旧 Manifest 不得被自动更新。
- 旧配置版本应按保留策略管理。
- 如果旧版本已无法恢复，必须明确失败原因。

### 17.3 配置删除

配置删除不得直接导致历史 Run 的配置快照被静默替换。

建议：

1. 配置进入停用或删除申请状态。
2. 检查是否仍被活动 Run 引用。
3. 根据保留策略阻止过早物理清理。
4. 保留必要的版本元数据和内容 Hash。
5. 满足清理条件后执行受控删除。

如果涉及法律删除、租户数据删除或安全撤销要求，应优先执行访问撤销。历史 Manifest 保留不能成为继续访问被删除资源的理由。

---

## 18. Run 恢复与 Manifest 一致性

### 18.1 恢复原则

Run 恢复必须使用创建时的 Manifest。

不允许：

- 自动获取 Agent 最新版本。
- 自动获取 Prompt 最新版本。
- 自动获取 Model 最新版本。
- 自动获取 Tool 最新版本。
- 自动获取最新 Generation。
- 静默改变执行参数。

### 18.2 恢复前校验

Python 必须检查：

1. Manifest 是否存在。
2. Manifest Hash 是否匹配。
3. Manifest Schema 是否受支持。
4. 所有必需配置版本是否可读取。
5. 资源是否仍然可访问。
6. Delegation 是否有效。
7. 当前授权是否允许恢复。
8. Checkpoint 与 Run 是否匹配。

### 18.3 恢复失败分类

| 情况 | 处理 |
|---|---|
| Manifest 不存在 | 拒绝恢复 |
| Hash 不一致 | 安全错误，拒绝恢复 |
| Schema 不支持 | 拒绝恢复，进入兼容性处理 |
| AgentVersion 不存在 | 配置依赖错误 |
| PromptVersion 不存在 | 配置依赖错误 |
| Model 配置不可用 | 按明确策略暂停或失败 |
| Generation 已删除 | 不得切换到最新 Generation |
| 用户授权撤销 | 拒绝恢复 |
| Delegation 过期 | 重新申请合法 Delegation |
| 外部副作用结果 UNKNOWN | 不得盲目重放 |

### 18.4 版本兼容性

Manifest Schema 升级不得破坏历史 Manifest 的可读取性。

建议：

- Python 支持明确声明的 Schema 版本范围。
- 对不兼容升级制定迁移或兼容读取策略。
- 历史 Manifest 不得被静默重写。
- 迁移产生的新对象必须保留原始 Manifest 的身份和来源关系。
- 兼容性测试覆盖历史 Manifest 样本。

---

## 19. Manifest 持久化与存储要求

### 19.1 存储职责

Java Platform 负责：

- Manifest 生成。
- Manifest 持久化。
- Manifest Hash 保存。
- Manifest 与 Run 绑定。
- Manifest 生命周期管理。
- Manifest 读取权限控制。

Python AI Engine 负责：

- 接收 Manifest。
- 校验 Manifest。
- 保存必要的执行引用。
- 记录实际使用的配置版本。
- 将执行结果与 Manifest Hash 关联。

### 19.2 存储建议

Manifest 可以使用 JSON 文档形式保存。

建议逻辑实体：

| 字段 | 说明 |
|---|---|
| manifest_id | Manifest ID |
| tenant_id | 租户 ID |
| run_id | Run ID |
| schema_version | Schema 版本 |
| manifest_version | Manifest 版本 |
| manifest_hash | 内容 Hash |
| manifest_content | 不可变 JSON 内容 |
| created_at | 创建时间 |
| retention_until | 保留截止时间 |
| lifecycle_status | 生命周期状态 |

以上是逻辑字段建议，不代表已经确定的数据库 DDL，也不替代 DB-007、DB-009 的最终设计。

### 19.3 存储约束

- Manifest 内容创建后禁止原地覆盖。
- 更新生命周期状态不得改变 Hash 输入。
- 不允许跨 Tenant 读取 Manifest。
- Python 不得直接访问 `platform_db`。
- Java 和 Python 通过内部 API 或消息传递 Manifest。
- 日志中不得输出 Secret 明文和敏感 Prompt 内容。

---

## 20. API 契约建议

本节只定义接口职责和建议结构，具体路径、状态码及通用响应封装遵循 API-001、CONTRACT-002。

### 20.1 创建 Manifest

**调用方：** Java Platform 内部服务

职责：

- 解析 Run 配置。
- 解析完整依赖。
- 校验版本可用性。
- 生成 Manifest。
- 计算 Hash。
- 持久化 Manifest。

### 20.2 获取 Manifest

建议内部接口：

`GET /internal/v1/manifests/{manifestId}`

主要用途：

- Python 获取执行快照。
- Run 恢复时读取快照。
- 安全审计与问题排查。

必须校验服务身份、Tenant 和 Run 绑定关系。

### 20.3 Manifest 校验

建议内部接口：

`POST /internal/v1/manifests/validate`

请求示例：

```json
{
  "manifestId": "manifest-001",
  "runId": "20001",
  "tenantId": "10001",
  "manifestHash": "sha256:..."
}
```

响应示例：

```json
{
  "valid": true,
  "manifestId": "manifest-001",
  "manifestHash": "sha256:...",
  "schemaVersion": "1.0"
}
```

该接口用于配置快照完整性校验，不代替授权检查。

### 20.4 获取 Manifest 依赖

建议内部接口：

`GET /internal/v1/manifests/{manifestId}/dependencies`

返回依赖资源及版本引用。

不得返回 Secret 明文。

### 20.5 接口访问约束

- 仅允许经过认证的内部服务访问。
- 必须校验 Tenant、Run 和 Manifest 绑定关系。
- 不得将内部接口暴露给 React。
- 不得允许 Python 修改 Java 保存的 Manifest。
- 查询接口应具有审计能力。

---

## 21. 错误码建议

以下错误码为建议注册项，最终统一纳入 CONTRACT-015 错误码注册表。

| 错误码 | 说明 | 建议 HTTP 状态 |
|---|---|---:|
| MANIFEST_NOT_FOUND | Manifest 不存在 | 404 |
| MANIFEST_HASH_MISMATCH | Manifest Hash 不匹配 | 409 |
| MANIFEST_SCHEMA_UNSUPPORTED | Schema 不支持 | 422 |
| MANIFEST_SCHEMA_INVALID | Manifest 结构不合法 | 422 |
| MANIFEST_RUN_MISMATCH | Run 绑定不一致 | 403 |
| MANIFEST_TENANT_MISMATCH | Tenant 绑定不一致 | 403 |
| MANIFEST_USER_MISMATCH | User 绑定不一致 | 403 |
| MANIFEST_DEPENDENCY_MISSING | 配置依赖缺失 | 409 |
| MANIFEST_DEPENDENCY_UNAVAILABLE | 配置依赖不可用 | 409 |
| MANIFEST_DEPENDENCY_HASH_MISMATCH | 依赖内容 Hash 不一致 | 409 |
| MANIFEST_IMMUTABLE | 禁止修改不可变 Manifest | 409 |
| MANIFEST_SECRET_EXPOSURE | 检测到禁止的敏感信息 | 422 |
| MANIFEST_CANONICALIZATION_FAILED | 规范化失败 | 422 |
| MANIFEST_SIGNATURE_INVALID | Manifest 签名无效（如启用签名） | 401 |
| MANIFEST_AUTHORIZATION_REQUIRED | 需要重新进行授权检查 | 403 |
| MANIFEST_RESOURCE_REVOKED | 引用资源访问已撤销 | 403 |

错误响应不得暴露密钥、SQL、内部 Provider 原始错误和敏感配置内容。

---

## 22. 安全要求

### 22.1 敏感数据分类

| 数据 | Manifest 是否允许 |
|---|---|
| Tenant ID | 允许 |
| User ID | 允许 |
| Run ID | 允许 |
| Agent Version ID | 允许 |
| Prompt Version ID | 允许 |
| Model Config Version ID | 允许 |
| Secret Reference | 有条件允许 |
| API Key 明文 | 禁止 |
| OAuth Token | 禁止 |
| 数据库密码 | 禁止 |
| 用户密码 | 禁止 |
| 完整访问令牌 | 禁止 |
| 非敏感执行参数 | 允许 |
| 动态授权最终结论 | 不允许作为固定授权依据 |

### 22.2 Secret Reference 约束

Secret Reference 必须：

- 使用不可猜测的受控标识。
- 与 Tenant 和资源范围绑定。
- 不能独立产生授权能力。
- 不允许通过普通日志输出。
- 获取 Secret 时重新验证当前权限。
- 仅通过短期 Secret Lease 向执行侧提供必要凭据。

### 22.3 完整性保护

- Manifest Hash 必须在生成时计算。
- Python 接收时重新计算。
- Python 运行前验证 Delegation 绑定。
- 不一致时立即拒绝。
- Manifest 的修改必须通过重新创建新版本完成。

---

## 23. 可观测性与审计

每次执行至少应能够关联：

- manifestId
- manifestVersion
- manifestSchemaVersion
- manifestHash
- runId
- tenantId
- agentVersionId
- workflowVersionId
- promptVersionId
- modelConfigVersionId
- toolVersionId
- generationId
- delegationId
- traceId

### 23.1 审计事件建议

| 事件 | 说明 |
|---|---|
| ManifestCreated | Manifest 创建 |
| ManifestValidated | Manifest 校验成功 |
| ManifestValidationFailed | Manifest 校验失败 |
| ManifestDependencyUnavailable | 依赖配置不可用 |
| ManifestIntegrityFailed | 完整性校验失败 |
| ManifestRetained | Manifest 进入保留状态 |
| ManifestPurged | Manifest 清理完成 |

### 23.2 日志要求

允许记录：

- Manifest ID。
- Manifest Hash。
- 配置版本 ID。
- 校验结果。
- 错误码。
- Trace ID。

禁止记录：

- Secret 明文。
- API Key。
- 完整 Delegation Token。
- 用户密码。
- 未脱敏的敏感 Prompt 内容。
- 不必要的个人数据。

---

## 24. 与其他文档的依赖关系

| 文档 | 依赖内容 |
|---|---|
| CONTRACT-001 | 契约目录和产物管理 |
| CONTRACT-002 | 公共 Schema、响应与通用字段 |
| CONTRACT-003 | Delegation、Authorization Context |
| DB-003 | Model / Provider 配置数据 |
| DB-004 | Prompt 版本数据 |
| DB-005 | Knowledge Base / Document 元数据 |
| DB-006 | Agent / Tool / Workflow 数据 |
| DB-007 | Run 与任务数据 |
| DB-009 | Python 执行数据 |
| DB-010 | Generation / Chunk / Embedding 数据 |
| DB-011 | Outbox / Inbox |
| DB-012 | 文件与对象存储 |
| API-007 | Agent / Tool / Workflow API |
| API-008 | Run 与任务 API |
| API-010 | Python 内部 API |
| API-011 | 回调与事件 |
| API-014 | RAG 检索 API |

### 24.1 一致性要求

- CONTRACT-003 的 `Delegation.manifestHash` 必须与本契约一致。
- API-008 创建 Run 时必须产生明确的 Manifest 引用。
- API-010 接收执行命令时必须验证 Manifest。
- API-011 事件应能关联 Run 与 Manifest Hash。
- API-012 命令消息不得传递与持久化 Manifest 不一致的配置。
- API-014 检索必须使用 Manifest 指定的 Generation，同时执行当前 ACL 检查。

---

## 25. 验收标准

### 25.1 结构验收

- [ ] Manifest 顶层字段完整。
- [ ] Identity 绑定字段完整。
- [ ] AgentVersion 引用明确。
- [ ] WorkflowVersion 引用明确。
- [ ] PromptVersion 引用明确。
- [ ] Model / Provider 配置版本明确。
- [ ] Tool 定义和绑定版本明确。
- [ ] Knowledge Generation 引用明确。
- [ ] Execution 配置完整。
- [ ] 配置依赖清单完整。
- [ ] Hash 字段和规范化规则明确。

### 25.2 安全验收

- [ ] Manifest 不包含 Secret 明文。
- [ ] Manifest Hash 与 Delegation 绑定。
- [ ] Tenant、User、Run 绑定一致。
- [ ] Python 可以独立验证 Manifest。
- [ ] Python 不会将 Manifest 当作授权凭证。
- [ ] 授权服务不可用时执行受保护操作失败关闭。
- [ ] RAG 检索执行动态 ACL 检查。
- [ ] 高风险 Tool 执行必须经过独立审批机制。

### 25.3 版本一致性验收

- [ ] Agent 发布新版本不影响历史 Run。
- [ ] Prompt 发布新版本不影响历史 Run。
- [ ] Model 配置变化不静默影响历史 Run。
- [ ] Tool 发布新版本不影响历史 Run。
- [ ] Generation 切换不影响历史 Run 的原始引用。
- [ ] Run 恢复继续使用原始 Manifest。
- [ ] 依赖不可用时不会自动替换为最新版本。

### 25.4 完整性验收

- [ ] 同一 Manifest 在 Java 和 Python 计算出相同 Hash。
- [ ] 属性顺序变化不影响规范化 Hash。
- [ ] 修改业务字段后 Hash 校验失败。
- [ ] Manifest Hash 修改后 Delegation 校验失败。
- [ ] 重复 JSON 属性名被拒绝。
- [ ] 不支持的 Schema 版本被拒绝。

---

## 26. 待确认决策

以下内容尚不能视为已经冻结的架构决策。

| 决策编号 | 决策主题 | 候选方案 | 建议 |
|---|---|---|---|
| MAN-DEC-001 | JSON 规范化 | RFC 8785 / 自定义规范化 | 优先 RFC 8785 |
| MAN-DEC-002 | Hash 算法 | SHA-256 / SHA-512 | SHA-256 |
| MAN-DEC-003 | Manifest 独立签名 | 不单独签名 / 数字签名 | 结合服务间信任模型决定 |
| MAN-DEC-004 | Manifest 存储 | PostgreSQL JSONB / 对象存储 | 元数据与内容存储分层评估 |
| MAN-DEC-005 | Prompt 渲染位置 | Java / Python | 结合执行架构确定 |
| MAN-DEC-006 | Secret Reference | 平台统一 Secret 服务 / Provider 独立引用 | 统一受控引用接口 |
| MAN-DEC-007 | 历史配置保留 | 固定期限 / 引用计数 / 组合策略 | 组合策略 |
| MAN-DEC-008 | Generation 保留 | 固定期限 / 活跃 Run 引用保护 | 活跃 Run 引用保护 |
| MAN-DEC-009 | Schema 兼容 | 多版本读取 / 迁移副本 | 优先多版本读取 |
| MAN-DEC-010 | Manifest 大小限制 | 固定上限 / 按类型限制 | 采用明确上限和类型限制 |

### 26.1 决策约束

这些候选方案是本契约的建议，不代表已经在 ADR 中正式冻结。

涉及跨架构的重要决定，应按项目决策机制形成 ADR 或 DEC，并同步影响文档。

---

## 27. 后续机器可读契约产物

建议在仓库根目录 `contracts/` 中维护以下文件：

```text
contracts/
├── security/
│   ├── delegation.schema.json
│   ├── authorization-context.schema.json
│   ├── authorization-check-request.schema.json
│   ├── authorization-check-response.schema.json
│   └── service-identity.schema.json
│
├── manifests/
│   ├── manifest.schema.json
│   ├── manifest-identity.schema.json
│   ├── manifest-agent.schema.json
│   ├── manifest-workflow.schema.json
│   ├── manifest-prompt.schema.json
│   ├── manifest-model.schema.json
│   ├── manifest-tool.schema.json
│   ├── manifest-knowledge.schema.json
│   ├── manifest-execution.schema.json
│   ├── manifest-dependency.schema.json
│   └── manifest-integrity.schema.json
│
└── compatibility/
    ├── manifest-schema-compatibility.yaml
    └── manifest-fixtures/
        ├── valid/
        └── invalid/
```

以上为目标文件清单，不代表这些文件已经创建。

### 27.1 Schema 要求

所有 JSON Schema 应明确：

- `$schema`。
- `$id`。
- `title`。
- `type`。
- `required`。
- `properties`。
- `additionalProperties` 策略。
- 字段格式和枚举约束。
- 版本兼容要求。

跨文件引用必须使用稳定的 `$ref`，不得使用无法解析的本地临时路径。

---

## 28. 文档结论

CONTRACT-004 确立以下核心约束：

1. Manifest 是 Java Platform 生成的不可变执行配置快照。
2. Manifest 固定 Agent、Workflow、Prompt、Model、Tool 和 Knowledge Generation 的具体版本。
3. 所有实际执行依赖必须进入完整依赖清单。
4. Manifest 使用规范化 JSON 和 SHA-256 计算内容 Hash。
5. Delegation 必须绑定 Manifest Hash。
6. Python 必须校验 Manifest 内容、身份绑定和 Delegation。
7. Manifest 不包含 Secret 明文。
8. Manifest 不冻结动态授权。
9. RAG 和 Tool 执行必须进行实时授权检查。
10. Run 恢复必须使用原始 Manifest，不得自动升级配置版本。
11. 配置资源被撤销或删除时，历史引用不能绕过当前访问控制。
12. Manifest Schema、Hash 规范、存储策略和保留策略仍需通过后续决策正式冻结。

**最终职责边界：**

- Java Platform：生成、签发、持久化和管理 Manifest。
- Python AI Engine：校验 Manifest，并按固定配置执行。
- Authorization Service：持续判断当前操作是否被允许。
- Delegation：将执行身份、Run 和 Manifest Hash 绑定。
- React：只通过 Java Public API 管理和发起执行，不直接操作 Manifest 内部接口。

本文件属于 V1.0-DRAFT 契约设计，不代表接口、Schema、数据库 DDL 或运行时代码已经实现。