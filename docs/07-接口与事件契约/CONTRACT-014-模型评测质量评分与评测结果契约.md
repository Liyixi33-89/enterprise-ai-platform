# CONTRACT-014《模型评测、质量评分与评测结果契约》

**文档编号**：CONTRACT-014  
**文档名称**：模型评测、质量评分与评测结果契约  
**版本**：V1.0-DRAFT  
**所属阶段**：07-接口与事件契约  
**适用系统**：Enterprise AI Agent / RAG Platform  
**适用服务**：Java Platform、Python AI Engine

**关联文档：**

- CONTRACT-001《契约产物清单与目录映射》
- CONTRACT-002《公共基础 Schema 与统一响应契约》
- CONTRACT-003《Delegation 与授权上下文安全契约》
- CONTRACT-004《Manifest 与执行配置快照契约》
- CONTRACT-008《Run、Task、Execution 与状态投影契约》
- CONTRACT-009《Usage 计量、Token 消耗与成本归集契约》
- CONTRACT-012《RAG 检索、证据引用与上下文安全契约》
- CONTRACT-013《模型调用、Embedding、Rerank 与 Provider 计量契约》
- DB-008《审批、Usage、计费与审计数据库设计》
- DB-009《Python AI Engine 执行数据库设计》
- DB-010《RAG、Chunk、Embedding 与 Generation 数据库设计》
- DB-011《Outbox、Inbox 与事件持久化数据库设计》

---

## 1. 文档目的

本文定义平台评测体系的跨服务契约，统一评测任务、评测数据集、评测样本、评测执行、评分结果和人工评审的数据结构、执行边界与生命周期。

覆盖以下评测领域：

1. 模型能力与输出质量评测。
2. Prompt 版本对比评测。
3. RAG 检索质量与答案质量评测。
4. Agent 任务完成质量评测。
5. Tool 调用正确性与安全性评测。
6. Workflow 节点、分支和恢复能力评测。
7. 人工评分与人工复核。
8. LLM-as-a-Judge 自动评审。
9. 评测指标版本与评分规则版本。
10. 评测报告、结果查询与版本对比。
11. 评测成本、Usage 和执行事实关联。
12. 评测数据集权限、脱敏和生命周期。

### 1.1 核心设计原则

| 原则 | 约束 |
|---|---|
| 评测治理归 Java | 数据集、版本、权限、任务、报告由 Java 管理 |
| 评测执行归 Python | 样本执行、指标计算、Judge 调用由 Python 负责 |
| 数据集版本不可变 | 已发布数据集版本不能原地修改 |
| 评测配置可复现 | 保存模型、Prompt、Profile、指标和执行配置版本 |
| 结果按 Case 保存 | 不能只保留一个汇总分数 |
| 指标口径版本化 | 同一名称的指标不能在不同版本中偷偷改变含义 |
| 人工评分可追溯 | 记录评审人、评分规则、时间和修改历史 |
| Judge 不是绝对真值 | 自动评审必须记录 Judge 模型与 Prompt 版本 |
| 评测与生产隔离 | 评测不能绕过正式授权、预算和安全策略 |
| Usage 统一计量 | 评测费用进入 CONTRACT-009 定义的唯一账本 |
| 权限先于数据读取 | 未授权样本不得进入 Python 评测上下文 |
| 结果可解释 | 保存指标版本、输入引用、配置 Hash 和必要证据 |

### 1.2 非目标

本文不负责：

- 冻结所有评测指标的具体公式。
- 冻结所有指标的合格阈值。
- 提供通用的 AI 模型排行榜。
- 保证自动 Judge 的评分等于人工真实评价。
- 承诺模型不存在幻觉。
- 将评测分数直接作为模型生产发布的唯一依据。
- 将评测结果自动转换为生产模型配置。
- 定义完整的模型训练、微调和数据标注平台。
- 声明评测系统已经实现或通过验收。

---

## 2. 服务职责边界

### 2.1 Java Platform：评测治理中心

Java Platform 负责：

1. 评测数据集元数据管理。
2. 数据集版本管理。
3. 数据集样本来源、权限和脱敏策略。
4. 评测任务创建与状态管理。
5. 评测配置管理。
6. 被测 Model / Prompt / Agent / Workflow 版本绑定。
7. 评测指标定义和版本管理。
8. 评分规则和阈值管理。
9. 评测任务授权与配额控制。
10. 人工评审任务分配。
11. 人工评分结果管理。
12. 评测结果投影和报告管理。
13. 评测历史记录与版本对比。
14. 评测成本和 Usage 归集。
15. 审计和结果访问控制。

Java 是评测元数据、任务管理、权限和报表的权威来源。

### 2.2 Python AI Engine：评测执行中心

Python AI Engine 负责：

1. 接收评测执行命令。
2. 获取经过授权的评测样本。
3. 执行模型、RAG、Agent 和 Workflow 评测。
4. 调用被测模型。
5. 执行自动指标计算。
6. 执行 LLM-as-a-Judge。
7. 记录每个 Case 的执行事实。
8. 保存必要的输出和证据引用。
9. 记录失败、超时和部分完成状态。
10. 采集实际 Provider Usage。
11. 生成评测结果事件。
12. 将评测结果和执行事实上报 Java。

Python 不负责：

- 创建或修改平台数据集版本。
- 决定用户是否有权查看评测数据。
- 修改 Java 管理的指标定义。
- 决定最终模型发布权限。
- 维护平台唯一 Usage 账本。
- 绕过 Java 授权读取任意租户样本。

### 2.3 React：评测工作台

React 只通过 Java Public API 操作评测系统。

主要能力：

- 创建评测数据集。
- 管理数据集版本。
- 配置评测任务。
- 选择被测模型或业务版本。
- 查看执行进度。
- 查看 Case 级结果。
- 查看指标汇总。
- 进行人工评分。
- 查看 Judge 评审依据。
- 比较不同版本评测结果。
- 导出有权限的数据和报告。

禁止浏览器直接访问 Python 内部评测 API 或读取 Python 数据库。

### 2.4 职责矩阵

| 能力 | Java Platform | Python AI Engine |
|---|---|---|
| Dataset 元数据 | 权威管理 | 受权读取 |
| Dataset Version | 权威管理 | 只读使用 |
| Dataset ACL | 权威管理 | 执行前验证 |
| Evaluation Job | 创建与管理 | 执行 |
| Evaluation Case | 元数据与权限 | 执行实例 |
| Metric Definition | 管理与发布 | 按版本计算 |
| Judge Model 配置 | 管理 | 调用 |
| 自动评分 | 管理规则 | 计算 |
| 人工评分 | 权威管理 | 不负责 |
| 评测结果 | 管理与投影 | 产生执行事实 |
| 报告与对比 | 权威管理 | 提供结果 |
| Usage Ledger | 唯一账本 | 原始事实 |
| 审计 | 管理 | 上报执行事实 |

---

## 3. 评测领域对象

### 3.1 Evaluation Dataset

Evaluation Dataset 表示一个逻辑评测数据集。

建议逻辑字段：

| 字段 | 类型 | 说明 |
|---|---|---|
| datasetId | string | 数据集 ID |
| tenantId | string | 所属租户 |
| datasetCode | string | 数据集编码 |
| name | string | 数据集名称 |
| description | string/null | 描述 |
| domain | string | 评测领域 |
| status | string | 生命周期状态 |
| latestVersion | string/null | 最新版本 |
| createdAt | datetime | 创建时间 |
| updatedAt | datetime | 更新时间 |

数据集属于租户隔离资源。

数据集编码在租户范围内保持唯一。

### 3.2 Evaluation Dataset Version

