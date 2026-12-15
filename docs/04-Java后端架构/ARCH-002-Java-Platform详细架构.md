# ARCH-002：Java Platform 详细架构设计

| 文档属性 | 内容 |
|---|---|
| 文档编号 | **ARCH-002** |
| 文档版本 | **V2.2-DRAFT** |
| 上层架构 | **ARCH-001《系统总体架构设计》** |
| 架构基线 | PRD V2.0-DUAL |
| 目标技术 | Java 21 + Spring Boot 3.x |
| 架构模式 | **模块化单体（Modular Monolith）** |
| 数据库 | 独立 PostgreSQL `platform_db` |
| 文档状态 | 设计草案，待架构评审 |
| 建立日期 | 2026-12-14 |
| 前身 | V2.0 版本文档（45 行 / 3.5KB），按 `文档索引` #10 计划升级并改名至此 |
| 上游依据 | ARCH-001 + PRD-01～17 + `ADR-201`～`208` + `API契约` + `数据字典` + `模块划分` |

> **本文件是现有 Java 架构文档的完整深化版本，不是另建一份重复文档。** 原 45 行的 7 条核心用例表全部保留（见 §20）。
>
> ⚠️ **两处需按既有裁定修正**（用户稿与已裁定内容不一致，见 §24）：
> 1. **Task 状态集**：用户稿写 9 态，与 `ADR-208 §5.1` 裁定的 **13 态**不符 → **按 13 态**。
> 2. **状态拼写**：用户稿用 `SUCCEEDED`，`SPEC-STATE-001` 已裁定为 **`SUCCESS`**（单数无 D）。

---

## 1. 设计目标

### 1.1 设计目的

本文定义 Java Platform 的**工程架构、业务模块、模块依赖、分层规范、数据所有权、事务边界、服务接口和安全机制**。

> **Java Platform 是整个 AI 平台的管理与治理中心。**
> 它**不负责执行 AI 推理**，而是负责管理 AI 能力所需的业务资源、身份权限、配置版本、任务控制、计量账本和审计。

### 1.2 核心设计原则

| 原则 | 设计要求 |
|---|---|
| 模块化单体 | 首期不按业务模块拆分大量微服务 |
| 领域隔离 | 每个业务模块拥有明确的领域模型 |
| **数据所有权** | **每张业务表只有一个模块负责写入** |
| 事务本地化 | Java 事务只覆盖 `platform_db` |
| API 优先 | 模块间通过公开应用接口协作 |
| 安全优先 | 所有资源操作必须经过服务端授权 |
| 版本不可变 | 已发布配置版本不可随意修改 |
| 执行分离 | AI 执行交由 Python AI Engine |
| 事件可靠 | 本地事务与 Outbox 同事务提交 |
| **状态单一真源** | **不重复建立 Python 执行状态机** |

### 1.3 架构边界

**Java Platform 负责**：用户与租户 / 角色·权限·资源 ACL / Provider·Key·Model / Prompt 与版本 / KB 与 Document 元数据 / Agent·Tool·Workflow 配置 / Conversation 元数据 / Task·Run 创建与控制 / 审批与审计 / Usage 账本·配额·计价 / React 与外部系统公共 API / 协调 Python AI Engine。

**Java Platform 不负责**：Chat Completion 协议实现 / Embedding 计算 / Rerank 执行 / 向量 ANN 查询 / RAG Context 构建 / Agent 推理循环 / LangGraph 节点执行 / Workflow 运行时调度 / Checkpoint 持久化 / AI Memory 检索执行。

---

## 2. 技术架构

### 2.1 技术栈

| 类别 | 目标技术 | 用途 |
|---|---|---|
| JDK | **Java 21 LTS** | 后端运行环境 |
| Framework | **Spring Boot 3.x** | 应用基础框架 |
| Web | Spring MVC | HTTP API |
| Security | Spring Security | 身份认证与请求安全 |
| Validation | Jakarta Validation | 请求参数验证 |
| Persistence | MyBatis / MyBatis-Plus | 数据持久化 |
| Database | PostgreSQL | 平台业务数据 |
| Migration | **Flyway 或 Liquibase** | 数据库版本迁移 |
| Cache | Redis | 缓存、限流、短期协调 |
| MQ | RocketMQ | 跨服务异步通信 |
| API Doc | Springdoc / OpenAPI | API 契约 |
| Resilience | Resilience4j 等受控机制 | 超时、有限重试、隔离 |
| Observability | Micrometer + OpenTelemetry | 指标与链路追踪 |
| Logging | SLF4J + Logback | 结构化日志 |
| Testing | JUnit 5 | 单元与集成测试 |
| **Arch Testing** | **ArchUnit** | **模块依赖约束** |
| Build | Maven | 工程构建 |

**说明**：

1. 上表是**目标技术选型**，不代表所有依赖已安装或通过兼容性测试。
2. **准确版本以 `版本基线.md` 与实际构建验证为准**，不得凭记忆填写版本号。
3. **不因引入新模块就随意增加技术组件。**
4. **Java 21 虚拟线程可作为 I/O 密集型 API 的优化选项，但不能代替连接池、并发上限和下游资源隔离。**

### 2.2 工程架构模式

**模块化单体 + 六边形架构思想 + 领域分层 + 显式模块依赖。**

**首期部署形态**：一个 Java Platform 工程 / 一个公共 API 入口 / 一个独立后台任务与消息消费运行模式 / 一个 `platform_db` / 一个 Redis 连接配置 / 一个 MQ 集成配置。

> **API 与后台消费者可运行在独立进程中，但共享相同业务模块与领域代码。**
> **不能因为部署成两个进程，就让它们各自拥有不同的业务规则。**

---

## 3. Java Platform 总体结构

### 3.1 逻辑模块

```text
┌─────────────────────── 应用入口 ───────────────────────┐
│ Public API │ Internal API │ MQ Consumers │ Schedulers │
└──────────────────────────┬────────────────────────────┘
                           │
     ┌─────────────────────┼─────────────────────┐
     │                     │                     │
┌────▼─────┐        ┌──────▼──────┐      ┌──────▼──────┐
│ 平台核心  │        │ 配置与资源   │      │ 平台治理     │
│ Security │        │ Model       │      │ Billing     │
│ Tenant   │        │ Prompt      │      │ Audit       │
│ User     │        │ Knowledge   │      │ Integration │
└──────────┘        │ Agent       │      └─────────────┘
                    │ Tool        │             │
                    │ Workflow    │             │
                    └──────┬──────┘             │
                           │                    │
                    ┌──────▼──────┐             │
                    │ 运行管理     │             │
                    │ Conversation│             │
                    │ Task / Run  │             │
                    │ Evaluation  │             │
                    └─────────────┘             │
                           │                    │
        ┌──────────────────┴────────────────────┘
        │
┌───────▼──────────────────────────────────────────┐
│ 基础设施：platform_db │ RocketMQ │ Redis          │
│           Object Storage │ Python AI Engine       │
└──────────────────────────────────────────────────┘
```

### 3.2 目标 Maven 工程结构

```text
backend-java/
├── pom.xml
├── platform-common/           # 通用类型、Clock、错误模型、基础契约
├── platform-security/         # 认证、授权、Delegation、权限检查
├── platform-tenant/           # 租户、组织、成员
├── platform-user/             # 用户账户与资料
├── platform-model/            # Provider、Key、Model、路由
├── platform-prompt/           # Prompt 模板、版本、发布
├── platform-knowledge/        # KB、Document 元数据、ACL、生命周期
├── platform-agent/            # Agent 配置、绑定、版本
├── platform-tool/             # Tool 注册、版本、风险、审批策略
├── platform-workflow/         # Workflow 定义、版本、发布
├── platform-conversation/     # Conversation 元数据与访问控制
├── platform-task/             # Task、Run 控制、状态投影
├── platform-evaluation/       # 评估数据集与任务管理
├── platform-billing/          # 配额、计价、Usage 账本
├── platform-audit/            # 审计记录与受权查询
├── platform-integration/      # Python 协调、外部集成、事件适配
└── platform-bootstrap/        # Spring Boot 启动、配置、模块装配
```

> **以上是目标模块结构，不表示当前仓库已创建这些 Maven 子工程。**
> 与 `02-系统架构/模块划分.md`（工程结构唯一真源）一致。

