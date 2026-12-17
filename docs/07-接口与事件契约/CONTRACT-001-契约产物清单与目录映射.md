# 契约产物清单与目录映射

**文档编号：** CONTRACT-001  
**版本：** V1.0-DRAFT  
**所属项目：** Enterprise AI Agent / RAG Platform  
**所属阶段：** 07-接口与事件契约  
**关联架构：** ARCH-011《API 契约、内部服务通信与接口治理架构设计》  
**主要来源：** `docs/07-接口与事件契约/API契约.md`  
**文档性质：** 契约资产规划与来源映射  
**当前状态：** 规划基线，尚未生成全部机器可读契约文件

---

# 1. 文档目的

本文件用于建立企业级 AI Agent / RAG 平台的契约资产清单，明确：

1. 项目需要建立哪些机器可读契约文件。
2. 每个契约文件应该放在哪个目录。
3. 每个契约文件对应哪些已有设计内容。
4. 哪些内容已经在现有文档中定义。
5. 哪些内容尚未形成机器可读文件。
6. 哪些内容需要进一步明确后才能冻结。
7. API 文档、事件契约、安全契约和兼容性规则之间如何关联。

本文件不负责实现接口，也不负责生成全部 OpenAPI 或 JSON Schema 文件。

## 1.1 核心原则

采用双层文档体系：

| 层级 | 存放位置 | 职责 |
|---|---|---|
| 机器可读契约层 | `contracts/` | 保存 OpenAPI、JSON Schema、错误码、兼容性策略和测试 Fixture |
| 设计说明层 | `docs/07-接口与事件契约/` | 说明契约设计、接口语义、使用约束、版本管理和变更规则 |

两层职责不能混淆。

- `contracts/` 是机器可读契约的规范来源。
- `docs/07-接口与事件契约/` 是面向开发人员的解释和治理文档。
- 不允许两个目录分别维护一套互相独立的接口字段定义。
- 如果设计说明与机器可读契约发生冲突，需要先确定正式修订，再同步另一层。

---

# 2. 现有来源与事实基线

## 2.1 已知来源文件

| 来源编号 | 文件 | 当前用途 |
|---|---|---|
| SRC-001 | `docs/07-接口与事件契约/API契约.md` | 公网 API、内部 API、SSE、MQ、安全票据和错误规则的目标契约 |
| SRC-002 | `docs/02-系统架构/Java-Python职责边界.md` | Java 与 Python 的职责划分 |
| SRC-003 | `docs/02-系统架构/总体架构.md` | 整体系统架构 |
| SRC-004 | `docs/05-Python-AI架构/ARCH-003-Python-AI-Engine详细架构.md` | Python AI Engine 执行架构 |
| SRC-005 | `docs/05-Python-AI架构/Agent工具与记忆设计.md` | Agent、Tool、Memory 相关设计 |
| SRC-006 | `docs/06-数据库设计/数据字典.md` | 数据实体、字段和状态定义 |
| SRC-007 | `docs/09-安全设计/安全设计.md` | 认证、授权、Delegation 和安全边界 |

说明：

- SRC-001 是本阶段建立契约资产的主要直接来源。
- 其他来源用于补充业务职责、数据结构和安全语义。
- 不能仅凭某个数据库字段存在，就推断其对应 API 已经正式定义。
- 不能仅凭某个架构概念存在，就推断其 JSON Schema 已经完成。

## 2.2 当前目标契约的明确事实

SRC-001 已经明确以下设计基线：

| 编号 | 已明确事项 | 说明 |
|---|---|---|
| FACT-001 | 公网 API 只经过 Java | `/api/v1/**` |
| FACT-002 | Python 使用内部 API | `/internal/v1/**` |
| FACT-003 | ID 使用十进制字符串 | 避免 JavaScript 大整数精度问题 |
| FACT-004 | 时间使用 UTC ISO 时间 | 统一时间表达 |
| FACT-005 | 金额使用 Decimal 字符串与 currency | 避免浮点金额误差 |
| FACT-006 | 统一响应结构 | `{data, traceId}` |
| FACT-007 | 统一错误结构 | `{error, traceId}` |
| FACT-008 | 管理操作使用 If-Match | 防止并发覆盖 |
| FACT-009 | 特定创建操作使用 Idempotency-Key | 避免重复创建和重复副作用 |
| FACT-010 | Java 管理配置与治理 | Python 不负责平台配置发布 |
| FACT-011 | Python 执行 AI 任务 | Java 负责业务授权和状态投影 |
| FACT-012 | Delegation 采用短期签名票据 | 服务身份不能替代用户授权 |
| FACT-013 | SSE 通过 Java 对外代理 | Python 内部执行事件不能直接暴露给浏览器 |
| FACT-014 | MQ 使用 Outbox/Inbox | 至少一次投递与幂等消费 |
| FACT-015 | Usage 由 Java 形成唯一账本 | Python 提供原始计量事实 |
| FACT-016 | 未知外部副作用结果不能盲目重试 | UNKNOWN 必须进入裁决流程 |
| FACT-017 | 契约变更需要版本治理 | 不能直接修改原型接口并假定兼容 |

以上事实是本次目录映射的来源基线，不代表相关机器可读文件已经存在。

---

# 3. 目标目录结构

## 3.1 仓库根目录

建议采用以下结构：

```text
contracts/
├── README.md
│
├── openapi/
│   ├── README.md
│   ├── java-platform/
│   │   ├── public-v1.yaml
│   │   └── internal-v1.yaml
│   │
│   ├── python-ai-engine/
│   │   └── internal-v1.yaml
│   │
│   └── common/
│       ├── schemas/
│       │   ├── common.yaml
│       │   ├── error.yaml
│       │   ├── pagination.yaml
│       │   ├── identifiers.yaml
│       │   └── timestamps.yaml
│       │
│       └── parameters/
│           ├── idempotency-key.yaml
│           ├── if-match.yaml
│           └── last-event-id.yaml
│
├── events/
│   ├── README.md
│   ├── common/
│   │   ├── envelope.schema.json
│   │   └── metadata.schema.json
│   │
│   ├── commands/
│   │   ├── execute-run.schema.json
│   │   ├── cancel-run.schema.json
│   │   ├── resume-run.schema.json
│   │   ├── process-document.schema.json
│   │   ├── delete-document.schema.json
│   │   ├── activate-generation.schema.json
│   │   └── evaluate.schema.json
│   │
│   ├── messages/
│   │   ├── run-status-changed.schema.json
│   │   ├── usage-measured.schema.json
│   │   ├── document-ready.schema.json
│   │   ├── document-deleted.schema.json
│   │   └── evaluation-finished.schema.json
│   │
│   └── sse/
│       ├── event-envelope.schema.json
│       ├── run-events.schema.json
│       └── event-types.yaml
│
├── errors/
│   ├── README.md
│   ├── error-response.schema.json
│   ├── error-catalog.yaml
│   └── modules/
│       ├── common.yaml
│       ├── auth.yaml
│       ├── model.yaml
│       ├── kb.yaml
│       ├── agent.yaml
│       ├── run.yaml
│       ├── approval.yaml
│       └── file.yaml
│
├── security/
│   ├── README.md
│   ├── delegation.schema.json
│   ├── manifest.schema.json
│   ├── authorization-context.schema.json
│   ├── validation-receipt.schema.json
│   ├── secret-lease.schema.json
│   └── approval-ticket.schema.json
│
└── compatibility/
    ├── README.md
    ├── version-policy.yaml
    ├── breaking-change-policy.yaml
    ├── deprecation-policy.yaml
    ├── contract-consumers.yaml
    ├── compatibility-matrix.yaml
    └── fixtures/
        ├── positive/
        └── negative/
```