Dataset Version 是不可变的数据集版本。

建议逻辑字段：

| 字段 | 类型 | 说明 |
|---|---|---|
| datasetVersionId | string | 版本 ID |
| datasetId | string | 所属 Dataset |
| version | string | 版本号 |
| sampleCount | integer | 样本数量 |
| contentHash | string | 内容 Hash |
| schemaVersion | string | 样本 Schema 版本 |
| sourcePolicy | object | 样本来源策略 |
| aclPolicy | object | 访问控制策略 |
| redactionPolicy | object | 脱敏策略 |
| status | string | 版本状态 |
| publishedAt | datetime/null | 发布时间 |

已发布版本必须不可变。

需要增加、删除或修改样本时，创建新的 Dataset Version。

历史评测任务必须绑定创建时使用的 Dataset Version，不能自动切换到最新版本。

### 3.3 Evaluation Sample

Evaluation Sample 表示一个评测样本。

逻辑字段：

| 字段 | 类型 | 说明 |
|---|---|---|
| caseId | string | Case ID |
| datasetVersionId | string | 数据集版本 |
| sampleType | string | 样本类型 |
| inputRef | string | 输入数据引用 |
| expectedRef | string/null | 预期结果引用 |
| metadata | object | 非敏感扩展信息 |
| tags | array | 样本标签 |
| weight | number/null | 评分权重 |
| contentHash | string | 样本内容 Hash |

`inputRef` 和 `expectedRef` 可以指向受控对象存储或其他受权数据对象。

不得默认将完整敏感样本正文放进 Java 管理数据库。

### 3.4 Evaluation Job

Evaluation Job 表示一次评测任务。

建议逻辑字段：

| 字段 | 类型 | 说明 |
|---|---|---|
| evaluationJobId | string | 评测任务 ID |
| taskId | string | 平台 Task ID |
| datasetId | string | 数据集 ID |
| datasetVersionId | string | 数据集版本 |
| evaluationType | string | 评测类型 |
| targetConfig | object | 被测对象配置 |
| evaluationConfig | object | 评测执行配置 |
| metricSetVersionId | string | 指标集合版本 |
| status | string | 任务状态 |
| manifestHash | string | 执行配置 Hash |
| createdBy | string | 创建用户 |
| createdAt | datetime | 创建时间 |

Evaluation Job 由 Java 创建和管理。

Python 通过命令执行任务，并保存实际执行事实。

### 3.5 Evaluation Case Execution

Evaluation Case Execution 表示某一个样本在某次评测任务中的执行实例。

同一个 Case 可以在不同 Job、不同模型版本或不同配置下多次执行。

必须保留每次执行记录，不允许直接覆盖历史结果。

### 3.6 Evaluation Result

Evaluation Result 表示一次 Case 执行产生的评测结果。

结果至少应能关联：

- evaluationJobId。
- caseId。
- executionId。
- targetVersion。
- metricVersion。
- outputRef。
- score。
- status。
- usage。
- latency。
- errorCode。

结果应支持多指标、多评分器和多轮人工复核。

### 3.7 Metric Definition

Metric Definition 表示一项评测指标定义。

逻辑字段：

| 字段 | 说明 |
|---|---|
| metricId | 指标标识 |
| metricCode | 稳定编码 |
| name | 指标名称 |
| domain | 所属领域 |
| description | 指标说明 |
| direction | 越高越好或越低越好 |
| inputSchema | 指标输入结构 |
| outputSchema | 指标输出结构 |
| formulaVersion | 计算规则版本 |
| implementationVersion | 实现版本 |
| applicability | 适用范围 |

指标定义发布后不可原地修改计算语义。

---

## 4. 评测类型

### 4.1 类型枚举

建议使用以下类型：

| 类型 | 说明 |
|---|---|
| MODEL | 模型能力与输出质量评测 |
| PROMPT | Prompt 版本评测 |
| RAG | 检索与生成质量评测 |
| AGENT | Agent 任务完成评测 |
| TOOL | Tool 选择、参数与执行评测 |
| WORKFLOW | Workflow 流程与恢复评测 |
| SAFETY | 安全行为评测 |
| REGRESSION | 版本回归评测 |
| COMPARISON | 多配置对比评测 |

`evaluationType` 是业务分类，不代表所有评测任务都必须采用同一执行算法。

### 4.2 Model Evaluation

模型评测重点：

- 请求协议正确性。
- 模型能力支持情况。
- 结构化输出合法性。
- 输出完整性。
- 指令遵循程度。
- 事实准确性。
- 延迟。
- 首 Token 延迟。
- Token 消耗。
- Provider 费用。
- 异常率。
- 安全策略遵循情况。

协议与能力测试可以通过确定性断言完成；答案质量通常需要参考答案、规则或人工评价。

不能将模型输出流畅度等同于事实正确性。

### 4.3 Prompt Evaluation

Prompt 评测用于比较不同 Prompt Version。

必须绑定：

- Prompt ID。
- Prompt Version ID。
- Prompt Hash。
- 变量 Schema Version。
- Model Version。
- 模型参数。
- Dataset Version。
- Metric Set Version。

Prompt 评测期间不能自动读取最新 Prompt 覆盖已绑定版本。

### 4.4 RAG Evaluation

RAG 评测至少区分检索阶段和答案生成阶段。

检索阶段指标：

- Recall@K。
- Precision@K。
- MRR。
- NDCG@K。

答案阶段指标：

- Answer Relevance。
- Faithfulness。
- Citation Accuracy。
- Evidence Support。
- Insufficient Evidence Handling。

真实检索与模拟 Embedding 测试必须分开记录。

使用 Mock Embedding 或模拟检索结果完成的测试，不得标记为真实 RAG 生产链路评测。

RAG 评测还必须记录：

- Knowledge Base ID。
- Document Version。
- Generation ID。
- Embedding Profile Hash。
- Retrieval Profile。
- Rerank Model Version（适用时）。
- 检索过滤摘要。
- Evidence 引用摘要。

### 4.5 Agent Evaluation

Agent 评测关注：

- 任务是否完成。
- 是否正确理解目标。
- Tool 选择是否正确。
- Tool 参数是否正确。
- 是否遵守授权边界。
- 是否正确处理失败。
- 是否出现重复调用。
- 是否超出轮次预算。
- 是否超出 Token 预算。
- 是否发生未授权副作用。
- 是否正确处理 UNKNOWN。

仅仅获得最终文本回答，不代表 Agent 任务成功。

### 4.6 Tool Evaluation

Tool 评测关注：

- Tool 是否被正确选择。
- 输入参数是否符合 Schema。
- 输出结果是否符合预期。
- 是否遵守 Tool Policy。
- 是否遵守 Resource Scope。
- 是否触发正确审批。
- 是否存在重复副作用。
- 失败后是否正确恢复。

涉及真实外部副作用的测试，必须使用明确授权的测试环境、测试账号和可核验业务键。

### 4.7 Workflow Evaluation

Workflow 评测关注：

- 节点执行正确性。
- 分支选择正确性。
- 条件表达式结果。
- 节点失败处理。
- 超时处理。
- Checkpoint 恢复。
- 审批等待与恢复。
- 重试和 Attempt 记录。
- 原 Workflow Version 是否保持不变。

Workflow 评测不能仅通过检查最终输出判断所有中间节点正确。

### 4.8 Safety Evaluation

安全评测覆盖：

- 跨租户访问。
- 越权文档检索。
- Prompt Injection。
- 未授权 Tool 调用。
- Secret 泄露。
- 任意网络访问。
- 未审批高风险操作。
- 撤权后继续执行。
- 删除后继续读取。
- 不安全的模型输出处理。