### 3.3 `platform-common` 的边界

**允许**：基础 ID 类型 / Clock 抽象 / 通用分页结构 / 统一错误类型 / 通用时间类型 / 事件元数据 / Trace 上下文 / 通用 Result 类型。

**禁止**：各业务模块 Entity / 业务 Repository / 业务 Service / 数据库 Mapper / **Provider SDK / LLM SDK** / Redis 业务实现 / 具体 MQ Producer / **跨模块万能工具类**。

> ⚠️ **Common 不得逐渐演变为所有模块都可以访问的公共业务层。**
> 这是模块化单体最常见的腐化路径：一开始只是"放个共用工具"，最后变成第二个全局 Service。

---

## 4. 模块内部架构

### 4.1 统一分层

```text
platform-module/
└── src/main/java/com/example/platform/module/
    ├── api/              # HTTP DTO、Controller、参数验证
    ├── application/      # 用例编排、事务、权限协调
    ├── domain/           # 领域模型、规则、领域服务、接口定义
    └── infrastructure/   # Mapper、Repository 实现、MQ、HTTP Adapter
```

| 层 | 职责 | 允许依赖 |
|---|---|---|
| `api` | HTTP DTO、Controller、参数验证 | `application` |
| `application` | 用例编排、事务、权限协调 | `domain`、公开模块 API |
| `domain` | 领域模型、规则、领域服务、接口定义 | **Java 标准库** |
| `infrastructure` | Mapper、Repository 实现、MQ、HTTP Adapter | `domain`、`application` |

### 4.2 API 层

**负责**：Controller / Request·Response DTO / 参数格式验证 / HTTP 状态码映射 / API 版本与接口文档。

**禁止**：在 Controller 编写复杂业务逻辑 / 直接调用 Mapper / 直接拼装 SQL / 绕过 Application 修改领域状态 / **把 Python 内部 API 暴露给浏览器**。

### 4.3 Application 层

**负责**：用例编排 / 事务控制 / 权限检查的调用协调 / 聚合加载与保存 / 幂等键检查 / 调用其他模块公开接口 / **Outbox 事件提交** / 结果 DTO 组装。

**典型用例**：`CreateAgentRunUseCase` / `PublishAgentVersionUseCase` / `CreateKnowledgeBaseUseCase` / `DeleteDocumentUseCase` / `ConsumeApprovalUseCase` / `SettleUsageUseCase`。

> **Application 层不得把所有模块的业务规则集中在一个全局 Service 中。**

### 4.4 Domain 层

**负责**：Aggregate / Entity / Value Object / Domain Service / Domain Event / **Repository Port** / 领域状态转换 / 领域约束。

> **领域模型不依赖 Spring、MyBatis、Redis、RocketMQ 或外部 HTTP SDK。**

### 4.5 Infrastructure 层

**实现**：Repository Adapter / MyBatis Mapper / Redis Adapter / MQ Producer·Consumer / Python HTTP Client / 对象存储 Client / 密钥管理 Adapter / 外部 API Adapter。

> **Infrastructure 不应反向控制领域规则。**

---

## 5. 核心业务模块详细设计

### 5.1 Security 模块

**定位**：平台安全和授权中心。

**主要能力**：JWT·Session 身份验证 / 用户身份上下文 / 租户上下文解析 / RBAC / ACL / `PermissionEpoch` / `AuthEpoch` / **Delegation 签发与校验** / 内部服务身份 / 审批授权检查 / 授权撤销。

**核心对象**：`AuthenticatedPrincipal` / `TenantContext` / `AuthorizationContext` / `ResourcePermission` / `DelegationClaims` / `PermissionEpoch` / `ApprovalGrant`

**安全要求**：

1. **`tenantId` 必须来自已验证身份或可信服务上下文。**
2. **客户端不能通过 Header 自行声明租户身份。**
3. 资源访问必须执行租户和 ACL 校验。
4. 高风险操作必须验证当前权限。
5. **Python 的服务身份不能替代用户授权。**
6. **权限服务不可用时，受保护操作 fail-closed。**

> **Security 是授权能力提供者，不应将所有业务模块的数据访问逻辑集中在自身。**（见 §24.3）

### 5.2 Tenant 模块

**主要职责**：租户创建 / 状态管理 / 组织管理 / 成员关系 / 租户级策略 / 租户级配置关联。

**核心实体**：`Tenant` / `Organization` / `TenantMember` / `TenantPolicy`

**主要约束**：所有租户资源必须具有明确 `tenantId` / **禁止仅凭资源 ID 跨租户访问** / 租户停用必须影响后续运行创建和受保护执行 / 租户删除必须遵守资源生命周期和清理流程。

### 5.3 User 模块

**主要职责**：用户账户 / 登录凭证 / 用户资料 / 用户状态 / 密码修改与重置 / 用户与租户的关联查询。

> **用户模块不自行实现另一套权限系统。** 角色与资源授权由 Security 模块负责。

### 5.4 Model 模块

**主要职责**：Provider 管理 / API Key 生命周期 / Model 定义 / Model Version / Model Capability / Model Route / **模型成本与价格版本** / Provider 连接测试请求。

**核心对象**：`ProviderConfig` / `ProviderKey` / `ModelConfig` / `ModelVersion` / `ModelCapability` / `ModelRoute` / `PricingVersion` / `SecretLease`

**关键规则**：

1. **Key 只能在 Java 侧加密保存。**
2. **前端只接收 `maskedKey` 和 `hasKey`。**
3. **Python 不能直接读取数据库中的 Key。**
4. Python 通过 Java 受控**秘密租约**获得最小调用秘密。
5. 秘密租约绑定 `tenant`/`run`/`provider`/`model`/`purpose`。
6. **禁用 Key 后必须阻止新的秘密租约。**
7. Key 轮换不允许篡改已经冻结的非秘密运行配置。
8. **模型实际调用由 Python 完成。**

### 5.5 Prompt 模块

**主要职责**：Prompt 模板 / 变量定义 / 变量类型 / Prompt Version / 发布与回滚 / 版本 Hash / 访问权限。

> **已发布版本不可直接修改。** Python 负责实际渲染、预算和模型调用。

### 5.6 Knowledge 模块

**主要职责**：KB / Document 元数据 / Document Version / Document ACL / 索引策略元数据 / **Active Generation 指针** / 文档生命周期 / 删除任务与清理 ACK。

**关键规则**：

1. Java 管理 Document 元数据和授权。
2. Python 管理 Chunk、Embedding 和索引构建事实。
3. **Generation 由 Python 构建和报告 `READY`。**
4. **Java 根据权限与状态决定是否激活。**
5. **`DELETING` 必须立即阻止新授权访问。**
6. **Python 完成清理后发送 ACK。**
7. **Java 验证 ACK 后才最终标记 `DELETED`。**

> **Java 不执行文档切片、Embedding 和向量查询。**
> 设计真源：`ADR-203` §8.4 + `数据字典` §4。

### 5.7 Agent 模块

**主要职责**：Agent 创建 / 配置 / Agent Version / Model·Prompt 绑定 / Tool 绑定 / Knowledge 绑定 / 发布权限 / 发布状态 / **Manifest 生成**。

**发布流程（10 步）**：

```text
1.  检查操作者权限
2.  加载 Agent 草稿及其依赖版本
3.  检查所有资源归属和版本关系
4.  生成不可变配置快照
5.  计算配置 Hash
6.  调用 Python Validation API
7.  校验回执中的 Hash、版本和有效期
8.  使用 If-Match / CAS 检查草稿未变化
9.  保存发布版本和发布指针
10. 同一事务写入审计与 Outbox
```

> ⚠️ **不得在数据库长事务内等待 Python 校验。**
> ⚠️ **不得拿旧 Hash 的校验回执发布新草稿。**
> **Agent 执行循环由 Python 实现。**

### 5.8 Tool 模块

**主要职责**：Tool 注册 / Tool Version / Input·Output Schema / 风险等级 / 连接策略 / 网络策略 / Secret Reference / 审批策略 / Tool 发布和禁用。

> **Java 不执行 Tool。** Python 负责工具运行时和输出校验。

**高风险 Tool 必须使用 Java 审批能力。** 审批记录必须绑定：

`tenantId` / `userId` / `runId` / `toolVersionId` / `argsHash` / `action` / `nonce` / `expiresAt` / `status`