## 3.2 设计说明文档目录

```text
docs/
└── 07-接口与事件契约/
    ├── README.md
    │
    ├── 01-契约总览/
    ├── 02-OpenAPI/
    ├── 03-消息事件/
    ├── 04-错误码/
    ├── 05-安全契约/
    └── 06-兼容性治理/
```

说明：

1. 以上是建议目标结构。
2. `contracts/` 中的文件是实际需要逐步创建的契约资产。
3. `docs/07-接口与事件契约/` 中的文件是设计说明、索引和使用规范。
4. 不要在两个目录中重复维护完整的字段定义。
5. 原有 `docs/07-接口与事件契约/API契约.md` 应保留为来源文件，后续明确迁移关系后再决定是否归档或重命名。
6. 原有五个只有 `.gitkeep` 的分类目录不代表已经存在契约文件。

---

# 4. 契约资产总清单

## 4.1 OpenAPI 契约

| 编号 | 目标文件 | 契约范围 | 主要来源 | 当前状态 |
|---|---|---|---|---|
| OA-001 | `contracts/openapi/java-platform/public-v1.yaml` | Java 公网 API | SRC-001 §2 | VALIDATED |
| OA-002 | `contracts/openapi/java-platform/internal-v1.yaml` | Java 内部 API | SRC-001 §4 | VALIDATED |
| OA-003 | `contracts/openapi/python-ai-engine/internal-v1.yaml` | Python 内部 API | SRC-001 §3 | VALIDATED |
| OA-004 | `contracts/openapi/common/schemas/common.yaml` | 公共 Schema | SRC-001 §1 | 待创建 |
| OA-005 | `contracts/openapi/common/schemas/error.yaml` | API 错误响应 Schema | SRC-001 §1 | 待创建 |
| OA-006 | `contracts/openapi/common/schemas/pagination.yaml` | 分页结构 | SRC-001 §1 | 待创建 |
| OA-007 | `contracts/openapi/common/schemas/identifiers.yaml` | ID 规范 | SRC-001 §1 | 待创建 |
| OA-008 | `contracts/openapi/common/schemas/timestamps.yaml` | 时间规范 | SRC-001 §1 | 待创建 |
| OA-009 | `contracts/openapi/common/parameters/idempotency-key.yaml` | 幂等请求头 | SRC-001 §1 | 待创建 |
| OA-010 | `contracts/openapi/common/parameters/if-match.yaml` | 并发控制请求头 | SRC-001 §1 | 待创建 |
| OA-011 | `contracts/openapi/common/parameters/last-event-id.yaml` | SSE 续传请求头 | SRC-001 §6 | 待创建 |

### OA-001：Java 公网 API

负责对 React 提供唯一公网 API 入口。

预计覆盖：

- 认证与当前用户。
- 租户、用户、角色。
- 资源 ACL。
- Provider 与 Model。
- Prompt。
- Agent、Tool、Workflow。
- 版本管理与发布。
- Knowledge Base 与 Document。
- RAG Search。
- AI Run。
- Task。
- Conversation 与 Message。
- Evaluation。
- Usage 与 Audit。
- Approval。
- SSE 事件订阅。

约束：

- React 不允许直接调用 Python 内部执行 API。
- 不允许在公网 API 中暴露 Python 内部数据库结构。
- 不允许通过浏览器提交执行 Key 或永久权限票据。

### OA-002：Java 内部 API

负责 Java 对内部服务和执行结果进行治理。

对应 SRC-001 §4 的 Python → Java 调用。

主要接口：

| 接口 | 用途 |
|---|---|
| `/internal/v1/authorizations/check` | 当前授权校验 |
| `/internal/v1/runs/{runId}/manifest` | 获取固定执行 Manifest |
| `/internal/v1/secret-leases` | 申请短期秘密租约 |
| `/internal/v1/approvals/{approvalId}/consume` | 原子消费审批票据 |
| `/internal/v1/runtime-events` | 接收运行事实和计量事实 |
| `/internal/v1/tools/{toolVersionId}/business-call` | 受控平台业务调用 |

### OA-003：Python 内部 API

负责 Java 向 Python AI Engine 提交执行请求和查询执行事实。

对应 SRC-001 §3。

主要接口：

| 接口 | 用途 |
|---|---|
| `/internal/v1/definitions/validate` | 定义校验 |
| `/internal/v1/executions` | 创建执行 |
| `/internal/v1/executions/{runId}` | 查询执行 |
| `/internal/v1/executions/{runId}/events` | 查询持久化事件 |
| `/internal/v1/executions/{runId}/cancel` | 取消执行 |
| `/internal/v1/executions/{runId}/resume` | 恢复执行 |
| `/internal/v1/retrievals` | RAG 检索 |
| `/internal/v1/providers/test` | Provider 连接测试 |
| `/internal/v1/reconciliation` | 跨服务事实对账 |

注意：

长任务可以通过 MQ 提交命令。内部 HTTP API 与 MQ 消费必须共用 command 去重语义，不能形成两条互相独立的重复执行路径。

---

## 4.2 事件与消息契约