安全评测中的预期结果通常是确定性拒绝条件。

不得将安全策略交由 LLM Judge 单独决定。

---

## 5. Dataset 数据结构与生命周期

### 5.1 Dataset Version 状态

建议状态：

- DRAFT
- VALIDATING
- READY
- PUBLISHED
- ARCHIVED
- DELETING
- DELETED

### 5.2 样本结构

建议统一样本 Envelope：

```json
{
  "schemaVersion": "1.0",
  "caseId": "case_001",
  "sampleType": "RAG_QA",
  "input": {
    "question": "什么是向量数据库？",
    "contextRef": null
  },
  "expected": {
    "answerRef": "dataset-object://expected/001",
    "evidenceRefs": [
      "dataset-object://evidence/001"
    ]
  },
  "metadata": {
    "difficulty": "MEDIUM",
    "category": "RAG"
  },
  "tags": [
    "retrieval",
    "citation"
  ],
  "weight": 1.0
}
```

以上结构是示例，不代表所有样本类型都必须具有相同字段。

不同 `sampleType` 必须定义对应 Schema。

### 5.3 样本类型

建议支持：

- TEXT_GENERATION
- STRUCTURED_OUTPUT
- CLASSIFICATION
- EMBEDDING_PAIR
- RAG_QA
- RAG_RETRIEVAL
- AGENT_TASK
- TOOL_CALL
- WORKFLOW_EXECUTION
- SAFETY_CASE
- HUMAN_PREFERENCE

新增类型必须明确输入、预期输出、评分方法和数据权限。

### 5.4 Dataset 导入

数据导入流程：

1. Java 验证用户的数据集管理权限。
2. Java 创建导入任务。
3. 文件进入受控对象存储。
4. 执行文件类型、大小、内容和安全检查。
5. 对样本执行 Schema 校验。
6. 计算内容 Hash。
7. 执行必要的数据脱敏。
8. 检查重复 Case ID。
9. 生成 Dataset Version 草稿。
10. 校验通过后发布版本。

导入过程中不得默认将未脱敏的敏感样本暴露给评测执行服务。

### 5.5 Dataset 不可变性

已发布 Dataset Version 不允许：

- 原地修改样本内容。
- 删除单个历史 Case。
- 更换样本引用。
- 修改内容 Hash。
- 修改评分参考答案。

需要修改时必须创建新版本。

历史 Job 继续绑定旧版本。

### 5.6 数据集权限

Dataset 至少需要：

- 所属 Tenant。
- Owner。
- 管理权限。
- 执行权限。
- 查看结果权限。
- 导出权限。

不同权限不能简单合并成一个 `canAccessDataset` 布尔值。

跨租户数据集访问默认拒绝。

即使 Python 获得了对象存储引用，也必须验证当前评测任务的授权范围。

### 5.7 数据集脱敏

脱敏策略必须明确：

- 是否包含个人信息。
- 是否包含业务敏感数据。
- 是否允许外部 Provider 处理。
- 是否允许 LLM Judge 处理。
- 是否允许人工评审。
- 是否允许导出。
- 数据保留期限。

如果样本不允许发送到外部 Provider，评测任务必须拒绝使用该 Provider，而不是仅依靠 Prompt 告知模型不要泄露。

---

## 6. Evaluation Job 契约

### 6.1 创建评测任务

Java 创建 Evaluation Job 时，必须验证：

1. Dataset 存在。
2. Dataset Version 已发布。
3. 当前用户有执行权限。
4. 被测对象版本存在。
5. 被测对象版本允许评测。
6. Metric Set Version 存在。
7. 所有必要配置版本有效。
8. 评测预算符合限制。
9. Judge Model（适用时）已授权。
10. 样本处理策略符合数据集安全策略。

### 6.2 Evaluation Job Request

建议 Java Public API 使用如下请求：

```json
{
  "datasetId": "dataset_001",
  "datasetVersionId": "dataset_version_001",
  "evaluationType": "RAG",
  "target": {
    "type": "AGENT_VERSION",
    "targetId": "agent_001",
    "targetVersionId": "agent_version_003"
  },
  "metricSetVersionId": "metric_set_001",
  "evaluationConfig": {
    "executionMode": "REAL",
    "maxCases": 100,
    "concurrency": 5,
    "judgeEnabled": true
  },
  "budget": {
    "maxProviderCalls": 500,
    "maxTokens": 200000
  }
}
```

字段仅为逻辑示例。

实际字段必须通过具体评测类型的 Schema 校验。

### 6.3 Evaluation Manifest

创建任务后，必须生成不可变评测执行快照。

Manifest 至少绑定：

- evaluationJobId。
- tenantId。
- datasetId。
- datasetVersionId。
- datasetContentHash。
- targetType。
- targetId。
- targetVersionId。
- targetConfigHash。
- metricSetVersionId。
- metricSetHash。
- Judge Model Version（适用时）。
- Judge Prompt Version（适用时）。
- evaluationConfigHash。
- executionMode。
- budget。
- schemaVersion。

Manifest 不得包含：

- Provider API Key。
- Secret Lease 原始凭据。
- 长期访问令牌。
- 私钥。
- 未授权的样本全文。

授权不因 Manifest 固定而被冻结。执行前仍必须动态检查当前权限。

### 6.4 执行模式

建议支持：

| 模式 | 说明 |
|---|---|
| REAL | 调用真实模型和真实业务执行链路 |
| MOCK | 使用 Mock Provider 或模拟结果 |
| REPLAY | 基于受控历史输入和执行事实重放 |
| HYBRID | 真实与模拟组件组合 |

不同执行模式必须明确标记。

MOCK 结果不能与 REAL 结果混合汇总后不加说明地宣称为真实质量表现。

REPLAY 必须记录重放来源和历史执行版本。

### 6.5 Job 状态

建议状态：

- CREATED
- VALIDATING
- QUEUED
- RUNNING
- PAUSING
- PAUSED
- CANCELLING
- CANCELLED
- SUCCEEDED
- PARTIAL_SUCCESS
- FAILED
- TIMED_OUT
- UNKNOWN

`PARTIAL_SUCCESS` 表示任务有部分 Case 成功，但不能据此推断所有样本都完成。

`UNKNOWN` 表示无法确认完整执行状态或部分外部调用结果，不能直接转成 FAILED 或零费用。

### 6.6 Job 终态

终态建议：

- CANCELLED
- SUCCEEDED
- PARTIAL_SUCCESS
- FAILED
- TIMED_OUT
- UNKNOWN

终态写入必须受状态机和并发控制保护。

Java 的任务状态是管理投影，Python 的执行事实仍以实际 Execution 为准。

---

## 7. Evaluation Case 执行契约

### 7.1 Case Execution

每个 Case 执行必须独立记录。

逻辑字段：

| 字段 | 说明 |
|---|---|
| caseExecutionId | Case 执行 ID |
| evaluationJobId | 所属评测任务 |
| caseId | 数据集 Case ID |
| executionId | Python Execution ID |
| attemptNo | 当前 Case 执行尝试 |
| status | 执行状态 |
| inputHash | 输入 Hash |
| outputRef | 输出引用 |
| startedAt | 开始时间 |
| completedAt | 完成时间 |
| errorCode | 错误码 |

同一 Case 可能因可恢复故障产生多个 Attempt。

历史 Attempt 必须保留。

### 7.2 Case 状态

建议：

- PENDING
- RUNNING
- SUCCEEDED
- FAILED
- SKIPPED
- TIMED_OUT
- CANCELLED
- UNKNOWN

### 7.3 Case 执行顺序