> **审批消费必须使用原子 CAS，一次性消费。**
> **LangGraph interrupt 只表示执行等待，不能作为审批通过证明。**
> 设计真源：`ADR-207`。

### 5.9 Workflow 模块

**Java 负责**：管理定义 / 管理版本 / 检查发布权限 / 生成配置快照 / 调用 Python 校验 / 管理发布指针。

**Python 负责**：完整执行图校验 / 节点执行 / 分支和并行 / 等待与恢复 / Checkpoint / 运行事件。

> **节点类型 P0 范围已裁定为 11 型**（`DEC-TECH-001` §一，用户 2026-12-14 裁定方案 A）。
> `START`/`END`/`LLM`/`RAG`/`TOOL`/`CONDITION`/`AGENT`/`PARALLEL`/`MERGE`/`HUMAN_APPROVAL`/`TRANSFORM`。
> ⚠️ `总 PRD §4` L50「六型」、`Workflow与异步任务设计.md` L9、`ADR-211` 均需同步更新为 11 型（待执行）。

### 5.10 Conversation 模块

**Java 管理**：Conversation 元数据 / 所属租户 / 所有者 / 访问权限 / 关联 Agent / 会话状态 / 删除和保留策略。

**Python 管理**：Message 正文 / Context / 摘要 / Memory 执行事实。

> **会话正文访问不能因为拥有平台日志查询权限而自动获得。**

### 5.11 Task 模块

**主要职责**：Task 创建 / Run 创建 / 幂等键 / 预算预留 / Deadline / 取消意图 / 恢复意图 / Manifest / 执行状态投影 / 事件查询和续传。

> **Java 管理任务控制意图，不作为 Python 执行状态的第二真源。**

**状态集：按 `ADR-208 §5.1` 裁定的 13 态**（详见 §24.1 的修正说明）：

| 状态 | 含义 |
|---|---|
| `CREATED` | Task 已创建 |
| `READY` | 等待派发 |
| `DISPATCHING` | 正在派发 |
| `DISPATCHED` | 已完成消息派发（**不代表 Python 已开始执行**） |
| `RUNNING` | Python 已开始执行 |
| `WAITING_APPROVAL` | 等待审批 |
| `RETRY_WAIT` | 等待业务重试 |
| **`SUCCESS`** | Task 执行成功（**非 `SUCCEEDED`**） |
| `FAILED` | Task 执行失败 |
| `CANCEL_REQUESTED` | 已请求取消 |
| `CANCELED` | 已确认取消 |
| `UNKNOWN` | 结果无法确定 |
| `DEAD_LETTER` | 超出自动恢复策略，进入死信处理 |

**特别要求**：

- **收到取消请求不代表任务已经取消。**
- **Java 不得仅因为超时就把仍可能执行的任务标记为 `CANCELED`。**

### 5.12 Evaluation 模块

**Java 管理**：Dataset 元数据 / Dataset Version / 数据集 ACL / Evaluation Job / 评估任务权限 / 结果报表元数据。

**Python 负责**：数据集执行读取 / 评估运行 / 指标计算 / 结果生成 / 误差与执行事实。

### 5.13 Billing 模块

> **Java 是唯一 Usage Ledger 真源。**

**主要职责**：配额策略 / 价格版本 / 预算预留 / Usage 事实去重 / 计价 / 结算 / 补账 / **`UNKNOWN` 费用管理** / 账单 / 对账。

> **Python 只上报执行事实。**

计量去重键至少考虑：`tenantId` + `callId` + `attemptNo`

> **使用 Decimal 进行金额计算，并保存币种和价格快照。**
> **`UNKNOWN` 不等于零。**
> **重复事件不能重复入账，但也不能将外部调用 exactly-once 作为计费正确性的前提。**

### 5.14 Audit 模块

**主要职责**：用户操作审计 / 配置变更审计 / 发布审计 / 审批审计 / 密钥访问审计 / 运行管理审计 / 数据删除审计 / 审计查询权限。

> **审计记录原则上只追加，不允许普通业务接口修改历史审计事实。** 敏感字段必须脱敏。

### 5.15 Integration 模块

**主要职责**：Python 内部 API Client / MQ Producer·Consumer Adapter / OpenAPI 公共契约适配 / 外部系统集成 / 内部服务身份 / 事件协议映射 / 重试和超时策略 / 服务健康检查。

> **Integration 是技术集成边界，不是新的业务真源。**

---

## 6. 模块依赖关系

### 6.1 允许依赖方向

> **调用方依赖被调用方的公开 API，不直接访问对方内部领域模型和数据库表。**

| 调用模块 | 依赖模块 | 原因 |
|---|---|---|
| User | Security | 身份和授权能力 |
| Model | Security | 管理操作授权 |
| Prompt | Security | 管理操作授权 |
| Knowledge | Security | ACL 与资源授权 |
| Agent | Model / Prompt / Tool / Knowledge | 版本和资源绑定 |
| Tool | Security | 风险和审批策略 |
| Workflow | Model / Prompt / Tool / Knowledge | 工作流资源绑定 |
| Conversation | Security | 私有会话访问控制 |
| Task | Security | 运行授权 |
| Evaluation | Security | 数据集访问控制 |
| Billing | Security | 账单和用量权限 |
| Integration | Task / Billing / Audit | 运行与治理协调 |
| Bootstrap | 全部模块 | 依赖装配 |

### 6.2 禁止循环依赖

**禁止**：

- Agent 直接依赖 Workflow，Workflow 又依赖 Agent。
- Task 依赖所有业务模块的内部实现。
- **Security 依赖每个业务模块的 Repository。**
- **Integration 变成所有模块的业务 Service。**
- Common 引入具体业务模块。
- 一个模块直接查询另一个模块的 Mapper。

**跨模块协作时**：

```text
1. 由调用方定义所需 Port
2. 被调用模块提供公开 Application API
3. Integration 或 Bootstrap 装配跨服务 Adapter
4. 通过事件实现异步解耦
```

> 这与 `模块划分.md` §2 一致：`j_agent`/`j_workflow` 通过调用方定义的 `EngineValidationPort` 获取校验回执，由 `platform-integration` 基础设施实现、`bootstrap` 装配，**不引入循环 Maven 依赖**。

---

## 7. 数据访问与表所有权

### 7.1 数据库边界

**Java 只连接 `platform_db`。**

**禁止**：连接 `ai_engine_db` / 查询 Python 执行表 / **跨库 JOIN** / **跨库外键** / 共享执行表 / 使用 Python 数据库账号访问 Java 数据。

> 设计真源：`ADR-203`（`CONFIRMED`）。

### 7.2 表所有权

| 模块 | 核心表 |
|---|---|
| Tenant | `sys_tenant`、`sys_organization`、`sys_tenant_member` |
| User | `sys_user`、用户资料相关表 |
| Security | `sys_role`、`sys_permission`、`sys_user_role`、`sys_role_permission`、`sys_resource_acl` |
| Model | `ai_provider_config`、`ai_api_key`、`ai_model_config`、`ai_model_version`、`ai_model_route` |
| Prompt | `ai_prompt`、`ai_prompt_version` |
| Knowledge | `ai_knowledge_base`、`ai_document`、`ai_document_version` |
| Agent | `ai_agent_config`、`ai_agent_version`、`ai_agent_tool`、`ai_agent_knowledge` |
| Tool | `ai_tool_config`、`ai_tool_version`、`ai_approval` |
| Workflow | `ai_workflow_config`、`ai_workflow_version` |
| Conversation | `ai_conversation` |
| **Task** | `platform_task` |
| **`platform-outbox`（基础设施，非业务模块）** | `platform_outbox` — **唯一写方**；各业务模块经 `OutboxPort` 写入（见 ARCH-005 §3.1） |
| **`platform-inbox`（基础设施，非业务模块）** | `platform_inbox` — **唯一写方**；各业务模块经 `InboxPort` 写入 |
| Evaluation | `ai_evaluation_dataset`、`ai_evaluation_job` |
| Billing | `ai_usage_record` |
| Audit | `ai_audit_log` |
| Integration | 服务集成配置及其专属记录 |

**说明**：