| 编号 | 目标文件 | 契约范围 | 主要来源 | 当前状态 |
|---|---|---|---|---|
| EV-001 | `contracts/events/envelope/event-envelope.schema.json` | 统一消息信封 | SRC-001 §7 | VALIDATED |
| EV-002 | `contracts/events/envelope/metadata.schema.json` | 消息元数据 | SRC-001 §7 | VALIDATED |
| EV-003 | `contracts/events/commands/execute-run.schema.json` | 创建执行命令 | SRC-001 §7 | VALIDATED |
| EV-004 | `contracts/events/commands/cancel-run.schema.json` | 取消执行命令 | SRC-001 §7 | VALIDATED |
| EV-005 | `contracts/events/commands/resume-run.schema.json` | 恢复执行命令 | SRC-001 §7 | VALIDATED |
| EV-006 | `contracts/events/commands/process-document.schema.json` | 文档处理命令 | SRC-001 §7 | VALIDATED |
| EV-007 | `contracts/events/commands/delete-document.schema.json` | 文档删除命令 | SRC-001 §7 | VALIDATED |
| EV-008 | `contracts/events/commands/activate-generation.schema.json` | Generation 激活命令 | SRC-001 §7 | VALIDATED |
| EV-009 | `contracts/events/commands/evaluate.schema.json` | 评估命令 | SRC-001 §7 | VALIDATED |
| EV-010 | `contracts/events/messages/run-status-changed.schema.json` | 运行状态事实 | SRC-001 §7 | VALIDATED |
| EV-011 | `contracts/events/messages/usage-measured.schema.json` | Usage 计量事实 | SRC-001 §7 | VALIDATED |
| EV-012 | `contracts/events/messages/document-ready.schema.json` | 文档就绪事实 | SRC-001 §7 | VALIDATED |
| EV-013 | `contracts/events/messages/document-deleted.schema.json` | 文档删除完成事实 | SRC-001 §7 | VALIDATED |
| EV-014 | `contracts/events/messages/evaluation-finished.schema.json` | 评估完成事实 | SRC-001 §7 | VALIDATED |
| EV-015 | `contracts/events/sse/event-envelope.schema.json` | SSE 事件封装 | SRC-001 §6 | VALIDATED |
| EV-016 | `contracts/events/sse/run-events.schema.json` | Run SSE 事件结构 | SRC-001 §6 | VALIDATED |
| EV-017 | `contracts/events/sse/event-types.yaml` | SSE 事件类型目录 | SRC-001 §6 | VALIDATED |

### 事件分类规则

必须区分三类事件：

| 类型 | 方向 | 作用 |
|---|---|---|
| MQ Command | Java → Python | 请求 Python 执行某项工作 |
| MQ Event | Python → Java | Python 向 Java 报告已经发生的事实 |
| SSE Event | Python → Java → React | 将执行过程中的事件安全地转发给前端 |

不能把三种事件混为同一个协议。

### MQ Topic 基线

| Topic | 方向 | 类型 |
|---|---|---|
| `platform.ai.commands` | Java → Python | Command |
| `engine.platform.events` | Python → Java | Event |

### 已明确的 Command

| 消息名称 | 用途 |
|---|---|
| ExecuteRun | 执行 Agent 或 Workflow |
| CancelRun | 取消执行 |
| ResumeRun | 恢复执行 |
| ProcessDocument | 文档处理 |
| DeleteDocument | 删除文档及其衍生数据 |
| ActivateGeneration | 激活指定 Generation |
| Evaluate | 执行评估 |

### 已明确的 Event

| 消息名称 | 用途 |
|---|---|
| RunStatusChanged | Run 状态变化 |
| UsageMeasured | 原始 Usage 计量事实 |
| DocumentReady | 文档处理完成 |
| DocumentDeleted | 文档删除完成 |
| EvaluationFinished | 评估任务完成 |

### 重要字段语义

消息信封至少需要覆盖：

- `schemaVersion`
- `eventId`
- `commandId`
- `producer`
- `type`
- `tenantId`
- `runId`
- `aggregateVersion`
- `manifestHash`
- `occurredAt`
- `traceparent`
- `payloadRef`

其中可选字段必须根据消息类型定义，不能要求所有消息都携带 `runId`。

另外，必须区分：

| 字段 | 含义 |
|---|---|
| `eventId` | 单条事件的唯一标识 |
| `commandId` | 命令的幂等标识 |
| `eventSeq` | Run 内事件顺序 |
| `aggregateVersion` | 业务聚合版本 |

这些字段不能相互替代。

---

## 4.3 错误码契约

| 编号 | 目标文件 | 契约范围 | 主要来源 | 当前状态 |
|---|---|---|---|---|
| ER-001 | `contracts/errors/error-response.schema.json` | 统一错误响应结构 | SRC-001 §1 | 待创建 |
| ER-002 | `contracts/errors/error-catalog.yaml` | 全局错误码注册表 | SRC-001 §1 | 待创建 |
| ER-003 | `contracts/errors/modules/common.yaml` | 公共错误码 | SRC-001 §1 | VALIDATED |
| ER-004 | `contracts/errors/modules/auth.yaml` | 认证授权错误码 | SRC-001 §1、§5 | VALIDATED |
| ER-005 | `contracts/errors/modules/model.yaml` | 模型配置错误码 | SRC-001 §2、§3 | VALIDATED |
| ER-006 | `contracts/errors/modules/kb.yaml` | 知识库错误码 | SRC-001 §2、§3 | VALIDATED |
| ER-007 | `contracts/errors/modules/agent.yaml` | Agent、Tool、Workflow 错误码 | SRC-001 §2、§3、§5 | VALIDATED |
| ER-008 | `contracts/errors/modules/run.yaml` | Run 与 Task 错误码 | SRC-001 §2、§3、§6 | VALIDATED |
| ER-009 | `contracts/errors/modules/approval.yaml` | 审批错误码 | SRC-001 §4、§5 | VALIDATED |
| ER-010 | `contracts/errors/modules/file.yaml` | 文件与对象存储错误码 | SRC-001 §2、§7 | VALIDATED |
| ER-011 | `contracts/errors/modules/config.yaml` | 配置发布校验错误码 | DEC-DB-001 裁定三 | VALIDATED |
| ER-012 | `contracts/errors/modules/tenant.yaml` | 租户与组织错误码 | DEC-API-005 | VALIDATED |
| ER-013 | `contracts/errors/modules/sec.yaml` | 安全与授权上下文错误码 | DEC-API-006 | VALIDATED |
| ER-014 | `contracts/errors/modules/eval.yaml` | 模型评测错误码（暂无已注册码） | CONTRACT-014 | VALIDATED |

### 错误响应结构基线

```json
{
  "error": {
    "code": "ERROR_CODE",
    "message": "Human readable message",
    "details": {
      "errors": [
        {
          "path": "/nodes/0",
          "code": "VALIDATION_ERROR",
          "message": "Invalid node configuration",
          "nodeId": "node-001",
          "edgeId": "edge-001"
        }
      ]
    }
  },
  "traceId": "trace-001"
}
```

字段说明：

- `error.code`：机器可识别的稳定错误码。
- `error.message`：面向调用方的可读信息。
- `error.details`：可选的结构化错误详情。
- `path`：使用 JSON Pointer。
- `nodeId`、`edgeId`：在图结构校验场景中按需提供。
- `traceId`：用于跨服务排障。