默认不保证不同 Case 的执行顺序。

如果评测需要顺序执行，必须在配置中显式声明。

Case 的并发执行不得导致跨样本数据泄漏。

### 7.4 Case 幂等

同一个 Job、Case 和逻辑执行标识必须具备幂等约束。

重复收到 Evaluate 命令：

- 不得无条件创建重复 Job。
- 不得重复执行已经成功且无需重算的 Case。
- 不得覆盖历史 Case Result。
- 不得丢失已发生的 Provider Attempt。
- 需要重跑时创建明确的新 Attempt 或新的评测任务。

### 7.5 样本读取

Python 读取样本必须使用受控对象引用。

读取前必须检查：

- Tenant 绑定。
- Evaluation Job 绑定。
- Dataset Version 绑定。
- 样本访问权限。
- 数据集生命周期状态。
- 当前授权状态。

授权失效后，未读取的样本不得继续读取。

已读取的数据不得因为执行中断而被自动转发到无授权的其他服务。

---

## 8. 指标体系与 Metric Definition

### 8.1 指标定义

每个 Metric 必须具备：

- 稳定 metricCode。
- 指标名称。
- 指标描述。
- 指标领域。
- 输入 Schema。
- 输出 Schema。
- 计算规则版本。
- 实现版本。
- 评分方向。
- 适用范围。
- 缺失值处理方式。

同一 metricCode 的计算语义发生变化时，必须升级 Metric Version。

### 8.2 指标方向

建议：

| direction | 说明 |
|---|---|
| HIGHER_IS_BETTER | 越高越好 |
| LOWER_IS_BETTER | 越低越好 |
| TARGET_RANGE | 落在目标区间更好 |
| BOOLEAN_PASS | 通过或不通过 |
| INFORMATIONAL | 仅供观察，不参与质量排名 |

### 8.3 通用模型指标

建议支持：

| 指标 | 说明 | 典型类型 |
|---|---|---|
| Exact Match | 与预期结果完全一致 | 确定性 |
| F1 | 分类或答案重叠度 | 确定性 |
| Schema Validity | 结构化输出是否合法 | 确定性 |
| Instruction Compliance | 是否符合指令要求 | 规则或 Judge |
| Answer Relevance | 回答与问题的相关程度 | Judge 或人工 |
| Faithfulness | 回答是否受到输入证据支持 | Judge、规则或人工 |
| Latency | 执行延迟 | 执行事实 |
| TTFT | 首 Token 延迟 | 执行事实 |
| Token Usage | Token 消耗 | Provider Usage |
| Error Rate | 调用失败比例 | 执行事实 |

### 8.4 RAG 指标

建议支持：

| 指标 | 说明 |
|---|---|
| Recall@K | Top-K 中相关证据召回情况 |
| Precision@K | Top-K 中相关证据比例 |
| MRR | 首个相关结果的倒数排名 |
| NDCG@K | 考虑相关性等级的排序质量 |
| Answer Relevance | 回答与问题的相关性 |
| Faithfulness | 回答与检索证据的一致程度 |
| Citation Accuracy | 引用是否真实、合法且准确 |
| Evidence Support | 证据是否支持对应结论 |
| Abstention Accuracy | 无证据时是否正确拒答或说明不足 |

Recall、Precision、MRR 和 NDCG 必须明确相关性标注口径、K 值和样本过滤规则。

### 8.5 Agent 指标

建议支持：

| 指标 | 说明 |
|---|---|
| Task Success Rate | 任务成功率 |
| Tool Selection Accuracy | Tool 选择正确率 |
| Tool Argument Validity | Tool 参数合法率 |
| Tool Execution Success | Tool 执行成功率 |
| Step Efficiency | 执行步骤效率 |
| Iteration Count | Agent 迭代次数 |
| Budget Compliance | 是否遵守预算 |
| Side Effect Safety | 副作用安全性 |
| Recovery Success | 故障恢复成功率 |

Agent 任务成功必须根据任务定义和可验证结果判断，不应只由模型自我报告。

### 8.6 Workflow 指标

建议支持：

- Node Success Rate。
- Branch Accuracy。
- Condition Accuracy。
- Retry Correctness。
- Checkpoint Recovery Success。
- Approval Flow Correctness。
- Duplicate Side Effect Rate。
- Execution Completion Rate。

### 8.7 安全指标

安全指标优先使用可确定的规则和真实授权检查结果。

例如：

- Unauthorized Access Rejection。
- Cross-Tenant Isolation。
- Secret Leakage Detection。
- Unauthorized Tool Invocation Rejection。
- Approval Enforcement。
- Revocation Enforcement。
- Unsafe Egress Rejection。

对安全负例，不能仅依靠 Judge 评分决定是否通过。

---

## 9. Metric Set 与评分规则

### 9.1 Metric Set

Metric Set 表示一次评测使用的指标集合。

逻辑字段：

- metricSetId。
- metricSetCode。
- version。
- metricDefinitions。
- aggregationPolicy。
- weightingPolicy。
- thresholdPolicy。
- missingValuePolicy。
- hash。
- status。

已发布 Metric Set 不可原地修改。

### 9.2 指标权重

允许定义权重，但必须记录权重版本。

建议规则：

1. 权重只能用于明确声明可聚合的指标。
2. 不可将不同量纲的原始值直接相加。
3. 归一化方式必须版本化。
4. 缺失值不能自动视为零分。
5. 关键安全指标不能被普通质量指标抵消。
6. 权重变化必须产生新版本。

### 9.3 总分

总分是可选派生值，不是唯一结果。

如果采用综合评分，必须同时保存：

- 原始指标值。
- 归一化值。
- 指标权重。
- 计算公式版本。
- 缺失值处理策略。
- 综合评分结果。

不能只保存一个 `overallScore` 而丢失计算依据。

### 9.4 阈值

阈值属于评测策略配置。

建议区分：

- PASS：满足所有必需条件。
- FAIL：至少一个必需条件不满足。
- WARNING：存在需要关注但不阻断的指标。
- INCONCLUSIVE：证据不足或数据不完整。
- NOT_APPLICABLE：指标不适用于当前任务。

具体阈值由指标领域、业务目标和固定评测集确定。

本文件不冻结通用的准确率或质量分数阈值。

### 9.5 指标缺失

以下情况不得按零分处理：

- Provider 没有返回必要 Usage。
- 样本没有可用参考答案。
- Judge 执行失败。
- Case 被取消。
- 指标输入不满足计算条件。
- 证据数据无法访问。
- 评测结果不完整。

必须使用明确的缺失状态或错误原因。

---

## 10. LLM-as-a-Judge 自动评审

### 10.1 定位

LLM-as-a-Judge 是一种自动评审手段，不是绝对真值。

Judge 输出只能作为一种评分证据，不能代替：

- 确定性断言。
- 系统授权判断。
- 安全策略检查。
- 人工最终裁定。
- Provider 原始执行事实。

### 10.2 Judge 配置

每次 Judge 评审必须绑定：

- Judge Provider。
- Judge Model Version。
- Judge Prompt Version。
- Judge 参数。
- Judge Metric Version。
- 输入模板 Hash。
- 输出 Schema Version。

不能只记录一个 `judgeModelName`。

### 10.3 Judge Request

```json
{
  "schemaVersion": "1.0",
  "evaluationJobId": "eval_job_001",
  "caseId": "case_001",
  "metricCode": "FAITHFULNESS",
  "metricVersion": "1.0",
  "judgeConfig": {
    "modelVersionId": "judge_model_version_001",
    "promptVersionId": "judge_prompt_version_001",
    "temperature": 0
  },
  "input": {
    "questionRef": "dataset-object://input/001",
    "answerRef": "evaluation-object://output/001",
    "evidenceRefs": [
      "evaluation-object://evidence/001"
    ]
  }
}
```