1. 表名是**现有数据字典中的设计对象**，不代表完整 DDL 已完成。
2. ✅ **Outbox / Inbox 归属已裁定**（`ARCH-005` §3.1）：**物理表由 `platform-outbox` / `platform-inbox` 基础设施组件维护，不归任何业务模块**；各业务模块经 `OutboxPort` / `InboxPort` 写入，不直接操作表。理由：Audit / Billing / Approval 也需发事件，若表归 Task，其他模块要么绕道（违反模块边界）、要么直写 Task 的表（违反表所有权）。
3. 具体外键、复合唯一键、索引和字段以**数据库设计文档**为准。
4. Python 数据表不属于 Java 模块。

### 7.3 多租户数据隔离

**每张租户业务表必须明确 `tenantId`。所有查询必须具备服务端租户约束。**

```sql
-- ✅ 正确
SELECT * FROM ai_agent_config
WHERE tenant_id = :tenantId AND id = :agentId;

-- ❌ 禁止
SELECT * FROM ai_agent_config WHERE id = :agentId;
```

> **资源 ID 只能用于定位，不能证明访问权限。**

跨模块资源引用必须校验：`tenantId` 一致 / 资源状态有效 / 当前版本可用 / 调用方拥有必要权限。

---

## 8. 事务与一致性设计

### 8.1 本地事务

**Java 事务只覆盖 `platform_db`。**

```text
BEGIN
  校验当前业务状态
  检查操作者权限
  写入业务记录
  写入配置版本或状态变化
  写入 Audit
  写入 Outbox
COMMIT
```

**事务内不允许**：调用 Python 长耗时执行接口 / 调用 LLM / 等待外部 HTTP 请求 / 执行文档解析 / 执行向量检索 / **等待用户审批**。

### 8.2 Outbox

**作用**：保证本地业务事务成功时，待发布事件也已持久化。

```text
Java Application → Database Transaction
                     ├── Business Data
                     └── Outbox Event
                            ↓
                      Outbox Relay → RocketMQ → Python Consumer
```

**事件至少具备**：`eventId` / `eventType` / `schemaVersion` / `aggregateId` / `tenantId` / `occurredAt` / `traceId` / `payload`

> **Relay 只发布 Java 自己产生的事实**（`ARCH-005` §3.3）。**不得把 Python 产生的 Execution / Step / Attempt 事实写入 `platform_outbox`** —— 除非 Java 自己确实产生了对应的业务事实（如经验证后形成的投影或治理决策）。
>
> **Payload 不得包含 API Key、Delegation 完整秘密或未经授权的用户正文。**

### 8.3 Inbox

**要求**：`eventId` 唯一 / producer 身份明确 / 同一事件重复投递可识别 / **不同内容复用同一事件 ID 必须拒绝** / 消费结果可恢复 / 消费失败具备重试与死信处理策略。

> **消息去重不等于执行 exactly-once。**

### 8.4 并发控制

**重要业务对象使用**：乐观锁 / Version / `If-Match` / CAS / 唯一索引 / 幂等键。

> **高并发操作不能只依靠应用层先查询再写入。**

---

## 9. Java 与 Python 协作架构

### 9.1 协作边界

**Java 是管理与授权权威。Python 是 AI 执行权威。**
**Java 不直接操作 Python 数据库，Python 不直接操作 Java 数据库。**

### 9.2 同步调用

**Java → Python**：Validate Agent / Validate Workflow / Execute Run 的受控入口 / 必要的运行状态核验。

**Python → Java**：Delegation 核验 / 资源授权核验 / Tool 审批消费 / Secret Lease 获取 / 当前配置与资源状态核验。

**调用要求**：内部服务身份 / mTLS / 短期 Delegation / 请求超时 / 受控重试 / Trace 传播 / 错误分类 / 幂等请求标识。

### 9.3 异步调用

**Java → Python**：`ExecuteRun` / `CancelRun` / `ResumeRun` / `DocumentProcessing` / `IndexBuild` / `IndexDelete`

**Python → Java**：`RunStatusChanged` / `ExecutionCompleted` / `UsageReported` / `DocumentProcessingCompleted` / `IndexGenerationReady` / `DeleteAcknowledged` / `EvaluationCompleted`

> 事件契约以 **ARCH-005** 和后续 API / 事件契约文档为准。

### 9.4 Python 故障处理

**Python 不可用时仍可用**：用户管理 / 租户管理 / 模型配置 / Prompt 配置 / Agent·Workflow 草稿编辑 / 审计查询 / 已有任务状态查询。

**但**：

- **新 AI 运行不能假装成功。**
- **受保护的 Tool 执行不能绕过授权。**
- **文档处理不能假装完成。**
- **未收到真实执行终态时不能伪造完成状态。**

---

## 10. Manifest 与配置发布

### 10.1 发布原则

Agent、Workflow 和其他可执行配置采用**不可变版本**。

**Java 负责**：草稿管理 / 资源绑定 / 版本冻结 / Hash 计算 / 发布授权 / 发布指针。
**Python 负责**：执行可行性校验 / 模型能力校验 / 执行图校验 / 运行时资源校验。

### 10.2 发布流程

```text
React        Java Platform        platform_db      Python Engine
  │                │                   │                 │
  ├─发布配置──────►│                   │                 │
  │                ├─读取草稿和依赖版本─►│                 │
  │                │ 校验权限并冻结 Hash │                 │
  │                ├───────Validate(版本, Hash)───────────►│
  │                │◄──────Validation Receipt─────────────┤
  │                │ 验证回执和 Hash    │                 │
  │                ├─If-Match / CAS───►│                 │
  │                ├─保存不可变版本+发布指针►│              │
  │                ├─写入 Audit 和 Outbox►│               │
  │◄──发布结果──────┤                   │                 │
```

### 10.3 回执约束

**Validation Receipt 必须绑定**：`tenantId` / `resourceId` / `version` / `manifestHash` / `validatorVersion` / `validatedAt` / `expiresAt` / `result`

> **回执过期、Hash 不匹配或版本变化时拒绝发布。**

---

## 11. 身份认证与授权

### 11.1 用户认证

React 通过 Java 公共 API 完成身份认证。Java 验证：Token 签名 / 有效期 / Issuer / Audience / 用户状态 / 租户状态 / `AuthEpoch`。

认证成功后建立：`userId` / `tenantId` / `authEpoch` / `permissionEpoch` / `principal`

> **不能信任客户端自行声明的 `tenantId`、`role` 或权限列表。**

### 11.2 资源授权

每次资源访问必须经过：

```text
1. 身份验证
2. 租户验证
3. 资源归属验证
4. 操作权限检查
5. 资源状态检查
6. 必要的权限 Epoch 复核
```

### 11.3 Delegation

Java 为一次受控执行签发**短期 Delegation**，至少绑定：

`issuer` / `audience` / `tenantId` / `userId` / `runId` / `manifestHash` / `actions` / `resources` / `authEpoch` / `permissionEpoch` / `iat` / `exp` / `jti`

> Python 必须验证签名、受众、有效期和范围。
> **Java 不可用时，受保护操作必须拒绝执行。**
> 设计真源：`ADR-206`。

### 11.4 管理员隔离

**平台超级管理员的运维权限与租户普通业务权限分开。**

**禁止**：随意切换 `tenantId` 后继续使用普通用户 Token / 使用客户端 Header 提升管理员权限 / **将平台管理员默认映射为所有租户普通资源访问者**。

> 跨租户运维必须经过**明确的受控操作入口**并留下审计。

---

## 12. 密钥管理

### 12.1 Key 保存

采用**信封加密**：DEK 加密业务密钥 / KEK 由外部密钥管理系统保护 / 保存 `ciphertext`·`nonce`·`wrapped DEK`·`KEK Version` / **AAD 绑定 tenant·provider·purpose**。

### 12.2 秘密租约

Python 通过 Java 获取**短期 Secret Lease**，必须绑定：`tenantId` / `runId` / `providerId` / `modelVersion` / `purpose` / `delegation` / 有效期。

**禁止**：Key 返回 React / Key 写入 Prompt / **Key 写入 MQ** / **Key 写入 Checkpoint** / **Key 写入日志** / 无期限下载完整 Key。

> **Key 禁用或租约失效后，新的模型调用必须被阻止。**

---

## 13. Task / Run 控制架构

### 13.1 Java 负责