### 错误码治理规则

错误码必须全局唯一。

每个错误码至少定义：

| 属性 | 说明 |
|---|---|
| code | 稳定错误码 |
| module | 所属业务模块 |
| description | 错误含义 |
| httpStatus | HTTP 映射 |
| retryable | 是否允许重试 |
| retryCondition | 重试成立的前提 |
| exposure | 是否允许暴露给外部调用方 |
| owner | 负责模块 |
| sinceVersion | 首次引入版本 |

不能只根据 HTTP 状态码判断是否允许重试。

例如：

- 503 不代表任何业务操作都可以无条件重试。
- 504 不代表外部副作用没有发生。
- UNKNOWN 必须结合幂等键、外部业务键和对账结果进行裁决。

### 已明确的 HTTP 状态语义

| HTTP | 语义 |
|---|---|
| 401 | 未认证 |
| 403 | 已认证但无对应动作权限 |
| 404 | 资源不存在，或通过隐藏资源策略避免泄露越权信息 |
| 409 | 幂等冲突或状态冲突 |
| 412 | 版本冲突 |
| 422 | Schema 或图结构校验失败 |
| 428 | 缺少 If-Match |
| 429 | 预算或限流限制 |
| 503 | 依赖服务不可用 |
| 504 | 执行截止时间超时 |

---

## 4.4 安全契约

| 编号 | 目标文件 | 契约范围 | 主要来源 | 当前状态 |
|---|---|---|---|---|
| SC-001 | `contracts/security/delegation.schema.json` | Delegation 票据 | SRC-001 §5、SRC-007 | 待创建 |
| SC-002 | `contracts/security/manifest.schema.json` | 执行 Manifest | SRC-001 §3、§5、SRC-004 | 待创建 |
| SC-003 | `contracts/security/authorization-context.schema.json` | 授权上下文 | SRC-001 §4、§5、SRC-007 | 待创建 |
| SC-004 | `contracts/security/validation-receipt.schema.json` | 定义校验回执 | SRC-001 §3 | 待创建 |
| SC-005 | `contracts/security/secret-lease.schema.json` | 短期秘密租约 | SRC-001 §4、§5 | VALIDATED |
| SC-006 | `contracts/security/approval-ticket.schema.json` | 审批票据 | SRC-001 §4、§5 | 待创建 |

### Delegation 票据

SRC-001 已明确以下字段：

- `iss`
- `aud`
- `sub`
- `tenantId`
- `userId`
- `runId`
- `manifestHash`
- `allowedActions`
- `resourceScopes`
- `authEpoch`
- `iat`
- `exp`
- `jti`

约束：

1. Java 签发。
2. Python 验证签名、issuer、audience 和有效期。
3. `exp` 到期后不得继续使用。
4. 允许小范围时钟偏差，但不能延长票据的实际有效期。
5. 当前授权需要动态复查。
6. 服务身份不能替代用户授权。
7. Delegation 不能被当作永久权限。

### Manifest

Manifest 用于冻结某次执行使用的非秘密配置版本与内容摘要。

至少需要描述：

- Agent 或 Workflow 版本。
- Prompt 版本。
- Model 版本。
- Tool 版本与绑定。
- Knowledge Base 与 Generation 引用。
- 配置 Schema 版本。
- 内容 Hash。
- 执行预算和截止时间。

具体字段必须与现有架构、安全文档和数据库设计保持一致。

**禁止把 Manifest 理解为授权快照。**

Manifest 冻结配置，不冻结授权。执行期间仍然需要重新检查用户权限、资源 ACL 和 Tool 权限。

### Approval Ticket

审批票据必须绑定：

- `userId`
- `runId`
- `toolVersionId`
- `argsHash`
- `action`
- `nonce`
- `expiry`

审批消费必须由 Java 执行原子操作。

LangGraph interrupt/resume、聊天中的“同意”文字，都不能直接构成审批成功。

---

## 4.5 兼容性治理契约

| 编号 | 目标文件 | 契约范围 | 主要来源 | 当前状态 |
|---|---|---|---|---|
| CP-001 | `contracts/compatibility/version-policy.yaml` | 契约版本策略 | SRC-001 §8 | 待定义 |
| CP-002 | `contracts/compatibility/breaking-change-policy.yaml` | 破坏性变更规则 | SRC-001 §8 | 待定义 |
| CP-003 | `contracts/compatibility/deprecation-policy.yaml` | 废弃与迁移规则 | SRC-001 §8 | 待定义 |
| CP-004 | `contracts/compatibility/contract-consumers.yaml` | 消费方登记 | SRC-001 §8 | 待定义 |
| CP-005 | `contracts/compatibility/compatibility-matrix.yaml` | 生产者与消费者兼容矩阵 | SRC-001 §8 | 待定义 |
| CP-006 | `contracts/compatibility/fixtures/positive/` | 正向测试样例 | SRC-001 §8 | 待创建 |
| CP-007 | `contracts/compatibility/fixtures/negative/` | 负向测试样例 | SRC-001 §8 | 待创建 |

### 兼容性规则

必须覆盖：

1. API 版本兼容。
2. MQ Schema 版本兼容。
3. SSE 事件版本兼容。
4. Delegation 与 Manifest 版本兼容。
5. 错误码兼容。
6. 消费方升级顺序。
7. 废弃接口的迁移窗口。
8. 破坏性变更的批准和发布流程。

### 测试 Fixture

正向 Fixture 至少覆盖：

- 合法 API 请求。
- 合法响应。
- 合法 MQ Command。
- 合法 MQ Event。
- 合法 SSE Event。
- 合法 Delegation。
- 合法 Manifest。
- 合法 Approval Ticket。

负向 Fixture 至少覆盖：

- 缺失必填字段。
- 错误字段类型。
- 未知 Schema 版本。
- 错误 Tenant。
- 错误 Audience。
- 已过期 Delegation。
- 错误 Manifest Hash。
- 重复审批消费。
- 不合法事件版本。
- 不符合幂等约束的请求。

---

# 5. 设计说明文档映射

`docs/07-接口与事件契约/` 负责解释契约资产，而不是复制全部机器可读定义。