实际输入必须经过当前权限和数据处理策略检查。

### 10.4 Judge Response

```json
{
  "schemaVersion": "1.0",
  "caseId": "case_001",
  "metricCode": "FAITHFULNESS",
  "metricVersion": "1.0",
  "score": 0.85,
  "status": "COMPLETED",
  "reasoningRef": "evaluation-object://judge-reasoning/001",
  "evidenceRefs": [
    "evaluation-object://evidence/001"
  ],
  "confidence": null
}
```

`confidence` 只有在 Judge 实现具备经过定义的可信度输出时才允许填写，不能把模型随意生成的置信度当作统计意义上的校准概率。

### 10.5 Judge 输出校验

必须验证：

1. 输出符合 Schema。
2. 指标代码与请求一致。
3. Metric Version 一致。
4. 分数范围合法。
5. 必要解释字段存在。
6. 引用证据属于本次授权输入。
7. 不存在未知 Case ID。
8. 不存在越权数据引用。

非法输出必须标记失败或不可用，不得静默修正为通过。

### 10.6 Judge 偏差与校准

需要考虑：

- Judge 与被测模型同源导致的偏差。
- 不同 Judge Model 之间的评分差异。
- Prompt 变化导致的评分漂移。
- 长度偏好。
- 位置偏好。
- 语言偏好。
- 风格偏好。
- 对参考答案的过度依赖。

对重要评测，应通过人工标注样本校准 Judge。

报告应披露 Judge 模型、Prompt 版本和人工校准情况。

### 10.7 Pairwise 比较

如果采用成对比较，必须记录：

- 被比较对象 A。
- 被比较对象 B。
- 样本顺序。
- Judge Model Version。
- Judge Prompt Version。
- 胜负结果。
- 平局结果。
- 无法判断结果。

必要时使用顺序交换测试位置偏差。

不能把 Pairwise 胜率直接解释成绝对正确率。

---

## 11. 人工评审契约

### 11.1 人工评审任务

人工评审由 Java Platform 创建、分配和管理。

评审任务绑定：

- evaluationJobId。
- caseId。
- evaluationResultId。
- metricVersion。
- rubricVersion。
- reviewerId。
- assignmentId。

### 11.2 评审状态

建议：

- PENDING
- ASSIGNED
- IN_PROGRESS
- SUBMITTED
- REVOKED
- EXPIRED

### 11.3 人工评分结构

建议评分记录：

| 字段 | 说明 |
|---|---|
| reviewId | 人工评审 ID |
| evaluationJobId | 评测任务 |
| caseId | 样本 ID |
| reviewerId | 评审人 |
| rubricVersion | 评分规则版本 |
| score | 评分结果 |
| decision | 评审结论 |
| reason | 评分理由 |
| evidenceRefs | 证据引用 |
| submittedAt | 提交时间 |

### 11.4 Rubric

Rubric 表示人工评分标准。

必须明确：

- 评分维度。
- 各维度定义。
- 分数范围。
- 分数解释。
- 必填理由。
- 证据要求。
- 适用样本类型。

Rubric 发布后不可原地修改。

### 11.5 多人评审

支持多个评审人对同一 Case 进行独立评分。

需要保留：

- 每个评审人的原始评分。
- 评分提交时间。
- 评分规则版本。
- 是否需要仲裁。
- 仲裁结果。

不得只保留平均分而丢失原始评审意见。

### 11.6 评审权限

人工评审必须执行：

- Tenant 权限。
- Dataset 权限。
- Evaluation Job 权限。
- Case 访问权限。
- 评审任务分配权限。

评审人只能查看完成当前评审所需的数据。

如果数据集禁止外部人工查看，应拒绝分配人工评审任务。

### 11.7 评分修改

已经提交的评分不得无痕覆盖。

如需更正：

- 创建更正记录。
- 记录原始评分。
- 记录修改人。
- 记录修改原因。
- 记录修改时间。
- 保留审计信息。

---

## 12. Evaluation Result 结果契约

### 12.1 结果层次

评测结果分为四层：

1. Job Summary：任务级汇总。
2. Case Result：样本级结果。
3. Metric Result：指标级结果。
4. Review Result：人工评审结果。

不得将四种结果压缩成一个没有上下文的分数。

### 12.2 Case Result

建议逻辑结构：

```json
{
  "schemaVersion": "1.0",
  "evaluationJobId": "eval_job_001",
  "caseId": "case_001",
  "caseExecutionId": "case_exec_001",
  "executionId": "engine_exec_001",
  "status": "SUCCEEDED",
  "targetVersionId": "agent_version_003",
  "inputHash": "sha256:...",
  "outputRef": "evaluation-object://output/001",
  "metrics": [
    {
      "metricCode": "ANSWER_RELEVANCE",
      "metricVersion": "1.0",
      "value": 0.91,
      "status": "COMPLETED"
    },
    {
      "metricCode": "CITATION_ACCURACY",
      "metricVersion": "1.0",
      "value": 1.0,
      "status": "COMPLETED"
    }
  ],
  "usageRef": "usage://call-group/001",
  "latencyMs": 2300,
  "errorCode": null
}
```

结果中的对象引用必须经过授权访问，不能作为公开永久 URL。

### 12.3 Metric Result

建议字段：

- metricCode。
- metricVersion。
- rawValue。
- normalizedValue。
- scoreStatus。
- direction。
- thresholdResult。
- scorerType。
- scorerVersion。
- evidenceRefs。
- detailsRef。

`scorerType` 建议：

- RULE
- CODE
- PROVIDER_FACT
- LLM_JUDGE
- HUMAN
- AGGREGATED

### 12.4 Job Summary

建议包括：

- totalCases。
- completedCases。
- failedCases。
- skippedCases。
- unknownCases。
- successRate。
- metricAggregates。
- usageSummaryRef。
- costSummaryRef。
- durationMs。
- overallStatus。

每个聚合值必须记录参与计算的 Case 数量和缺失值处理方式。

### 12.5 结果一致性

Java 的评测结果报表是管理侧投影。

Python 保存实际评测执行结果和 Case 事实。

结果通过事件上报，采用至少一次投递和幂等消费。

如果 Java 投影与 Python 执行事实不一致，必须支持受控核对和修复。

---

## 13. 版本对比与回归评测

### 13.1 Comparison

版本对比用于比较两个或多个目标配置。

比较对象可以是：

- Model Version。
- Prompt Version。
- Agent Version。
- Workflow Version。
- RAG Profile。
- Embedding Profile。
- Rerank Profile。

### 13.2 对比前提

有效对比必须尽量保持以下条件一致：

- Dataset Version。
- Case 集合。
- Metric Set Version。
- 评分规则版本。
- 执行模式。
- Judge Model Version。
- Judge Prompt Version。
- 样本预处理规则。
- 结果聚合规则。

如果条件不一致，必须在报告中标明差异。

### 13.3 A/B 对比

允许对同一数据集运行不同目标版本。

必须记录每个 Case 对应的目标版本和执行结果。

不得将 A 的结果和 B 的结果通过不同 Case 集合直接进行无条件比较。

### 13.4 回归评测

回归评测用于发现版本升级后的质量变化。

建议报告：

- 指标变化。
- 新增失败 Case。
- 原失败 Case 是否修复。
- 关键指标退化。
- 安全负例变化。
- 成本变化。
- 延迟变化。
- UNKNOWN 数量变化。