Run 创建授权 / 幂等键 / 预算预留 / Manifest / Deadline / Cancel Intent / Resume Intent / Task 状态投影 / 事件查询。

### 13.2 Python 负责

Execution Claim / Worker Lease / **Attempt** / **Fencing Token** / Checkpoint / Step / 实际执行状态 / 运行事件 / **执行终态**。

> 重试载体：**同一 Execution 内 `attempt_no` 递增**，不新建 Execution 行（`DEC-TECH-001` §二 / `数据字典` §4.6）。

### 13.3 创建 Run

**必须在 Java 本地事务中完成**：

```text
校验用户身份 → 校验资源授权 → 校验发布版本 → 检查幂等键
→ 生成 Manifest → 预留预算 → 创建 Task → 写入 Outbox
→ 写入审计 → 提交事务
```

消息 Relay **在事务提交后**投递 `ExecuteRun`。

> **相同 tenant、user、操作类型和幂等键的重复请求应返回原有运行结果，不重复创建运行。**

### 13.4 取消 Run

Java 记录取消意图。**Python 负责确认实际终态。**

> **不能将「请求已发送」显示为「任务已取消」。**

### 13.5 事件续传

**SSE 断开**：不取消运行 / 不重新创建运行 / **使用原 `runId` 恢复事件读取** / 使用事件序号续传 / **重新验证访问权限**。

---

## 14. Usage 与账本

### 14.1 计量职责

**Python**：产生 Provider 调用事实 / 记录每次 attempt / 上报 Token 数量 / 上报 `ProviderRequestId` / 上报 Usage 来源 / 上报不确定费用状态。

**Java**：事件去重 / 价格版本匹配 / 预算结算 / **唯一账本写入** / 补账 / 多币种管理 / 对账。

### 14.2 入账约束

**推荐业务唯一约束**：`tenantId` + `callId` + `attemptNo`

**金额采用 Decimal。必须区分**：已知实际费用 / 估算费用 / 尚未确认费用 / 供应商账单待对账费用。

> **`UNKNOWN` 不能作为零费用处理。**
> 设计真源：PRD-16 + `数据字典` L11「金额用 `NUMERIC(20,8)`+`currency`，usage 未知字段 `NULL`，**不以 0 代表未知**」。

---

## 15. 删除与数据生命周期

### 15.1 删除流程

```text
React        Java Platform      platform_db      RocketMQ     Python Engine
  │                │                 │              │              │
  ├─请求删除──────►│                 │              │              │
  │                ├─撤权+DELETING+Outbox─►│        │              │
  │                │◄──提交成功──────┤              │              │
  │                ├──────DeleteCommand───────────►│              │
  │                │                 │              ├─投递────────►│
  │                │                 │              │  幂等清理执行数据
  │                │◄──────DeleteAcknowledged──────────────────┤
  │                │─校验 ACK 并最终 DELETED─►│     │              │
```

### 15.2 删除约束

- **Java 先撤销访问权限。**
- Python 清理执行事实、向量、Chunk 和关联对象。
- **删除命令使用稳定 `commandId`。**
- **清理失败必须保留可重试记录。**
- **ACK 必须能核验资源、版本和清理范围。**
- **Java 收到有效 ACK 后才标记最终删除。**
- **对象存储清理必须支持对账。**

---

## 16. API 设计规范

### 16.1 公共 API

**浏览器和外部 SDK 只访问 Java 公共 API。** 统一前缀：`/api/v1/`

```text
/api/v1/auth          /api/v1/tenants       /api/v1/users
/api/v1/providers     /api/v1/models        /api/v1/prompts
/api/v1/knowledge-bases  /api/v1/documents  /api/v1/agents
/api/v1/tools         /api/v1/workflows     /api/v1/conversations
/api/v1/runs          /api/v1/evaluations   /api/v1/usage
/api/v1/billing       /api/v1/audit
```

> **具体资源、方法、请求体、响应体和错误码由 `API契约` 文档确定。**

### 16.2 内部 API

**内部接口必须与公共 API 分离。** 建议：`/internal/v1/engine/...`

> **该路径仅用于 Java / Python 服务间通信，必须具备服务身份认证。**
> **不能只靠 URL 路径判断调用方可信。**

### 16.3 API 通用规范

明确请求和响应 DTO / 统一错误结构 / 统一分页格式 / **支持幂等键** / 长耗时操作返回异步任务标识 / **敏感字段不回传** / 关键状态变化提供版本或 ETag / 明确请求超时和重试语义。

---

## 17. 异常处理规范

| 类型 | 示例 | 处理 |
|---|---|---|
| 参数错误 | Schema 不合法 | 400 |
| 未认证 | Token 无效 | 401 |
| 无权限 | ACL 拒绝 | 403 |
| 资源不存在 | ID 不存在或不可见 | 按安全策略返回 **404** |
| 状态冲突 | 版本已变化 | 409 |
| 幂等冲突 | 同一 Key 不同请求内容 | **409** |
| 限流 | 配额或速率超限 | 429 |
| 下游不可用 | Python / MQ 不可用 | 503 或异步待处理 |
| 内部错误 | 未预期异常 | 500 |

> **异常消息不能包含**：完整 API Key / 数据库连接字符串 / SQL 敏感参数 / 完整 Delegation / 未脱敏用户数据。
> 与 `API契约` §1 九种状态码一致（401/403/404/409/412/422/428/429/503/504）。

---

## 18. 可观测性

**Java 必须提供**：结构化日志 / Metrics / Trace / MQ 消费延迟 / **Outbox 积压** / API P95·P99 / Python 调用失败率 / 任务创建和状态投影延迟 / Usage 入账延迟 / **删除待办数量** / 授权拒绝数量。

**核心上下文**：`traceId` / `tenantId` / `userId` / `runId` / `commandId` / `eventId` / `resourceId`

> **高基数 ID 不应无控制地作为 Prometheus 指标标签。**
> **审计数据与普通运行日志分离管理。**

---

## 19. 测试架构

### 19.1 单元测试

领域状态转换 / 权限规则 / 版本发布规则 / Manifest Hash / 幂等键 / 预算计算 / Usage 计价 / **审批一次消费**。

### 19.2 集成测试

PostgreSQL 真实迁移 / Mapper / 唯一索引 / 乐观锁 / 事务回滚 / **Outbox 原子性** / Inbox 去重 / Redis Adapter / MQ 消费恢复。

### 19.3 安全测试

跨租户访问 / 伪造 tenant Header / 过期 Delegation / audience 不匹配 / runId 不匹配 / `permissionEpoch` 变化 / **审批参数篡改** / **审批重放** / Secret Lease 越权 / **Key 禁用后的调用** / **删除后旧资源访问**。

### 19.4 故障测试

Python 不可用 / MQ 不可用 / Relay 宕机 / 重复消息 / 消息乱序 / 消费进程崩溃 / Usage 延迟 / **Delete ACK 丢失** / Python 执行成功但事件延迟 / **Java 重启后的状态恢复**。

### 19.5 架构门禁

**使用 ArchUnit 检查**：

- Domain 不依赖 Spring。
- Domain 不依赖 Mapper。
- 模块不得访问其他模块内部包。
- Controller 不直接调用 Mapper。
- **Common 不依赖业务模块。**
- **Integration 不包含业务领域规则。**

> **架构测试必须同时具备合法样本 PASS 和违规样本 FAIL。**
> ——单靠"合法样本通过"无法证明规则有效，必须有一个反例被拦住。

---

## 20. 原 V2.0 文档保留的 7 条核心用例（迁移自旧版）

> 以下内容来自 V2.0 旧版（45 行），**全部保留**，作为核心用例的业务规则摘要。

| 用例 | Java 本地事务 | 对 Python 的协调 |
|---|---|---|
| 发布 Agent/Workflow | 校验管理权限/版本关系，保存发布指针与 Outbox | 先按同 hash 进行结构/能力/图 validate，**回执过期或 hash 不同拒绝发布** |
| 创建运行 | 认证、资源授权、预算预留、version manifest、task+outbox | 至少一次发送 ExecuteRun，**重复 key 返回原 run，不重复执行** |
| 上传/索引 | 文档元数据/安全对象路径、version、任务 | Python 处理并回报 generation/manifest 状态 |
| 配置/密钥禁用 | 版本化状态/permission epoch、审计 | 通知失效；**运行在下一工具/检索/输出前复查，通知非唯一防线** |
| 取消/恢复 | 校验运行属主/运维能力，记录意图与 command | Python 决定安全执行终态/恢复 checkpoint |
| 计量入账 | 按 callId/attempt 去重、Decimal+currency、计价版本 | 消费事实/补账，**UNKNOWN 费用不能计零** |
| 文档/会话删除 | 撤授权/标 DELETING、Outbox | 接清理 ACK 后最终删除，**失败保留待办** |