| 编号 | 文档目录 | 建议文档 | 主要引用 |
|---|---|---|---|
| DOC-001 | `01-契约总览/` | 接口契约总览与设计规范 | API-001 |
| DOC-002 | `02-OpenAPI/` | Java 公网 API 契约说明 | OA-001 |
| DOC-003 | `02-OpenAPI/` | Java 内部 API 契约说明 | OA-002 |
| DOC-004 | `02-OpenAPI/` | Python 内部 API 契约说明 | OA-003 |
| DOC-005 | `03-消息事件/` | MQ 消息与事件契约说明 | EV-001～EV-014 |
| DOC-006 | `03-消息事件/` | SSE 事件与续传契约说明 | EV-015～EV-017 |
| DOC-007 | `04-错误码/` | 错误码与异常处理规范 | ER-001～ER-010 |
| DOC-008 | `05-安全契约/` | Delegation 与授权上下文契约 | SC-001、SC-003 |
| DOC-009 | `05-安全契约/` | Manifest 与版本校验回执契约 | SC-002、SC-004 |
| DOC-010 | `05-安全契约/` | Secret Lease 与 Approval Ticket 契约 | SC-005、SC-006 |
| DOC-011 | `06-兼容性治理/` | 契约版本与兼容性治理规范 | CP-001～CP-005 |
| DOC-012 | `06-兼容性治理/` | 契约 Fixture 与自动化验证规范 | CP-006、CP-007 |

---

# 6. API 文档与契约资产映射

后续 API-001～API-015 与机器可读契约之间采用以下映射关系。

| API 文档 | 主要契约资产 | 说明 |
|---|---|---|
| API-001 接口契约总览与设计规范 | OA-004～OA-011、EV-001、ER-001、CP-001～CP-003 | 全局规则 |
| API-002 Java Platform 公共 API 契约 | OA-001 | 公网 API 总入口 |
| API-003 用户、租户与权限 API 契约 | OA-001、OA-002、SC-001、SC-003 | 身份与授权 |
| API-004 模型供应商与模型配置 API 契约 | OA-001、OA-003、SC-005 | 模型配置和连接测试 |
| API-005 Prompt 模板与版本 API 契约 | OA-001、OA-003、SC-002 | Prompt 版本和 Manifest |
| API-006 知识库与文档管理 API 契约 | OA-001、OA-003、EV-006、EV-007、EV-012、EV-013 | 文档生命周期 |
| API-007 Agent、Tool 与 Workflow API 契约 | OA-001、OA-003、SC-002、SC-004、SC-006 | 定义、校验、发布和执行权限 |
| API-008 对话、Run 与任务管理 API 契约 | OA-001、OA-002、OA-003、EV-003～EV-005、EV-010、EV-015、EV-016 | 执行生命周期 |
| API-009 审批、Usage 与审计 API 契约 | OA-001、OA-002、EV-011、SC-005、SC-006 | 审批与计量事实 |
| API-010 Python AI Engine 内部 API 契约 | OA-003 | Java → Python |
| API-011 Python AI Engine 回调与事件契约 | OA-002、EV-010～EV-014、SC-001～SC-005 | Python → Java |
| API-012 Outbox、Inbox 与消息事件契约 | EV-001～EV-014 | MQ 消息协议 |
| API-013 文件与对象存储 API 契约 | OA-001、OA-003、EV-006、EV-007、EV-012、EV-013 | 文件上传、处理与删除 |
| API-014 RAG 与知识检索 API 契约 | OA-001、OA-003、SC-001、SC-002 | 检索和权限过滤 |
| API-015 错误码、异常处理与重试规范 | ER-001～ER-010、CP-001～CP-007 | 全局错误与重试规则 |

注意：

- 一个 API 文档可以引用多个契约文件。
- 一个契约文件也可以被多个 API 文档引用。
- 引用关系不代表这些文件已经实现。
- API 文档不得自行创造与机器可读契约相冲突的字段。

---

# 7. 现有内容与待创建内容的状态区分

为了避免把“设计已有”和“文件已存在”混淆，采用以下状态。

| 状态 | 含义 |
|---|---|
| SOURCE_DEFINED | 已有来源文档明确描述 |
| PARTIALLY_DEFINED | 有部分字段或语义，仍有缺项 |
| NOT_MATERIALIZED | 设计内容已有，但机器可读文件尚未生成 |
| NEEDS_DECISION | 需要进一步确定设计规则 |
| CREATED | 文件已经实际创建 |
| VALIDATED | 已通过相应自动化校验 |
| FROZEN | 已完成确认并纳入正式基线 |
| DEPRECATED | 已废弃，但保留迁移或历史记录 |

当前整体判断：

| 资产类别 | 来源设计状态 | 机器可读资产状态 |
|---|---|---|
| OpenAPI | SOURCE_DEFINED / PARTIALLY_DEFINED | NOT_MATERIALIZED |
| MQ Events | SOURCE_DEFINED / PARTIALLY_DEFINED | NOT_MATERIALIZED |
| SSE | SOURCE_DEFINED / PARTIALLY_DEFINED | NOT_MATERIALIZED |
| Error Schema | SOURCE_DEFINED / PARTIALLY_DEFINED | NOT_MATERIALIZED |
| Error Catalog | PARTIALLY_DEFINED | NEEDS_DECISION |
| Security Schemas | SOURCE_DEFINED / PARTIALLY_DEFINED | NOT_MATERIALIZED |
| Compatibility Policy | PARTIALLY_DEFINED | NEEDS_DECISION |
| Test Fixtures | 已有覆盖要求 | NOT_MATERIALIZED |

这里的 NOT_MATERIALIZED 是指本次盘点确认的设计来源尚未形成对应机器可读文件，不代表已经对仓库进行过完整的文件级验证。

---

# 8. 需要进一步明确的事项

以下事项不能仅凭当前 API 契约描述直接冻结。

| 编号 | 待明确事项 | 影响资产 | 说明 |
|---|---|---|---|
| DEC-C-001 | OpenAPI 拆分与 `$ref` 组织规则 | OA-001～OA-011 | 确定单文件或多文件引用方式 |
| DEC-C-002 | OpenAPI 版本与生成工具版本 | OA-001～OA-003 | 确定 OpenAPI 规范版本和工具链 |
| DEC-C-003 | 公网与内部 API 的完整操作清单 | OA-001～OA-003 | 当前来源有接口清单，但部分请求/响应字段仍需细化 |
| DEC-C-004 | MQ Schema 规范版本 | EV-001～EV-014 | 确定 JSON Schema 方言及版本策略 |
| DEC-C-005 | Command 与 Event 的完整 Payload | EV-003～EV-014 | 需要明确每种消息的必填字段 |
| DEC-C-006 | SSE 全量事件类型和 Payload | EV-015～EV-017 | 已有事件名称，但各事件字段仍需细化 |
| DEC-C-007 | 错误码编号和命名规范 | ER-002～ER-010 | 当前已有 HTTP 语义，没有完整错误码注册表 |
| DEC-C-008 | 错误码重试分类 | ER-002～ER-010 | 需要结合 UNKNOWN 和外部副作用定义 |
| DEC-C-009 | Manifest 完整字段集合 | SC-002 | 需要和 Agent、Workflow、Model、KB 版本模型一致 |
| DEC-C-010 | Delegation 签名算法与密钥轮换 | SC-001 | 当前已有票据字段和验证原则 |
| DEC-C-011 | Secret Lease 的完整约束 | SC-005 | 需要明确用途、有效期、撤销和最小范围 |
| DEC-C-012 | Schema 兼容策略 | CP-001～CP-005 | 需要定义新增、删除、重命名字段的兼容要求 |
| DEC-C-013 | 消费者版本登记机制 | CP-004～CP-005 | 需要明确生产者与消费者的发布关系 |
| DEC-C-014 | Fixture 自动化验证工具 | CP-006～CP-007 | 需要确定本地和 CI 使用方式 |