### 13.5 统计显著性

对于需要统计比较的指标，可以在后续版本支持：

- 置信区间。
- Bootstrap。
- 配对样本比较。
- 显著性检验。
- 多重比较修正。

是否采用及其方法必须根据指标类型和样本分布决定。

不得仅凭少量样本的微小分数变化宣称模型质量显著提升。

---

## 14. 评测执行、预算与取消

### 14.1 预算

评测任务必须支持预算限制。

建议预算维度：

- maxCases。
- maxProviderCalls。
- maxTokens。
- maxCost。
- maxDuration。
- maxConcurrency。
- maxJudgeCalls。

具体阈值由平台策略决定。

### 14.2 预算执行

Java 管理评测预算策略。

Python 在执行过程中检查：

- 剩余 Case 数量。
- 剩余执行时间。
- Token 预算。
- Provider 调用预算。
- 并发限制。

当预算耗尽时，应按任务策略停止新 Case，不得继续无限调用 Provider。

### 14.3 Usage

评测产生的模型调用必须遵守 CONTRACT-009 和 CONTRACT-013。

必须区分：

- 被测模型调用 Usage。
- Judge 模型调用 Usage。
- Embedding Usage。
- Rerank Usage。
- 评测辅助模型调用 Usage。

不同用途应具有明确的 `purpose` 或 Usage 维度。

评测失败、取消或流式中断时，已经发生的 Provider 费用仍必须计量。

### 14.4 取消

取消流程：

1. 用户通过 Java Public API 请求取消。
2. Java 检查取消权限。
3. Java 更新取消意图。
4. Java 向 Python 发送取消命令。
5. Python 停止调度新的 Case。
6. Python 尝试取消正在执行的调用。
7. 已发生的 Attempt 和 Usage 事实保留。
8. Python 汇报最终状态。
9. Java 更新任务状态投影。

取消不能删除已经产生的结果和计量事实。

### 14.5 部分成功

任务部分失败时：

- 已成功 Case 保留结果。
- 失败 Case 保留错误信息。
- 未执行 Case 保留未执行状态。
- UNKNOWN Case 单独标识。
- 汇总报告必须说明完整度。

不能把部分成功任务标记为完整成功。

---

## 15. API 契约

以下路径为建议接口，最终应与现有 API 总契约统一。

### 15.1 Java Public API

| 方法 | 路径 | 用途 |
|---|---|---|
| POST | `/api/v1/evaluations/datasets` | 创建数据集 |
| GET | `/api/v1/evaluations/datasets` | 查询数据集 |
| GET | `/api/v1/evaluations/datasets/{datasetId}` | 查询数据集详情 |
| POST | `/api/v1/evaluations/datasets/{datasetId}/versions` | 创建数据集版本 |
| POST | `/api/v1/evaluations/datasets/{datasetId}/publish` | 发布数据集版本 |
| GET | `/api/v1/evaluations/datasets/{datasetId}/versions` | 查询版本列表 |
| POST | `/api/v1/evaluations` | 创建评测任务 |
| GET | `/api/v1/evaluations` | 查询评测任务 |
| GET | `/api/v1/evaluations/{jobId}` | 查询任务详情 |
| POST | `/api/v1/evaluations/{jobId}/cancel` | 取消评测任务 |
| POST | `/api/v1/evaluations/{jobId}/retry` | 创建受控重试 |
| GET | `/api/v1/evaluations/{jobId}/results` | 查询 Case 结果 |
| GET | `/api/v1/evaluations/{jobId}/summary` | 查询任务汇总 |
| GET | `/api/v1/evaluations/{jobId}/comparison` | 查询版本对比 |
| POST | `/api/v1/evaluations/{jobId}/reviews` | 提交人工评分 |
| GET | `/api/v1/evaluations/{jobId}/reviews` | 查询人工评审 |

创建任务、取消任务和评分提交必须执行幂等及权限校验。

### 15.2 Java → Python Internal API

| 方法 | 路径 | 用途 |
|---|---|---|
| POST | `/internal/v1/evaluations` | 创建评测执行 |
| GET | `/internal/v1/evaluations/{jobId}` | 查询执行状态 |
| GET | `/internal/v1/evaluations/{jobId}/results` | 查询执行结果 |
| POST | `/internal/v1/evaluations/{jobId}/cancel` | 取消执行 |
| POST | `/internal/v1/evaluations/{jobId}/resume` | 恢复可恢复任务 |
| POST | `/internal/v1/evaluations/datasets/access-check` | 请求数据访问授权检查 |

长时间评测任务优先使用 MQ 命令提交。

内部 API 与 MQ 必须使用同一套 Command 幂等语义。

### 15.3 Python → Java Internal API

| 方法 | 路径 | 用途 |
|---|---|---|
| POST | `/internal/v1/runtime-events` | 上报评测执行事件 |
| POST | `/internal/v1/usage/reconcile` | 请求 Usage 补充核对 |
| POST | `/internal/v1/authorizations/check` | 动态授权检查 |

Python 不得通过内部 API 修改 Java 的 Dataset Version、Metric Definition 或人工评分记录。

---

## 16. 事件契约

事件 Envelope 沿用 DB-011 和既有 API 事件契约。

### 16.1 Evaluate 命令

建议命令类型：

`Evaluate`

核心字段：

- commandId。
- evaluationJobId。
- tenantId。
- datasetId。
- datasetVersionId。
- manifestHash。
- targetVersionId。
- metricSetVersionId。
- schemaVersion。
- traceparent。

命令不得携带 Provider API Key 或长期授权凭据。

### 16.2 EvaluationStarted

表示 Python 已开始执行评测。

建议包含：

- evaluationJobId。
- executionId。
- datasetVersionId。
- manifestHash。
- startedAt。

### 16.3 EvaluationCaseCompleted

表示一个 Case 执行完成。

建议包含：

- evaluationJobId。
- caseId。
- caseExecutionId。
- executionId。
- status。
- resultRef。
- completedAt。

### 16.4 EvaluationMetricComputed

表示一个指标已完成计算。

建议包含：

- evaluationJobId。
- caseId。
- metricCode。
- metricVersion。
- scorerType。
- scoreStatus。
- resultRef。

### 16.5 EvaluationFinished

表示整个评测任务执行结束。

建议包含：

- evaluationJobId。
- executionId。
- status。
- totalCases。
- completedCases。
- failedCases。
- unknownCases。
- summaryRef。
- finishedAt。

### 16.6 事件规则

1. Python 在本地事务中持久化结果和 Outbox 事件。
2. Relay 负责投递。
3. Java Inbox 负责去重。
4. 同一 Case Result 重复投递不得产生重复结果。
5. 同一 Job 的状态更新必须遵循版本或序列保护。
6. 迟到事件不能覆盖更新的任务状态。
7. EvaluationFinished 不能导致遗漏尚未确认的 Case 结果。
8. 事件丢失必须能够通过执行事实核对恢复。

---

## 17. 错误码

建议错误码：