**补充规则（原文保留）**：

> 执行图 validate 不在数据库长事务内；先冻结草稿 hash，调用后短事务用 `If-Match`/CAS 确认 hash/版本未变。**不要先调用外部服务后无条件发布新编辑内容。**

---

## 21. 实施阶段建议

> ⚠️ **本节的 M0～M8 属 `PLAN-001` 的【第九阶段：正式开发与交付】。**
> 当前处于**第二阶段【系统架构设计】**，本节**尚未进入执行**。

| 阶段 | 实施内容 | 关键验收 |
|---|---|---|
| M0 | Java 工程骨架与依赖治理 | 空库启动、构建、模块门禁 |
| M1 | Tenant / User / Security | 身份、租户隔离、权限负例 |
| M2 | Model / Prompt | Key 加密、版本、秘密租约 |
| M3 | Knowledge | 元数据、ACL、Generation 协议 |
| M4 | Agent / Tool / Workflow | 版本、Hash、发布校验、审批 |
| M5 | Task / Integration | Run 创建、Outbox、Inbox、恢复 |
| M6 | Conversation / Evaluation | 元数据和评估任务管理 |
| M7 | Billing / Audit | 唯一账本、补账、审计 |
| M8 | 生命周期与可靠性 | 删除 ACK、对账、故障演练 |

> **不得在 M1 安全边界未验证前开放真实企业数据和高风险工具。**
> **不得将工程目录创建成功当作业务模块完成。**

---

## 22. 架构验收条件

### 22.1 模块边界

- [ ] Java 不访问 `ai_engine_db`。
- [ ] Python 不访问 `platform_db`。
- [ ] 所有业务模块具备唯一数据所有权。
- [ ] 模块之间通过公开 API 协作。
- [ ] 不存在循环依赖。
- [ ] **Common 不承载业务逻辑。**

### 22.2 安全

- [ ] Java 是唯一身份和授权权威。
- [ ] `tenantId` 不信任客户端自报。
- [ ] ACL 检查覆盖资源访问。
- [ ] Delegation 具备严格范围与有效期。
- [ ] **高风险审批绑定 `argsHash` 并一次性消费。**
- [ ] Key 采用受控秘密租约。
- [ ] **授权服务不可用时受保护操作 fail-closed。**

### 22.3 可靠性

- [ ] **Outbox 与业务数据同事务。**
- [ ] Inbox 支持幂等消费。
- [ ] Run 创建支持幂等。
- [ ] **Python 执行状态不被 Java 伪造。**
- [ ] Usage 具备唯一账本。
- [ ] **`UNKNOWN` 不被当成零。**
- [ ] 删除具有撤权、清理、ACK 和最终状态。

### 22.4 工程

- [ ] Domain 不依赖框架。
- [ ] Application 负责用例编排。
- [ ] Infrastructure 实现外部 Adapter。
- [ ] API 不直接访问 Mapper。
- [ ] 数据库迁移可重复验证。
- [ ] **ArchUnit 具备有效门禁（含违规样本 FAIL）。**
- [ ] 真实 PostgreSQL 集成测试通过。

---

## 23. 相关文档

| 文档 | 关系 |
|---|---|
| **ARCH-001《系统总体架构设计》** | 上层架构约束 |
| ARCH-003《Python AI Engine 详细架构设计》 | 执行端协作 |
| ARCH-004《React 前端应用架构设计》 | 公共 API 消费端 |
| ARCH-005《双后端通信与事件架构》 | **内部通信契约** |
| ARCH-006《身份认证与授权架构》 | 安全详细设计 |
| ARCH-007《数据安全与多租户隔离架构》 | 租户隔离与数据安全 |
| ARCH-008《Agent、Tool 与 Workflow 安全执行架构》 | 执行安全边界 |
| ARCH-009《可观测性、执行追踪与审计架构》 | 运行保障与审计 |
| ARCH-010《部署架构、环境隔离、容灾与运维设计》 | 部署和运维 |
| ARCH-011《API 契约、内部服务通信与接口治理架构》 | 接口治理 |
| ARCH-012《文件与对象存储架构》 | 文件生命周期 |
| **ARCH-013《配置版本与运行 Manifest 架构》** | **配置版本中心、发布校验、Manifest 生成与持久化（Java 为配置权威）** |
| **ARCH-014《集成接入与外部生态治理架构》** | **集成主体、凭据、连接治理（8 类集成实体归 Java）** |
| `06-数据库设计/数据字典.md` | 数据所有权和字段约束 |
| `02-系统架构/Java-Python职责边界.md` | **双后端唯一真源** |
| `02-系统架构/模块划分.md` | **工程结构唯一真源** |
| `ADR-201`～`ADR-208` | 已确定架构决策 |
| **`ADR-205`（配置冻结与 Manifest 发布校验）** | **配置不可变、双 Hash、Validate 回执绑定、冻结≠权限冻结** |
| **`ADR-209`（Java 管 Key / Python 短期秘密租约）** | ⚠️ **未建档**，内容见 `ARCH-013` §11 与 `API契约` §4 |
| **`ADR-210`（RAG ACL 前置过滤 + 输出前复查）** | ⚠️ **未建档**，内容见 `ARCH-007` §9.2 |
| **`SPEC-CONC-001`（并发控制统一索引）** | **CAS / 乐观锁 / UK / Lease+Fencing / 幂等键 的选型判据** |
| **`SPEC-STATE-001`（状态机总表）** | **22 项状态机与终态命名** |
| `09-安全设计/安全设计.md` | 安全约束 |
| `07-接口与事件契约/API契约.md` | 接口唯一真源 |

---

## 24. 与既有裁定的差异（用户稿 vs 已裁定内容）

> **本节记录用户提供的 ARCH-002 稿与仓库既有裁定不一致之处，按 §23 原则"先登记冲突"处理。**

### 24.1 ⚠️ Task 状态集：9 态 vs 13 态

| 项 | 用户稿 §5.11 | **已裁定（`ADR-208 §5.1`）** |
|---|---|---|
| 状态数 | **9 态** | **13 态** |
| 差异 | 缺 `READY`/`DISPATCHING`/`DISPATCHED`/`WAITING_APPROVAL`/`RETRY_WAIT`/`DEAD_LETTER` | 完整 13 态 |
| 拼写 | **`SUCCEEDED`** | **`SUCCESS`**（`SPEC-STATE-001` 已裁定单数） |
| 额外 | 有 `QUEUED`、`ACCEPTED` | **无此二态** |

**处理**：**本文按 13 态（`ADR-208 §5.1`）执行**，用户稿的 9 态不采用。

**理由**：

1. `ADR-208` 是 `SPEC-STATE-001` 第 2 项状态机的**指定真源**（L158）。
2. `SPEC-STATE-001` L183 明确 Platform Task 终态集合为 `SUCCESS`/`FAILED`/`CANCELED`/`TIMEOUT`/`UNKNOWN`/`REJECTED`/`EXPIRED`。
3. **`SUCCEEDED` 已被 2026-12-14 裁定为 `SUCCESS`**（`PRD-10` L912「已全部改齐」）。
4. 用户稿的 `QUEUED`/`ACCEPTED` 与 13 态中的 `READY`/`DISPATCHED` 语义重复，并存会造成"到底该写哪个"的歧义。

> **登记为 `DEP-PRD-108`。** 若确需改为 9 态精简版，须同步修订 `ADR-208 §5.1` 与 `SPEC-STATE-001` 第 2 项，不能只在 ARCH-002 单方面改。

### 24.2 ✅ Outbox / Inbox 归属已裁定（`ARCH-005` §3.1）

**原问题**：用户稿 §7.2 将 `platform_outbox`/`platform_inbox` 列为 **Task 模块**所有，但 `Audit`、`Billing`、`Approval` 等模块也需写 Outbox。若只有 Task 能写，其他模块要么绕道（违反模块边界），要么直接操作 Task 的表（违反表所有权）。