这些项目是契约资产创建时需要逐步处理的设计事项，不要求在本清单阶段一次性全部解决。

---

# 9. 契约资产创建顺序

不建议按照目录名称简单地从 OpenAPI 一路写到 Compatibility。

应优先建立所有契约共享的基础定义，避免多个契约文件重复定义同一个概念。

## 第一批：公共基础契约

1. `OA-004` 公共 Schema。
2. `OA-005` 错误响应 Schema。
3. `OA-006` 分页 Schema。
4. `OA-007` ID Schema。
5. `OA-008` 时间 Schema。
6. `EV-001` 消息 Envelope。
7. `EV-015` SSE Event Envelope。

目标：统一字段基础类型和响应结构。

## 第二批：安全契约

1. `SC-001` Delegation。
2. `SC-002` Manifest。
3. `SC-003` Authorization Context。
4. `SC-004` Validation Receipt。
5. `SC-005` Secret Lease。
6. `SC-006` Approval Ticket。

目标：固定 Java 与 Python 之间最重要的信任和执行上下文。

## 第三批：OpenAPI 契约

1. `OA-001` Java 公网 API。
2. `OA-002` Java 内部 API。
3. `OA-003` Python 内部 API。
4. `OA-009` Idempotency-Key。
5. `OA-010` If-Match。
6. `OA-011` Last-Event-ID。

目标：让前端、Java 和 Python 能够依据统一契约开展接口开发。

## 第四批：MQ 与 SSE 契约

1. MQ Command。
2. MQ Event。
3. SSE Event。
4. 事件版本和事件顺序规则。

目标：让异步通信具备明确的数据结构和消费约束。

## 第五批：错误码与兼容性

1. 错误响应 Schema。
2. 全局错误码注册表。
3. 模块错误码。
4. 版本兼容策略。
5. 消费者兼容矩阵。
6. 正向与负向 Fixture。

目标：让契约具备长期演进能力。

---

# 10. 目录与文档维护规则

## 10.1 单一来源原则

每个机器可读契约只允许有一个正式定义位置。

例如：

- Delegation 只在 `contracts/security/delegation.schema.json` 定义。
- MQ Envelope 只在 `contracts/events/envelope/event-envelope.schema.json` 定义。
- 公共错误响应只在 `contracts/errors/error-response.schema.json` 定义。

其他文件通过引用使用，不复制一套字段定义。

## 10.2 文件命名

建议统一使用：

- OpenAPI：`kebab-case-v1.yaml`
- JSON Schema：`kebab-case.schema.json`
- 治理配置：`kebab-case.yaml`
- Fixture：`场景名称.json`

## 10.3 版本规则

每个契约至少需要能够识别：

- 契约标识。
- Schema 版本。
- 兼容性要求。
- 生效状态。
- 关联消费者。
- 废弃状态（如适用）。

HTTP API 的 URL 版本、MQ 的 `schemaVersion`、SSE 的事件版本和内部安全票据版本是不同的版本维度，不应强行统一成一个版本号。

## 10.4 原型接口处理

当前存在 Python `/api/v1/ai/*` 原型以及前端直连历史路径。

处理原则：

1. 不将原型接口自动认定为正式契约。
2. 不承诺新旧请求和响应兼容。
3. 不因为旧接口存在，就把旧接口纳入正式 OpenAPI。
4. 新的正式公网 API 统一由 Java 提供。
5. Python 内部 API 使用独立命名空间。
6. 原型迁移需要单独安排，不在本清单中宣称已经完成。

## 10.5 文件创建状态

创建文件后，才能将状态从 NOT_MATERIALIZED 更新为 CREATED。

完成 Schema 语法检查后，才能标记 VALIDATED。

完成设计确认和基线冻结后，才能标记 FROZEN。

不能因为文档中已经出现某个文件路径，就把它记录为 CREATED。

---

# 11. 本文档完成标准

本清单满足以下条件后，可以作为契约资产规划基线：

- [x] 明确 `contracts/` 与 `docs/07-接口与事件契约/` 的职责。
- [x] 建立 OpenAPI 资产清单。
- [x] 建立 MQ 与 SSE 资产清单。
- [x] 建立错误码资产清单。
- [x] 建立安全契约资产清单。
- [x] 建立兼容性治理资产清单。
- [x] 映射已有 API 契约来源。
- [x] 标记已有设计与未生成文件的区别。
- [x] 明确 API 文档与机器可读文件的映射。
- [x] 明确契约创建顺序。
- [ ] 完成机器可读文件创建。
- [ ] 完成自动化 Schema 校验。
- [ ] 完成兼容性验证。
- [ ] 完成正式契约基线冻结。

---

# 12. 下一阶段入口

本文件建立后，下一步进入：

**CONTRACT-002《公共基础 Schema 与统一响应契约》**

建议首先创建：

```text
contracts/
└── openapi/
    └── common/
        ├── schemas/
        │   ├── common.yaml
        │   ├── error.yaml
        │   ├── pagination.yaml
        │   ├── identifiers.yaml
        │   └── timestamps.yaml
        │
        └── parameters/
            ├── idempotency-key.yaml
            ├── if-match.yaml
            └── last-event-id.yaml
```

优先冻结以下基础规则：

1. ID 的字符串表达。
2. UTC 时间格式。
3. 金额 Decimal 字符串格式。
4. 统一成功响应。
5. 统一分页响应。
6. 统一错误响应。
7. JSON Pointer 校验路径。
8. `traceId` 传递规则。
9. 幂等请求头。
10. 并发版本控制请求头。
11. SSE 事件续传请求头。

完成公共基础契约后，再进入 Delegation、Manifest 等安全契约。

**本文件只建立资产清单与映射关系，不代表已经创建任何 OpenAPI、JSON Schema 或实际接口实现。**---

# 13. 实施状态与实测基线

> 本章节由实施过程回写，记录**实际盘点数据**与**已创建产物**。
> 与上文「待创建」清单互补：上文是规划，本章是事实。

## 13.1 契约对象实测盘点（2026-12-15）

来源：`docs/07-接口与事件契约/API契约.md` 逐条核对。