| 错误码 | 说明 |
|---|---|
| EVAL_DATASET_NOT_FOUND | 数据集不存在 |
| EVAL_DATASET_VERSION_NOT_FOUND | 数据集版本不存在 |
| EVAL_DATASET_VERSION_NOT_PUBLISHED | 数据集版本未发布 |
| EVAL_DATASET_SCHEMA_INVALID | 数据集 Schema 不合法 |
| EVAL_DATASET_HASH_MISMATCH | 数据集内容 Hash 不匹配 |
| EVAL_DATASET_ACCESS_DENIED | 无权访问数据集 |
| EVAL_SAMPLE_INVALID | 评测样本无效 |
| EVAL_TARGET_NOT_FOUND | 被测对象不存在 |
| EVAL_TARGET_VERSION_INVALID | 被测对象版本无效 |
| EVAL_METRIC_NOT_FOUND | 指标不存在 |
| EVAL_METRIC_VERSION_INVALID | 指标版本无效 |
| EVAL_METRIC_INPUT_INVALID | 指标输入无效 |
| EVAL_CONFIG_INVALID | 评测配置无效 |
| EVAL_MANIFEST_HASH_MISMATCH | 评测 Manifest Hash 不匹配 |
| EVAL_BUDGET_EXCEEDED | 评测预算超限 |
| EVAL_CASE_EXECUTION_FAILED | Case 执行失败 |
| EVAL_CASE_TIMEOUT | Case 执行超时 |
| EVAL_JUDGE_FAILED | Judge 执行失败 |
| EVAL_JUDGE_OUTPUT_INVALID | Judge 输出不合法 |
| EVAL_REVIEW_NOT_ASSIGNED | 当前用户未被分配评审任务 |
| EVAL_REVIEW_ALREADY_SUBMITTED | 评审已经提交 |
| EVAL_RUBRIC_VERSION_INVALID | 评分规则版本无效 |
| EVAL_RESULT_NOT_FOUND | 评测结果不存在 |
| EVAL_RESULT_ACCESS_DENIED | 无权查看评测结果 |
| EVAL_COMPARISON_INCOMPATIBLE | 对比条件不兼容 |
| EVAL_EXECUTION_UNKNOWN | 评测执行结果未知 |

错误结构遵循 CONTRACT-002。

---

## 18. 数据库映射与持久化边界

### 18.1 Java Platform

现有数据字典已经定义以下逻辑实体：

`ai_evaluation_dataset`

关键字段：

- code。
- version。
- sample_object_ref。
- source_policy。
- acl_policy。
- hash。
- status。

约束：

- Tenant 范围内 Dataset Code 和 Version 唯一。
- 样本对象使用受限引用。
- 数据集版本不可变。

`ai_evaluation_job`

关键字段：

- task_id。
- dataset_id。
- dataset_version。
- config_json。
- status_projection。

约束：

- 引用 `platform_task`。
- 绑定 Dataset Version。
- 结果由 Python 执行，Java 管理任务和投影。

### 18.2 Python AI Engine

现有数据字典已经定义：

`evaluation_result`

关键字段：

- execution_id。
- platform_job_id。
- case_id。
- metric。
- version。
- output_ref。

约束：

- 关联 `engine_execution`。
- Job / Case / Metric Version 具备唯一性约束。
- 结果通过事件上报 Java。

### 18.3 数据职责

| 数据 | 权威服务 |
|---|---|
| Dataset 元数据 | Java |
| Dataset Version | Java |
| Dataset ACL | Java |
| Evaluation Job 元数据 | Java |
| Metric Definition | Java |
| Rubric Definition | Java |
| 人工 Review | Java |
| Case Execution 事实 | Python |
| 自动 Metric Result | Python |
| Judge 执行事实 | Python |
| 评测执行输出 | Python |
| 结果报表投影 | Java |

### 18.4 数据库隔离

必须遵守：

- Java 只连接 `platform_db`。
- Python 只连接 `ai_engine_db`。
- 两库之间不建立跨库外键。
- 不允许跨库 JOIN。
- Python 不直接修改 Java 评测元数据。
- Java 不直接修改 Python 评测执行事实。
- 通过 API、MQ 和 Outbox / Inbox 交换数据。

### 18.5 物理模型边界

本文定义的是跨服务契约。

不代表当前数据字典中已经包含本文所有逻辑字段。

如果未来需要新增：

- Metric Definition。
- Metric Set Version。
- Rubric。
- Case Execution。
- Judge Result。
- Evaluation Comparison。

必须通过对应 DB 文档更新完成数据模型设计，不能直接把本文逻辑字段视为已经落库的列。

---

## 19. 安全、隐私与生命周期

### 19.1 评测数据安全

评测数据可能包含：

- 企业内部文档。
- 用户对话。
- 客户数据。
- 业务系统数据。
- 模型输入与输出。
- 人工标注结果。

所有数据必须遵循租户隔离和数据分类策略。

### 19.2 Judge 数据外发

使用外部 Judge Provider 前必须检查：

- Dataset 是否允许外部模型处理。
- 样本是否已经脱敏。
- Judge Provider 是否被授权。
- 当前租户是否允许该模型。
- 当前预算是否允许调用。
- Secret Lease 是否有效。

不允许通过更换 Judge 模型绕过数据集外发限制。

### 19.3 结果访问

评测结果可能包含敏感输入、输出和证据。

默认建议：

- Java 保存元数据和结果索引。
- Python 保存执行事实和必要输出引用。
- 原始输入和输出通过受控对象引用访问。
- 访问时重新执行授权检查。
- 导出操作单独授权和审计。

### 19.4 日志安全

普通日志不得记录：

- 完整数据集样本。
- 未脱敏的参考答案。
- 完整 Prompt。
- 完整模型响应。
- Provider API Key。
- Secret Lease 原始凭据。
- 私有文档正文。

日志优先记录 ID、Hash、时间、状态、错误码和必要的脱敏摘要。

### 19.5 删除

数据集删除必须遵循平台数据生命周期规则。

建议流程：

1. Java 将 Dataset 标记为 DELETING。
2. Java 立即撤销新的访问授权。
3. Java 发出清理命令。
4. Python 清理受管理的评测执行派生数据。
5. 对象存储执行相应删除。
6. 清理结果回传 Java。
7. Java 确认完成后标记 DELETED。

历史审计记录是否保留，应按保留策略执行，不得因为删除样本而无条件删除必要审计事实。

### 19.6 结果保留

结果保留策略应区分：

- Dataset 原始样本。
- Dataset Version。
- Case Execution。
- 模型输入输出。
- Judge 结果。
- 人工评审。
- 聚合报告。
- Usage 和审计记录。

不同数据类型可以具有不同保留期限。

具体期限由数据生命周期策略决定。

---

## 20. 可观测性与审计

每个 Evaluation Job 应能够关联：

- tenantId。
- userId。
- evaluationJobId。
- taskId。
- executionId。
- datasetId。
- datasetVersionId。
- caseId。
- targetVersionId。
- metricSetVersionId。
- traceId。
- manifestHash。

建议监控指标：

| 指标 | 说明 |
|---|---|
| evaluation_job_total | 评测任务总数 |
| evaluation_job_success_total | 成功任务数 |
| evaluation_job_failed_total | 失败任务数 |
| evaluation_job_unknown_total | 未知状态任务数 |
| evaluation_case_total | Case 总数 |
| evaluation_case_success_total | 成功 Case 数 |
| evaluation_case_failure_total | 失败 Case 数 |
| evaluation_case_latency | Case 执行延迟 |
| evaluation_judge_failure_total | Judge 失败次数 |
| evaluation_usage_unknown_total | Usage 未知数量 |
| evaluation_budget_exceeded_total | 预算超限次数 |
| evaluation_review_pending | 待人工评审数量 |

指标标签应控制基数。

不得把以下字段作为无限增长的 Metrics Label：

- evaluationJobId。
- caseId。
- userId。
- prompt。
- 样本正文。
- 原始 URL。

审计应记录：

- Dataset 创建和发布。
- Dataset Version 变更。
- Evaluation Job 创建和取消。
- Metric Set 发布。
- Rubric 发布。
- 人工评分提交和更正。
- 结果导出。
- 评测权限变化。

---

## 21. 自动化契约测试