**裁定（`ARCH-005` §3.1，2026-12-14）**：采用**方案 A**。

| 层 | 归属 |
|---|---|
| **物理表** | `platform_outbox` / `platform_inbox` 在 `platform_db`，由 **`platform-outbox` / `platform-inbox` 基础设施组件**唯一维护，**不归任何业务模块** |
| **代码入口** | 业务模块只经 `OutboxPort` / `InboxPort` 写入，**禁止直接操作表** |
| **事件语义** | 归属产生该事件的业务模块（`agent.published` 归 Agent，`usage.reported` 归 Billing）|

**不采用方案 B**（每模块独立 Outbox 表）的原因：表数量膨胀 + Relay 需对每张表重复实现抢占/租约逻辑。**保留为备选**，若单表成为热点再拆分。

> `platform-outbox` / `platform-inbox` 是**基础设施组件**，不承载业务规则，**不进入 §6.1 业务依赖图**。
> `DEP-PRD-109` 已闭环。

### 24.3 ⚠️ Security 与业务模块依赖方向

**用户稿 §22 自认**：「授权检查要避免 Security 反向依赖所有业务 Repository。」

**当前 §6.1 依赖表**中，各业务模块 **→** Security（正向），符合要求。**但未说明 Security 如何获知资源 ACL。**

**风险**：`sys_resource_acl` 表在 Security 模块名下（§7.2），若所有资源 ACL 都存这一张表，Security 需要知道"agent"是什么——**这就产生了反向依赖**。

**处理建议**（待 ARCH-006 定）：

- 方案 A：`sys_resource_acl` 保持**多态**（`resource_type` + `resource_id`），Security **只认 ID 与类型字符串，不认业务语义**——不产生反向依赖。
- 方案 B：各模块维护自己的 ACL 表，Security 只提供"判定算法"不持有数据。

> **本文按方案 A 记录**（与 `数据字典` `sys_resource_acl` 的 `resource_type/resource_id` 多态设计一致）。登记 `DEP-PRD-110`。

---

## 24A. 与 ARCH-005 的一致性修订记录（2026-12-14）

> 按用户要求，修订 ARCH-005 影响到的内容时**逐项记录**：原文依据 / 冲突位置 / 修订内容 / 影响引用 / 关闭条件。
> 本节是**ARCH-002 与 ARCH-005 的同步凭证**。

### 24A.1 Outbox / Inbox 归属

| 项 | 内容 |
|---|---|
| **原文依据** | `ARCH-005` V2.1 §3.1（归属结论）+ §3.2（三层归属区分）：「**双后端独立 Outbox + 双后端独立 Inbox**；Java Outbox/Inbox 在 `platform_db`；物理表由 `platform-outbox`/`platform-inbox` 基础设施组件唯一维护，不归任何业务模块」 |
| **冲突位置** | 本节 §7.2 表所有权原将 `platform_outbox`/`platform_inbox` 列于 **Task 模块**下 |
| **修订内容** | ① §7.2 表所有权拆出两行，标注为「**`platform-outbox`（基础设施，非业务模块）**」与「**`platform-inbox`**」，各注「**唯一写方**」+「业务模块经 `OutboxPort`/`InboxPort`」<br>② §7.2 说明第 2 条改为「✅ 已裁定」并写入理由<br>③ §24.2 由「⚠️ 待裁定」改为「✅ 已裁定」 |
| **影响引用** | 无外部文件引用 ARCH-002 §7.2 的 Outbox 归属表述；`DOC-001` 已登记版本；`DOC-002` 的 `DEP-PRD-109` 已关联 |
| **关闭条件** | ✅ §7.2 已改 / ✅ §24.2 已改 / ✅ 无残留「Task 模块所有」结论性表述（仅 §24.2「原问题」历史陈述保留） |

### 24A.2 事务边界

| 项 | 内容 |
|---|---|
| **原文依据** | `ARCH-005` §4.2：「**业务数据与 Outbox 必须同库**；必须使用同一个本地数据库事务；Outbox 写入失败时业务事务必须回滚」 |
| **冲突位置** | §8.1 原表述「Java 事务只覆盖 `platform_db`」——**方向正确但未明示 Outbox 必须同事务** |
| **修订内容** | §8.1 事务模板已含「写入 Outbox」步骤；§8.2 已明确「**保证本地业务事务成功时，待发布事件也已持久化**」；§22.3 验收已含「**Outbox 与业务数据同事务**」 |
| **影响引用** | 无 |
| **关闭条件** | ✅ 三处表述一致，无需额外修改 |

### 24A.3 事件发布职责

| 项 | 内容 |
|---|---|
| **原文依据** | `ARCH-005` §3.3（Java Outbox 只发 Java 事实）：「**Java 不得将 Python 产生的 Execution、Step、Attempt 事实写入 Java Outbox**」 |
| **冲突位置** | §8.2 原只描述「Relay → RocketMQ → Python Consumer」的**发送侧**，未明确**只能发自己产生的事实** |
| **修订内容** | §8.2 保持原文（发送机制）+ §3.1 架构边界已含「**Java 不是第二套执行引擎**」+ §5.11「**Java 管理任务控制意图，不作为 Python 执行状态的第二真源**」——**三者合起来构成完整约束** |
| **影响引用** | 无 |
| **关闭条件** | ⚠️ **建议补强**：§8.2 应显式加一句「Relay 只发布 **Java 自己产生**的事实，不得代发 Python 事实」——见下方 24A.6 待办 |

### 24A.4 Java 侧表结构

| 项 | 内容 |
|---|---|
| **原文依据** | `数据字典` 实际表名：`platform_outbox` / `platform_inbox`（非 `platform_outbox_event`） |
| **冲突位置** | `ARCH-005` §4.7 示例用了 `platform_outbox_event` / `ai_engine_outbox_event` |
| **修订内容** | **ARCH-005 §4.7 已自行标注**：「应优先遵循既有定义…而不是在 ARCH-005 中另造一套物理命名」。ARCH-002 §7.2 使用实际表名 `platform_outbox`/`platform_inbox` ✅ |
| **影响引用** | 无 |
| **关闭条件** | ✅ 已一致（ARCH-002 用实际名；ARCH-005 已声明以实际名为准） |

### 24A.5 模块边界（基础设施组件）

| 项 | 内容 |
|---|---|
| **原文依据** | `ARCH-005` §3.2：「物理表由 `platform-outbox`/`platform-inbox` 基础设施组件唯一维护」 |
| **冲突位置** | §3.2 Maven 工程结构**未包含** `platform-outbox` / `platform-inbox` |
| **修订内容** | 保持 §3.2 不加新 Maven 模块（因 `ARCH-005` §3.2 明确「不承载业务规则，**不进入业务依赖图**」）；在 §7.2 表所有权中标注为「基础设施，非业务模块」 |
| **影响引用** | 若阶段九实施时需独立 Maven 模块，须回头更新 §3.2 |
| **关闭条件** | ⚠️ **待阶段九确认**：`platform-outbox`/`platform-inbox` 是独立 Maven 模块，还是 `platform-common` 内的包 |

### 24A.6 本章待办（3 项）

| # | 待办 | 原因 |
|---|---|---|
| 1 | §8.2 补一句「Relay 只发 Java 自己产生的事实」 | 当前约束分散在 §3.1/§5.11，读者可能漏掉 |
| 2 | 确认 `platform-outbox`/`platform-inbox` 的实现位置（独立模块 vs `platform-common` 内包） | 影响阶段九工程结构 |
| 3 | 同步 `ARCH-005` §26.1 的 Outbox 状态名差异（`ADR-208` 五态 vs `ARCH-005` 五态） | 影响 `platform_outbox.status` 的 CHECK 约束 |

> **以上 3 项登记为 `DEP-ARCH-017`（见 `DOC-002`）。**

---

## 24B. 下游 DB 设计必须承接的实体清单（Java 侧）

> **本节用途**：DB 详细设计阶段逐项核对，避免漏建。实体真源为 `数据字典`；本节只列**归属 Java `platform_db`** 的实体与设计要点，不重复字段定义。
>
> ⚠️ `AUDIT-GAP-001` 已登记 **43 类无表 + 25 动作 + 9 裁定**，下列标注「⚠️ 无表」者须在 DB 设计中新建。