| 类别 | 实测数量 | 明细 |
|---|---|---|
| Java 公网端点 | **27 组** | 含多路径合并行（如 `/api/v1/providers、/models`）；`DEC-DB-006` +4 成员邀请/移除端点 |
| Java→Python 内部端点 | **10** | `/internal/v1/**` |
| Python→Java 内部端点 | **6** | `/internal/v1/**` |
| SSE 事件类型 | **8 基础 + 3 Workflow** | `message_start`/`text_delta`/`tool_call`/`tool_result`/`citation`/`usage`/`message_end`/`error`；Workflow 专属 `node_start`/`node_end`/`run_status` |
| MQ 命令 | **7** | ExecuteRun/CancelRun/ResumeRun/ProcessDocument/DeleteDocument/ActivateGeneration/Evaluate |
| MQ 事实事件 | **5** | RunStatusChanged/UsageMeasured/DocumentReady/DocumentDeleted/EvaluationFinished |
| 错误码 | **50** | 见 `contracts/errors/error-catalog.yaml`（22 冻结 + AGENT 1 + `DEC-API-005` 5 + `DEC-API-006` 16 + `DEC-API-007` 1 + `DEC-DB-006` 4 + `DEC-API-009` 1） |
| 安全结构 | **6** | Delegation/Manifest/ValidationReceipt/SecretLease(请求+响应)/ApprovalTicket |
| 公共 Schema | **4 类** | 响应/错误/分页/TraceContext |

## 13.2 已创建的机器可读产物

| 编号 | 文件 | 状态 | 定义数 |
|---|---|---|---|
| OA-004＋OA-007 | `contracts/openapi/common/schemas/identifiers.yaml` | `VALIDATED` | 2 |
| OA-008 | `contracts/openapi/common/schemas/timestamps.yaml` | `VALIDATED` | 6 |
| OA-004 | `contracts/openapi/common/schemas/common.yaml` | `VALIDATED` | 5 |
| OA-005 | `contracts/openapi/common/schemas/error.yaml` | `VALIDATED` | 4 |
| OA-006 | `contracts/openapi/common/schemas/pagination.yaml` | `VALIDATED` | 4 |
| OA-009 | `contracts/openapi/common/parameters/idempotency-key.yaml` | `VALIDATED` | 1 |
| OA-010 | `contracts/openapi/common/parameters/if-match.yaml` | `VALIDATED` | 2 |
| OA-011 | `contracts/openapi/common/parameters/last-event-id.yaml` | `VALIDATED` | 1 |
| ER-001 | `contracts/errors/error-response.schema.json` | `VALIDATED` | 1 |
| ER-002 | `contracts/errors/error-catalog.yaml` | `VALIDATED` | 50 错误码（`DEC-API-005` +5；`DEC-API-006` +16；`DEC-API-007` +1；`DEC-DB-006` +4；`DEC-API-009` +1） |
| EV-001 | `contracts/events/envelope/event-envelope.schema.json` | `VALIDATED` | 1 |
| SC-001 | `contracts/security/delegation.schema.json` | `VALIDATED` | 1 |
| SC-002 | `contracts/security/authorization-context.schema.json` | `VALIDATED` | 1 |
| SC-003 | `contracts/security/authorization-check-request.schema.json` | `VALIDATED` | 1 |
| SC-004 | `contracts/security/authorization-check-response.schema.json` | `VALIDATED` | 1 |
| SC-005 | `contracts/security/service-identity.schema.json` | `VALIDATED` | 1 |
| SC-006 | `contracts/security/approval-ticket.schema.json` | `VALIDATED`（待 CONTRACT-010 细化） | 1 |
| SC-007 | `contracts/security/validation-receipt.schema.json` | `VALIDATED`（待 CONTRACT-004 细化） | 1 |
| SC-008 | `contracts/security/manifest.schema.json` | `VALIDATED` | 1 |
| SC-009 | `contracts/security/tool-policy.schema.json` | `VALIDATED` | 1 |
| SC-010 | `contracts/state/execution-state.schema.json` | `VALIDATED` | 1 |
| SC-011 | `contracts/state/run-state.schema.json` | `VALIDATED` | 1 |
| SC-012 | `contracts/state/task-state.schema.json` | `VALIDATED` | 1 |
| SC-013 | `contracts/adapters/adapter-capabilities.schema.json` | `VALIDATED` | 1 |
| SC-014 | `contracts/adapters/adapter-execute-request.schema.json` | `VALIDATED` | 1 |
| SC-015 | `contracts/adapters/mcp-capability-snapshot.schema.json` | `VALIDATED` | 1 |
| CP-001~005 | `contracts/compatibility/*.yaml` | `VALIDATED` | 5 |
| CP-006/007 | `contracts/compatibility/fixtures/{positive,negative}/` | `VALIDATED` | 30 用例（12 正 + 18 负） |
| ST-001 | `contracts/state/state-projection.yaml` | `VALIDATED` | 1 |
| OA-001 | `contracts/openapi/java-platform/public-v1.yaml` | `VALIDATED` | 1 |
| OA-002 | `contracts/openapi/java-platform/internal-v1.yaml` | `VALIDATED` | 1 |
| OA-003 | `contracts/openapi/python-ai-engine/internal-v1.yaml` | `VALIDATED` | 1 |
| SC-005 | `contracts/security/secret-lease.schema.json` | `VALIDATED` | 1 |
| SC-005b | `contracts/security/secret-lease-request.schema.json` | `VALIDATED` | 1 |
| SC-016 | `contracts/security/auth-reason-codes.yaml` | `VALIDATED` | 17 原因码（`DEC-API-008`） |
| EV-002 | `contracts/events/envelope/metadata.schema.json` | `VALIDATED` | 1 |
| EV-003 | `contracts/events/commands/execute-run.schema.json` | `VALIDATED` | 1 |
| EV-004 | `contracts/events/commands/cancel-run.schema.json` | `VALIDATED` | 1 |
| EV-005 | `contracts/events/commands/resume-run.schema.json` | `VALIDATED` | 1 |
| EV-006 | `contracts/events/commands/process-document.schema.json` | `VALIDATED` | 1 |
| EV-007 | `contracts/events/commands/delete-document.schema.json` | `VALIDATED` | 1 |
| EV-008 | `contracts/events/commands/activate-generation.schema.json` | `VALIDATED` | 1 |
| EV-009 | `contracts/events/commands/evaluate.schema.json` | `VALIDATED` | 1 |
| EV-010 | `contracts/events/messages/run-status-changed.schema.json` | `VALIDATED` | 1 |
| EV-011 | `contracts/events/messages/usage-measured.schema.json` | `VALIDATED` | 1 |
| EV-012 | `contracts/events/messages/document-ready.schema.json` | `VALIDATED` | 1 |
| EV-013 | `contracts/events/messages/document-deleted.schema.json` | `VALIDATED` | 1 |
| EV-014 | `contracts/events/messages/evaluation-finished.schema.json` | `VALIDATED` | 1 |
| EV-015 | `contracts/events/sse/event-envelope.schema.json` | `VALIDATED` | 1 |
| EV-016 | `contracts/events/sse/run-events.schema.json` | `VALIDATED` | 1 |
| EV-017 | `contracts/events/sse/event-types.yaml` | `VALIDATED` | 1 |
| ER-003~016 | `contracts/errors/modules/*.yaml` | `VALIDATED` | 14 模块视图（`DEC-API-005` +TENANT；`DEC-API-006` +SEC；`DEC-DB-006` +MEMBER；`DEC-API-009` +INTERNAL） |