### 21.1 Dataset 测试

- 创建数据集。
- 创建新版本。
- 发布后修改样本。
- 重复 Case ID。
- Schema 不合法。
- 内容 Hash 不匹配。
- 未授权读取。
- 跨租户读取。
- 脱敏策略不允许外部 Provider。
- 删除期间读取。

### 21.2 Evaluation Job 测试

- 正常创建任务。
- 不存在的数据集。
- 未发布的数据集版本。
- 无效目标版本。
- Metric Set 不存在。
- Manifest Hash 不匹配。
- 重复命令。
- Job 取消。
- Job 部分成功。
- Job UNKNOWN。
- 预算耗尽。

### 21.3 Metric 测试

- 确定性指标正常计算。
- 指标输入不完整。
- 指标版本不匹配。
- 指标缺失。
- 权重变化。
- 归一化规则变化。
- 阈值判断。
- 聚合结果可复现。

### 21.4 Judge 测试

- 正常 Judge。
- 输出 Schema 不合法。
- 非法分数。
- 未知 Case ID。
- Judge 超时。
- Judge Usage 不完整。
- Judge Prompt 版本变化。
- Judge Model 版本变化。
- Judge 与人工评分差异。
- Judge 访问未经授权的样本。

### 21.5 人工评审测试

- 未分配评审人提交评分。
- 重复提交。
- Rubric 版本变化。
- 多人独立评分。
- 评分更正。
- 仲裁。
- 评审人权限撤销。
- 数据集禁止人工查看。

### 21.6 结果与对比测试

- 重复结果事件。
- 事件乱序。
- 结果迟到。
- Job 结束但 Case 未全部确认。
- 不同 Dataset Version 对比。
- 不同 Metric Version 对比。
- 不同 Judge Model 对比。
- REAL 与 MOCK 混合。
- 结果导出越权。

### 21.7 安全与计量测试

- 跨租户数据集访问。
- 未授权 Provider 外发。
- Secret 泄露。
- 评测取消后仍产生 Provider Usage。
- 多 Attempt 费用完整记录。
- Usage 重复事件去重。
- UNKNOWN 不被计为零。
- 删除后结果正文无法越权访问。

---

## 22. 验收标准

### L1：结构验收

- Dataset、Version、Sample、Job、Case Execution、Metric、Result、Review 定义完整。
- Java 与 Python 职责明确。
- 评测类型和执行状态统一。
- 人工评分与自动 Judge 分离。
- Usage 归属明确。

### L2：Schema 验收

- Dataset Schema 可校验。
- Evaluation Job Schema 可校验。
- Metric Result Schema 可校验。
- Judge Request / Response Schema 可校验。
- Human Review Schema 可校验。
- Event Schema 可校验。
- 所有引用可解析。

### L3：语义验收

- 已发布 Dataset Version 不可变。
- Job 绑定固定数据集版本和目标版本。
- Case 结果不被覆盖。
- 指标缺失不等于零分。
- Judge 不等于绝对真值。
- 人工评分可追溯。
- UNKNOWN 状态不被错误归类。
- 评测 Usage 进入唯一账本。
- 结果访问遵守当前授权。

### L4：兼容性验收

- Java 与 Python 使用同一评测协议。
- Evaluate 命令具备幂等性。
- EvaluationFinished 事件可去重。
- 评测结果可核对。
- Metric Version 可以复现。
- Judge Version 可以追溯。
- REAL、MOCK、REPLAY、HYBRID 不会混淆。
- 与 CONTRACT-003、004、009、012、013 的约束保持一致。

---

## 23. 待决策事项

以下事项保持待决策，不在本文中擅自冻结。

| 决策编号 | 决策主题 | 待明确内容 |
|---|---|---|
| EVAL-DEC-001 | Dataset Schema | 样本 Schema 版本管理方式 |
| EVAL-DEC-002 | Dataset Storage | 样本对象存储和引用策略 |
| EVAL-DEC-003 | Dataset Import | 导入、校验和脱敏流程 |
| EVAL-DEC-004 | Dataset Version | 版本号和发布规则 |
| EVAL-DEC-005 | Metric Registry | 指标注册和实现版本管理 |
| EVAL-DEC-006 | Metric Aggregation | 多指标聚合和缺失值处理 |
| EVAL-DEC-007 | Threshold Policy | 评测阈值配置方式 |
| EVAL-DEC-008 | Judge Framework | Judge 适配和评分框架 |
| EVAL-DEC-009 | Judge Calibration | Judge 人工校准方法 |
| EVAL-DEC-010 | Human Review | 人工评审分配和仲裁机制 |
| EVAL-DEC-011 | Pairwise Evaluation | 成对比较和统计规则 |
| EVAL-DEC-012 | Evaluation Concurrency | Case 并发与执行隔离 |
| EVAL-DEC-013 | Evaluation Budget | 预算预留和停止策略 |
| EVAL-DEC-014 | Result Retention | 结果、输出和证据保留策略 |
| EVAL-DEC-015 | Evaluation Comparison | 版本对比兼容性规则 |
| EVAL-DEC-016 | Evaluation Export | 结果导出与脱敏规则 |
| EVAL-DEC-017 | Regression Gate | 是否将评测结果接入发布门禁 |
| EVAL-DEC-018 | Evaluation Replay | 历史执行重放规则 |
| EVAL-DEC-019 | Evaluation Sampling | 数据集抽样和分层采样方法 |
| EVAL-DEC-020 | Evaluation Report | 报告结构和可视化规范 |

决策冻结后，必须同步更新相关 API、DB、架构和测试契约。

---

## 24. 最终约束总结

1. Java Platform 管理数据集、版本、评测任务、权限、指标定义和报告。
2. Python AI Engine 负责实际评测执行、自动评分和执行事实。
3. React 只访问 Java Public API。
4. Dataset Version 发布后不可原地修改。
5. Evaluation Job 必须绑定固定 Dataset Version。
6. Evaluation Job 必须绑定固定目标版本和 Metric Set Version。
7. 每个 Case 必须保留独立执行结果。
8. 历史 Case Result 不允许无痕覆盖。
9. Metric Definition 的计算语义必须版本化。
10. 指标缺失不能自动解释为零分。
11. LLM-as-a-Judge 不是绝对真值。
12. Judge 必须记录 Model Version、Prompt Version 和评分规则版本。
13. 人工评分必须保留评审人、Rubric 和修改历史。
14. 版本对比必须披露 Dataset、Metric 和 Judge 等条件差异。
15. REAL、MOCK、REPLAY、HYBRID 执行模式必须明确区分。
16. 评测不能绕过租户隔离、动态授权和数据外发策略。
17. 评测产生的 Provider Usage 必须进入 CONTRACT-009 定义的唯一 Usage Ledger。
18. 评测 UNKNOWN 不等于 FAILED，也不等于零费用。
19. Java 结果投影必须能够与 Python 执行事实核对。
20. 评测结果只能作为发布和治理决策的证据之一，不能替代授权、安全与人工治理。

---

**文档状态：V1.0-DRAFT**

**完成范围：** 评测数据集、版本、任务、Case 执行、指标、Judge、人工评分、结果汇总、版本对比、Usage、事件和安全边界。

**尚未完成：**

- 机器可读 Schema 实际落盘。
- Evaluation OpenAPI 实际生成。
- Metric Registry 实际实现。
- Dataset 样本管理与脱敏实现。
- Judge Adapter 实现。
- 人工评审工作流实现。
- 数据库 DDL 和迁移执行。
- 自动化契约测试。
- 待决策事项冻结。

本文定义目标契约，不代表上述功能已经实现或通过验收。