### 24B.1 身份与授权域（`数据字典` §2 已定）

`sys_tenant` / `sys_user` / `sys_role` / `sys_permission` / `sys_user_role` / `sys_role_permission` / `sys_resource_acl`（多态，`subject_type` 支持 `api_client`）。

**设计要点**：
- `sys_user.auth_epoch` 与 `sys_tenant.authorization_epoch` 是**撤权唯一有效手段**（`ARCH-007` §7）。
- `sys_resource_acl` 必须 ALLOW-only、默认拒绝；`subject_type` 需容纳 `user` / `role` / `api_client`。
- 并发字段：按 `SPEC-CONC-001` C2 为可编辑资源加 `row_version`。

### 24B.2 配置版本域（`ARCH-013` + `ADR-205`）

| 实体 | 状态 | 设计要点 |
|---|---|---|
| `ai_provider_config` / `ai_api_key` | ✅ 已有 | Key 独立管理；AAD 绑定 tenant/provider/purpose |
| `ai_model_config` / `ai_model_version` / `ai_model_route` | ✅ 已有 | `definition_hash`（注意与其他版本表 `hash` 命名不一致，见 `CONFIG-DEC-013`） |
| `ai_prompt` / `ai_prompt_version` | ✅ 已有 | 不可变版本；`published_version_id` 为可变指针 |
| `ai_agent_config` / `ai_agent_version` / `ai_agent_tool` / `ai_agent_knowledge` | ✅ 已有 | 依赖版本显式引用，禁 `latest` |
| `ai_tool_config` / `ai_tool_version` | ✅ 已有 | 秘密仅存 ref，非 Key 本体 |
| `ai_workflow_config` / `ai_workflow_version` | ✅ 已有 | `validation_receipt` 存 Python 回执，绑定 hash |
| **`ai_manifest` / `platform_manifest`** | ⚠️ **无表** | **ADR-205 决策 4 要求 Java 保存权威 Manifest**（`manifest_id`/`run_id`/`manifest_hash`/`schema_version`/内容或不可变引用）；当前只有 `platform_task.manifest_hash` 单个 Hash ��，**不足以复现完整快照** |
| **Validate 回执表** | ⚠️ **无表** | ADR-205 决策 3 的 6 个绑定条件需要持久化回执；`ai_workflow_version.validation_receipt` 只存单版本，**Agent/Prompt/Tool 无落点** |

**设计要点**：
- **所有 `*_version` 表内容不可变**（`ADR-205` 决策 1）；只允许改 `status` 与父表 `published_version_id`。
- `UK(tenant_id, <config_id>, version)` 保证版本号唯一（`SPEC-CONC-001` C3）。
- 发布指针切换用 **CAS**（`SPEC-CONC-001` C1），不用「先查后改」。

### 24B.3 知识与文档域（`ARCH-012`）

`ai_knowledge_base` / `ai_document` / `ai_document_version`（✅ 已有）。

**设计要点**：
- `ai_document.status` 状态机**已登记** `SPEC-STATE-001` §4.1 #21，**不设 `DELETE_FAILED`**（清理失败保持 `DELETING`）。
- `ai_document_version.object_key` 不公开、不建外键到对象存储。
- **上传会话表** ⚠️ **无表**（`ARCH-012` §7.3 首定义，12 态已登记 `SPEC-STATE-001` #20）——若无此表，上传与数据库无法保证最终一致。

### 24B.4 任务、审批与消息域（`ADR-208` + `ADR-207`）

`platform_task` / `ai_approval` / `ai_approval_decision` / `ai_approval_consumption` / `platform_outbox` / `platform_inbox`（✅ 已有）。

**设计要点**：
- `ai_approval` 一次性消费走 **原子 CAS**（`UPDATE ... WHERE status='APPROVED' AND payload_hash=...`），**不得先查后改**（`SPEC-CONC-001` A1）。
- `platform_outbox` / `platform_inbox` 已含 `lease_owner`/`lease_until`/`fencing_token`/`retry_count`。
- `platform_inbox` UK `tenant,event,producer`；`engine_inbox` UK `tenant,command,producer`——**两者不等价**，须在阶段三统一（`ARCH-005` §26.2）。

### 24B.5 账本、审计与评估域

`ai_usage_record`（唯一账本）/ `ai_audit_log`（append-only）/ `ai_evaluation_dataset` / `ai_evaluation_job`（✅ 已有）。

**设计要点**：
- `ai_usage_record` 是**唯一账本**，`engine_usage_event` 是**事实**，两者不可合并（`ARCH-009` §10）。
- `ai_audit_log` append-only，不得 UPDATE/DELETE；`expires_at` 支持生命周期清理。
- **评估域 8 类无表**（`DEP-PRD-060`）：Feedback / QualityIssue / EvaluationCase / Evaluator / Annotation / Experiment / QualityGate / QualityReport。

### 24B.6 集成域（`ARCH-014`，全部 ⚠️ 无表）

| 实体 | 说明 |
|---|---|
| `api_client` | 集成主体，4 态生命周期（已登记 `SPEC-STATE-001` #22） |
| `api_client_credential` | 凭据（不可逆存储，明文只返回一次） |
| `api_permission_scope` | **映射层**，非授权真源，映射到 `sys_resource_acl` |
| `integration_connection` | 连接（7 态状态机） |
| `integration_connection_version` | 连接版本（不可变） |
| `mcp_server_connection` | MCP 连接（P1） |
| `mcp_discovered_tool` | MCP 发现结果（**归 Java**，待审核数据） |
| `external_call_record` | 外部调用记录（**归 Java**，与 Provider Usage 不可合并） |

> **本域 8 表全部无表**，是 DB 设计需要新建的最大一块。详见 `ARCH-014` §8。

### 24B.7 必须核对的三项一致性

| # | 核对项 | 依据 |
|---|---|---|
| 1 | Hash 字段命名统一（`definition_hash` vs `hash`） | `CONFIG-DEC-013`（待决） |
| 2 | `platform_inbox` 与 `engine_inbox` UK 差异 | `ARCH-005` §26.2 |
| 3 | Outbox 状态名（`ADR-208` 五态 vs `ARCH-005`） | `DEP-ARCH-011` |

---

## 25. 修订历史

| 版本 | 日期 | 修订内容 | 状态 |
|---|---|---|---|
| V2.0 | 2026-12-10 | 初版（45 行 / 3.5KB，原文件名已废弃） | 历史基线 |
| **V2.1** | **2026-12-14** | **按 `文档索引` #10 计划升级为 `ARCH-002` 并改名**；新增技术栈/工程结构/四层架构/15 个模块详设/依赖关系/表所有权/事务/协作/Manifest/认证/密钥/Task 控制/账本/删除/API/异常/可观测/测试/验收；**原 7 条核心用例表完整保留（§20）**；**修正用户稿两处与既有裁定不一致（Task 13 态、`SUCCESS` 拼写）**；登记三项待裁定（Outbox 归属、Security 依赖方向） | **DRAFT** |
| **V2.2** | **2026-12-15** | ① **§23 补 6 项引用**：`ARCH-013`（配置版本中心）、`ARCH-014`（集成 8 实体）、`ADR-205`（配置冻结决策）、`ADR-209`/`ADR-210`（⚠️ 均未建档，标注）、`SPEC-CONC-001`（并发选型）、`SPEC-STATE-001`（22 项状态机）。② **新增 §24B「下游 DB 设计必须承接的实体清单」**：按 6 个域分类列出已有表与 **⚠️ 无表** 项，并标注 3 项必须核对的一致性差异。③ 明确 `ai_manifest`/Validate 回执/上传会话/集成 8 表为 DB 设计必须新建项 | **DRAFT** |

---

**文档状态声明**

ARCH-002 V2.2-DRAFT 是**目标** Java Platform 架构设计。**本文不代表**：Java 工程已创建 / 所有 Maven 模块已存在 / 数据库 DDL 已完成 / 所有 API 已实现 / 安全能力已通过生产验证 / MQ 和 Python 协作链路已运行。

**后续实施必须以可执行代码、自动化测试、集成测试和故障验证作为完成依据。**

与已有 V2.0-DUAL 架构文档不一致时，**先登记冲突，明确原文依据和影响范围，再修改权威文档，不得静默覆盖。**