**合计 96 个可复用定义**（公共 Schema 26 + 错误双形态 2 + 事件信封 1 + 错误码 50 条目 +
安全契约 10（含 `SC-016` 原因码词表） + 状态契约 3 + Adapter 契约 3 + 投影映射 1）。

### 关于 `error.yaml` 与 `error-response.schema.json`

这两个文件是**同一契约的两种序列化形态**，不是两套定义：

| 形态 | 文件 | 用途 |
|---|---|---|
| OpenAPI component | `openapi/common/schemas/error.yaml` | 供 `*.yaml` 通过 `$ref` 引用 |
| JSON Schema | `errors/error-response.schema.json` | 供独立 JSON 校验器、非 OpenAPI 场景 |

**漂移防护**：`scripts/contracts/validate_contracts.py` 的 `check_error_dual_form()` 会比对两者的顶层 `required`、`error.required` 与属性名集合。任一方改动而另一方未同步，校验立即 FAIL。

## 13.3 校验能力现状

`scripts/contracts/validate_contracts.py`，已接入 `scripts/verify.py` 门禁。

| 等级 | 能力 | 状态 |
|---|---|---|
| **L1 结构完整** | 文件与目录存在 | ✅ 已实现 |
| **L2 语法有效** | YAML/JSON 可解析 | ✅ 已实现 |
| **L3 语义有效** | Schema 引用完整、错误码注册、必填字段、描述非空、自身 example 通过自身 Schema、错误双形态一致、安全结构封闭性、6 项跨字段安全断言、B1/B2 双真源禁令 | ✅ 已实现 |
| **L4 兼容有效** | 政策文件完整性、双向 Fixture 执行（正向必过/负向必拒）、消费方登记一致性、Schema 演进 diff（无 baseline 时如实降级） | ✅ **已实现**（baseline 未建） |
| 契约测试 | 生产者/消费者实现一致性 | ❌ **未实现** |

> ⚠️ **OpenAPI 通过校验 ≠ 接口已实现。**
> **JSON Schema 通过校验 ≠ 消息已可靠投递。**
> 实现一致性须由后续契约测试与集成测试证明。

## 13.4 未决事项

| 编号 | 事项 | 影响 | 状态 |
|---|---|---|---|
| **`OPEN-001`** | ~~错误码前缀迁移~~ | **✅ 已关闭** —— 见 `DEC-API-001`：存量 22 码冻结不迁移（真正被代码使用的仅 3 个，其中 2 个是 HTTP 标准词汇）；新增码须带模块前缀，通用码例外 | `CONFIRMED` |
| `OPEN-002` | `API-013` 文件契约独立成文，还是并入 `API-006` | 文档数量（DB-012 已覆盖两者） | ⏳ 待定 |
| `OPEN-003` | SSE 事件总数口径（8 基础 + 3 Workflow = 11） | `event-types.yaml` | ⏳ 待定 |
| `OPEN-004` | OpenAPI 版本：3.0.3 或 3.1.0（`C002-DEC-001` 建议 3.1.x） | 工具链兼容性 | ⏳ M0.1 |
| `OPEN-005` | 契约测试框架选型（Dredd / Schemathesis / 自研） | `scripts/contracts/` | ⏳ 待定 |
| `OPEN-006` | `API契约.md` 最终归属：合并入本目录还是保留为来源索引 | 真源唯一性 | ⏳ 待定 |

> 与 §8 `DEC-C-001`~`DEC-C-014` 为同一批设计事项的不同粒度登记，两者不冲突。

## 13.5 编号族声明

| 编号族 | 归属 | 说明 |
|---|---|---|
| `API-###` | `07-接口与事件契约/` 的**设计说明文档** | 由 `DOC-001` §1 分配；`ARCH-011` 原验收编号 `API-001`~`API-028` 已于 2026-12-15 改为 `ARCH011-###` |
| `CONTRACT-###` | 本目录**契约主文档** | 本文件及 CONTRACT-002~015 |
| `OA-###` / `EV-###` / `ER-###` / `SC-###` / `CP-###` | **机器契约资产编号** | 本文 §4 定义，用于跨文档引用具体文件 |

## 13.6 与 `API-###` 设计文档的映射

原 `API-000-契约产物清单与目录映射.md` 已合并入本文件并删除。

| 设计文档 | 主要契约资产 |
|---|---|
| `API-001` 接口契约总览与设计规范 | OA-004~OA-011、EV-001、ER-001、CP-001~CP-003 |
| `API-002` Java Platform 公共 API | OA-001 |
| `API-003` 用户、租户与权限 | OA-001、OA-002、SC-001、SC-003 |
| `API-004` 模型供应商与模型配置 | OA-001、OA-003、SC-005 |
| `API-005` Prompt 模板与版本 | OA-001、OA-003、SC-002 |
| `API-006` 知识库与文档管理 | OA-001、OA-003、EV-006、EV-007、EV-012、EV-013 |
| `API-007` Agent、Tool 与 Workflow | OA-001、OA-003、SC-002、SC-004、SC-006 |
| `API-008` 对话、Run 与任务管理 | OA-001~OA-003、EV-003~EV-005、EV-010、EV-015、EV-016 |
| `API-009` 审批、Usage 与审计 | OA-001、OA-002、EV-011、SC-005、SC-006 |
| `API-010` Python AI Engine 内部 API | OA-003 |
| `API-011` Python AI Engine 回调与事件 | OA-002、EV-010~EV-014、SC-001~SC-005 |
| `API-012` Outbox、Inbox 与消息事件 | EV-001~EV-014 |
| `API-013` 文件与对象存储 | OA-001、OA-003、EV-006、EV-007、EV-012、EV-013 |
| `API-014` RAG 与知识检索 | OA-001、OA-003、SC-001、SC-002 |
| `API-015` 错误码、异常处理与重试 | ER-001~ER-010、CP-001~CP-007 |