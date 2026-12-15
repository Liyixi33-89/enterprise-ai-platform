# ARCH-010：部署架构、环境隔离、容灾与运维设计

| 文档属性 | 内容 |
|---|---|
| 文档编号 | **ARCH-010** |
| 文档版本 | **V1.0-DRAFT** |
| 所属阶段 | **第二阶段：系统架构设计** |
| 架构基线 | V2.0-DUAL |
| 文档状态 | 待架构评审 |
| 上游文档 | ARCH-001～ARCH-009 |
| **真源依赖** | **`ADR-202`（三进程部署）、`ADR-203`（双库/账号角色）、`ADR-206`（mTLS/Delegation）、`ADR-208`（Task/Outbox/Lease）、`技术选型`（RocketMQ/Redis/MinIO/Compose）、`版本基线`（版本锁定与 M0.1 门）、`PRD-15`（配置/版本/环境）、`PRD-17`（删除治理）、`ARCH-009`（观测衔接）** |
| 关联需求 | PRD-01～PRD-17 |
| 建立日期 | 2026-12-14 |

> ### ⚠️ 文档编号第四轮偏离（必读）
>
> 截至 ARCH-009 建档时，`总体架构` §14 的编号为：009 可观测性 / 010 文件与对象存储 / 011 Manifest（固定位）/ 012 部署拓扑。
>
> 本轮用户要求 **ARCH-010 = 部署架构、环境隔离、容灾与运维设计**。
>
> 这是**连续第四轮**编号偏离（前三轮见 ARCH-007/008/009 头部说明）。**处置**：本文占用 ARCH-010；**文件与对象存储架构顺延至 ARCH-012**；ARCH-011（Manifest，固定位）不变。
>
> | 编号 | 本轮起生效 | 上一版 |
> |---|---|---|
> | **ARCH-010** | **部署架构、环境隔离、容灾与运维** | 文件与对象存储 |
> | **ARCH-011** | 配置版本与运行 Manifest（固定位，不变） | 同左 |
> | **ARCH-012** | **文件与对象存储** | 部署拓扑与容量 |
>
> 已登记 `DEP-ARCH-035`，`总体架构` §14 表已同步。

> ### 本文定位（必读）
>
> **本文不是部署、数据库隔离或技术选型的第二次定义。**
>
> | 已有真源 | 覆盖内容 |
> |---|---|
> | **`ADR-202`** | **三进程部署（Java API / Python API / Python Worker）** |
> | **`ADR-203`** | **双库隔离、账号角色（`platform_app_role`/`ai_engine_app_role`）、pgvector** |
> | **`技术选型`** | **RocketMQ / Redis / MinIO / Docker Compose / K8s 后续** |
> | **`版本基线`** | **Java21/Boot3、Python≥3.12、精确版本 M0.1 锁定** |
> | **`ADR-206`** | **mTLS 服务身份与短期 Delegation** |
> | **`ADR-208`** | **Task/Outbox/Inbox/Lease/Fencing** |
> | **`ARCH-009`** | **观测、告警、SLO 体系** |
>
> **本文职责**：把上述分散约束**落到可部署的运行环境**，并补足它们在**网络分区、环境隔离、备份恢复、容灾、CI/CD、容量规划**维度的空缺。
>
> **凡与上述真源冲突，以真源为准。**

> ### V1.0 修正了 1 处真源冲突
>
> 用户稿在**数据库账号命名**处与 `ADR-203` 不一致。详见 §24。

---

# 1. 文档目的

本文定义企业级 AI Agent / RAG 平台的部署架构、环境隔离、容灾恢复和生产运维体系。

主要解决以下问题：

1. React、Java Platform、Python AI Engine 如何部署。
2. Java API、Python API、Python Worker 如何独立构建、发布和扩容。
3. `platform_db` 与 `ai_engine_db` 如何隔离。
4. PostgreSQL、Redis、MinIO、RocketMQ 如何部署和管理。
5. 开发、测试、预生产、生产环境如何隔离。
6. Docker Compose 与 Kubernetes 如何分阶段引入。
7. 如何管理配置、密钥、证书和服务身份。
8. 如何实现服务高可用和故障隔离。
9. 如何进行数据库、对象存储和执行状态备份。
10. 如何制定 RPO、RTO 和灾难恢复流程。
11. 如何建立 CI/CD、版本发布、回滚和数据库迁移机制。
12. 如何与 ARCH-009 的日志、指标、Trace 和告警体系衔接。

本文描述的是目标部署架构，不代表项目已经完成部署、容灾或生产环境验证。

# 2. 部署架构原则

## 2.1 核心原则

| 原则     | 设计要求                      |
| ------ | ------------------------- |
| 服务独立部署 | React、Java、Python 分别构建和发布 |
| 职责边界明确 | Java 管理治理，Python 执行 AI    |
| 数据库隔离  | 两个数据库使用独立账号               |
| 网络分区   | 公网入口与内部执行网络分离             |
| 最小权限   | 每个服务仅访问必需资源               |
| 环境隔离   | 开发、测试、预生产、生产分离            |
| 可重复部署  | 镜像和配置可追溯                  |
| 配置外置   | 不将生产秘密写入镜像或代码仓库           |
| 故障隔离   | 单一组件故障不应无条件扩散             |
| 可恢复    | 关键数据具有备份和恢复方案             |
| 可观测    | 部署组件接入 ARCH-009           |
| 渐进演进   | 初期模块化单体，按实际需求扩展           |

## 2.2 部署架构与业务架构的关系

业务架构定义：

- 谁负责业务管理。
- 谁负责 AI 执行。
- 谁拥有业务事实。
- 谁负责授权和计量。

部署架构定义：

- 服务运行在哪些节点。
- 服务如何通信。
- 服务如何扩容。
- 数据如何存储。
- 故障如何隔离。
- 如何恢复运行。

不能因为两个服务部署在同一台机器上，就认为它们可以共享数据库账号或直接访问对方的数据。

## 2.3 初期部署策略

初期不采用过度拆分的微服务架构。

建议：

- React：一个前端应用。
- Java：一个模块化单体。
- Python API：一个独立应用。
- Python Worker：独立进程。
- PostgreSQL：两个逻辑数据库。
- Redis：统一基础设施，逻辑隔离。
- MinIO：统一对象存储，Bucket 隔离。
- RocketMQ：独立消息基础设施。
- Nginx：统一公网入口。

Java 内部模块和 Python 内部模块不因为逻辑职责不同就立即拆成独立微服务。

# 3. 总体部署架构

## 3.1 逻辑部署拓扑

```
                           Internet
                              |
                              v
                     +----------------+
                     |  DNS / HTTPS   |
                     +----------------+
                              |
                              v
                     +----------------+
                     | Nginx / Ingress|
                     +----------------+
                              |
                  +-----------+-----------+
                  |                       |
                  v                       v
          React Static Files        Java Platform API
                                          |
                     +--------------------+-------------------+
                     |                    |                   |
                     v                    v                   v
                platform_db          Python AI API        Redis
                     |                    |
                     |                    v
                     |               ai_engine_db
                     |                    |
                     |                    v
                     |               Python Worker
                     |                    |
                     |          +---------+----------+
                     |          |         |          |
                     |          v         v          v
                     |        Model     MinIO       Redis
                     |       Provider
                     |
                     v
                 Java Outbox
                     |
                     v
                 RocketMQ
                     |
                     v
              Python Consumer
                     |
                     v
               Execution Event
                     |
                     v
                 RocketMQ
                     |
                     v
              Java Consumer
                     |
                     v
               platform_db

          Java / Python / Infrastructure
                       |
                       v
              Observability Platform
```

## 3.2 网络区域划分

建议划分以下网络区域：

| 网络区域               | 主要组件                     | 访问要求         |
| ------------------ | ------------------------ | ------------ |
| Public Zone        | DNS、Nginx、负载均衡           | 面向公网         |
| Application Zone   | Java API                 | 接受可信入口流量     |
| AI Execution Zone  | Python API、Python Worker | 仅内部访问        |
| Data Zone          | PostgreSQL、Redis         | 仅授权服务访问      |
| Messaging Zone     | RocketMQ                 | 仅授权生产者和消费者访问 |
| Object Zone        | MinIO                    | 仅授权服务访问      |
| Observability Zone | 日志、指标、Trace、告警           | 管理网络访问       |

网络隔离应通过安全组、防火墙、容器网络策略或 Kubernetes NetworkPolicy 等机制实现。

仅仅使用不同 Docker Network 名称，不能替代生产环境完整的网络安全策略。

## 3.3 公网入口规则

公网允许访问：

- React 静态资源。
- Java Public API。
- Java 代理的 SSE 或流式响应接口。
- 经 Java 授权的文件上传和下载入口。

公网禁止直接访问：

- Python 内部 API。
- Python Worker。
- PostgreSQL。
- Redis。
- RocketMQ 管理端口。
- MinIO 管理接口。
- 内部监控管理接口。

浏览器不得直接调用 Python 内部运行接口。

# 4. 应用服务部署

## 4.1 React 前端

部署形态：

```
React Source
    |
    v
Node Build
    |
    v
Static Assets
    |
    v
Nginx
    |
    v
Browser
```

部署要求：

1. 使用独立构建流程。
2. 输出静态资源。
3. 通过 Nginx 提供 HTTPS。
4. API 请求统一进入 Java Public API。
5. 不在前端环境变量中存储 Provider Secret。
6. 不在前端构建产物中写入内部服务凭据。
7. 生产环境支持静态资源版本化。
8. 前端版本需要能够追踪对应 Git Commit。

Vite 环境变量必须视为公开信息。

以下内容禁止进入前端：

- 模型 API Key。
- 数据库密码。
- MQ 账号密码。
- Python 内部服务 Token。
- Delegation 签名私钥。
- 对象存储长期访问密钥。

## 4.2 Java Platform API

Java 采用独立应用进程部署。

目标技术方向：

- Java 21。
- Spring Boot 3。
- Spring Security。
- MyBatis / MyBatis-Plus。
- 版本化 SQL Migration。
- Springdoc OpenAPI。

上述为目标技术基线，精确版本必须经过 M0.1 兼容性验证后锁定。

Java 服务负责：

- 身份认证。
- 租户和用户管理。
- RBAC / ACL。
- Provider / Model 配置。
- Prompt、Agent、Tool、Workflow 管理。
- Run 创建和控制。
- 授权及审批。
- Usage Ledger。
- 平台审计。
- Python 服务协调。
- 执行状态投影。
- 公共 API 和 SSE 代理。

Java 服务只能访问：

- `platform_db`。
- 授权的 Redis Namespace。
- 授权的 MinIO Bucket。
- 指定 RocketMQ Topic。
- Python 内部 API。
- 必要的外部依赖。

禁止 Java 使用 Python 数据库账号。

## 4.3 Python AI API

Python AI API 负责：

- 执行入口。
- 内部运行状态查询。
- 执行事件读取。
- Manifest 校验。
- 内部执行协调。
- 必要的内部授权与秘密租约请求。

目标技术方向：

- Python 3.12 或更高兼容版本。
- FastAPI。
- Pydantic。
- SQLAlchemy 2。
- Alembic。
- LangGraph。

Python API 不能直接暴露给浏览器。

所有受保护执行必须验证：

- Java 服务身份。
- Delegation。
- Tenant 绑定。
- User 绑定。
- Run 绑定。
- Audience。
- 过期时间。
- JTI。
- Manifest 绑定。
- 当前授权状态。

Java 授权服务不可用时，高风险执行必须 fail-closed。

## 4.4 Python Worker

Python Worker 必须与 Python API 独立部署。

职责：

- 消费执行命令。
- 执行 Agent。
- 执行 Workflow。
- 执行 Tool。
- 执行 RAG。
- 执行模型调用。
- 保存 Checkpoint。
- 产生执行事件。
- 产生 Raw Usage Fact。
- 处理取消和恢复。
- 管理执行 Lease 和 Fencing。

Worker 需要支持：

- 独立扩容。
- 优雅关闭。
- 消费暂停。
- 任务租约。
- 执行超时。
- 任务恢复。
- 失败隔离。
- 死信处理。
- 资源限制。

Worker 数量不能只根据 CPU 使用率决定，还应结合任务队列、模型响应时间、内存和外部 Provider 限流。

## 4.5 服务部署关系

| 服务                | 是否独立构建 | 是否独立部署 | 是否独立扩容  |
| ----------------- | ------ | ------ | ------- |
| React             | 是      | 是      | 是       |
| Java Platform API | 是      | 是      | 是       |
| Python AI API     | 是      | 是      | 是       |
| Python Worker     | 是      | 是      | 是       |
| PostgreSQL        | 独立基础设施 | 是      | 按数据库策略  |
| Redis             | 独立基础设施 | 是      | 按容量策略   |
| MinIO             | 独立基础设施 | 是      | 按存储策略   |
| RocketMQ          | 独立基础设施 | 是      | 按消息容量策略 |

# 5. 数据基础设施部署

## 5.1 PostgreSQL 双数据库

逻辑结构：

```
PostgreSQL Instance
    |
    +---- platform_db
    |       |
    |       +---- platform_app_role
    |       |
    |       +---- Java Platform Tables
    |
    +---- ai_engine_db
            |
            +---- ai_engine_app_role
            |
            +---- AI Engine Tables
            |
            +---- pgvector
```

> ⚠️ **账号命名与 `ADR-203` 对齐**：Java 应用运行身份为 **`platform_app_role`**（含迁移用 `platform_owner_role`、只读 `platform_readonly_role`），Python 应用运行身份为 **`ai_engine_app_role`**（含 `engine_owner_role`、`engine_readonly_role`）。用户稿用 `java_platform_user`/`python_engine_user` 与真源不符，本文 §5.1 已改。详见 §24。

初期可以部署在同一个 PostgreSQL 实例，但必须建立两个独立数据库和独立账号。

生产环境是否拆分为独立实例，应根据资源隔离、备份恢复、故障域和容量要求决定。

## 5.2 数据库权限

Java 账号（`platform_app_role`）：

- 只允许访问 `platform_db`。
- 不允许访问 `ai_engine_db`。
- 不允许使用 Python 账号。
- 不允许通过跨库连接读取 Python 内部表。

Python 账号（`ai_engine_app_role`）：

- 只允许访问 `ai_engine_db`。
- 不允许访问 `platform_db`。
- 不允许使用 Java 账号。
- 不允许通过共享凭据绕过隔离。

必须进行真实权限测试，不能仅凭配置文件中的数据库名称判断隔离成功。

## 5.3 数据库迁移

Java：

- 使用版本化 SQL Migration。
- 目标迁移工具需在 M0.1 兼容验证后锁定。
- 不允许生产环境自动执行未经审核的 DDL。
- 不允许应用启动时隐式创建正式业务表。

Python：

- 使用 Alembic。
- Migration 必须进入版本控制。
- 生产环境使用显式迁移流程。
- 禁止使用 `SQLAlchemy create_all()` 作为正式生产迁移机制。

两个数据库的迁移流程相互独立。

不得通过一个迁移工具同时管理两个服务的业务表。

## 5.4 PostgreSQL 高可用

后续生产部署可根据规模采用：

- 主从复制。
- 自动故障检测。
- 受控主从切换。
- 连接池。
- 备份与 WAL 归档。
- 恢复演练。

需要明确：

同一 PostgreSQL 实例中的两个数据库并不具备独立故障域。

如果实例故障，两个服务的数据都可能同时不可用。

## 5.5 Redis

Redis 用于：

- 限流。
- 可丢失缓存。
- 短期状态。
- 非权威性加速数据。
- 必要的分布式协调辅助能力。

Redis 不能成为以下数据的唯一真源：

- 用户身份。
- 权限。
- 账本余额。
- Run 终态。
- 审批结果。
- 关键执行事件。
- 可靠任务状态。

Java 和 Python 必须使用独立 Namespace、Key 前缀和访问账号。

Redis 故障时，应根据具体功能采用降级、限流或拒绝策略，不得把缓存中的旧权限当作高风险操作的有效授权。

## 5.6 MinIO / S3

对象存储用于：

- 用户上传文档。
- 原始文件。
- 解析产物。
- Chunk 相关文件。
- 导出文件。
- 必要的执行附件。

部署要求：

1. Bucket 按业务域隔离。
2. 租户对象路径包含可信租户标识。
3. 服务使用最小权限账号。
4. 下载采用短期授权。
5. 上传文件先进入隔离区。
6. 扫描通过后才允许进入正式处理流程。
7. 不允许公开暴露私有 Bucket。
8. 对象删除需要支持幂等。
9. 重要对象应纳入备份和恢复策略。

对象存储与数据库元数据必须通过业务标识关联，不能把对象路径当作访问授权凭证。

## 5.7 RocketMQ

RocketMQ 负责：

- Java → Python 执行命令。
- Python → Java 执行结果。
- Usage Fact。
- 删除 ACK。
- 索引生命周期事件。
- 其他可靠业务事件。

部署要求：

- Topic 按业务用途划分。
- Producer 和 Consumer 使用独立身份。
- 不同环境使用独立集群或严格隔离的命名空间。
- 消息必须具有稳定业务标识。
- 消费者必须实现幂等。
- 必须具备重试和死信处理。
- 必须监控消费延迟和积压。
- 必须支持必要的消息保留与故障排查。

MQ 不承担业务事实唯一存储职责。

消息投递不能被视为端到端 exactly-once。

# 6. 环境隔离设计

## 6.1 环境划分

建议建立四种环境：

| 环境          | 用途         | 数据要求        |
| ----------- | ---------- | ----------- |
| Development | 日常开发       | 使用模拟数据和测试凭据 |
| Test        | 自动化测试与集成验证 | 使用可重置测试数据   |
| Staging     | 预生产验证      | 尽可能接近生产配置   |
| Production  | 正式业务运行     | 真实数据和受控凭据   |

## 6.2 环境隔离矩阵

| 资源            | Development   | Test      | Staging    | Production |
| ------------- | ------------- | --------- | ---------- | ---------- |
| Java API      | 独立            | 独立        | 独立         | 独立         |
| Python API    | 独立            | 独立        | 独立         | 独立         |
| Python Worker | 独立            | 独立        | 独立         | 独立         |
| PostgreSQL    | 独立测试实例或隔离数据库  | 独立        | 独立         | 生产实例       |
| Redis         | 独立逻辑空间        | 独立        | 独立         | 生产空间       |
| MinIO         | 测试 Bucket     | 测试 Bucket | 预生产 Bucket | 生产 Bucket  |
| RocketMQ      | 测试 Topic      | 测试 Topic  | 预生产 Topic  | 生产 Topic   |
| Provider Key  | Mock / 测试 Key | 测试 Key    | 受控 Key     | 生产 Key     |
| Signing Key   | 测试密钥          | 测试密钥      | 预生产密钥      | 独立生产密钥     |
| 日志和 Trace     | 环境隔离          | 环境隔离      | 环境隔离       | 生产隔离       |

禁止：

- Development 访问 Production 数据库。
- Test 使用生产 Provider Key。
- Staging 直接消费 Production Topic。
- 生产数据库凭据进入 CI 日志。
- 将生产用户数据复制到开发环境而不脱敏。

## 6.3 配置隔离

每个环境必须独立配置：

- 数据库连接。
- Redis 连接。
- MinIO 凭据。
- RocketMQ 凭据。
- Java/Python 服务身份。
- Delegation 签名密钥或密钥引用。
- Provider 凭据。
- 日志级别。
- 资源限制。
- 回调地址。
- 域名与证书。

配置应由环境配置系统和秘密管理机制注入。

## 6.4 环境升级顺序

推荐发布顺序：

```
Development
     |
     v
Automated Tests
     |
     v
Test
     |
     v
Staging
     |
     v
Production
```

生产发布必须满足：

- 代码审核通过。
- 自动化测试通过。
- 数据迁移审核通过。
- 契约兼容性检查通过。
- 镜像扫描通过。
- 安全检查通过。
- 发布审批通过。
- 回滚方案明确。

# 7. 容器化与部署策略

## 7.1 Docker 镜像

React、Java、Python API 和 Python Worker 应分别构建镜像。

建议镜像命名：

```
enterprise-ai-frontend:<version>
enterprise-ai-java-platform:<version>
enterprise-ai-python-api:<version>
enterprise-ai-python-worker:<version>
```

镜像要求：

1. 固定基础镜像版本。
2. 尽量使用多阶段构建。
3. 不包含构建期无关工具。
4. 不包含生产密钥。
5. 使用非 root 用户运行。
6. 设置 CPU 和内存限制。
7. 暴露必要端口。
8. 提供健康检查。
9. 记录 Git Commit。
10. 记录镜像摘要。
11. 执行漏洞扫描。
12. 支持版本回滚。

## 7.2 Docker Compose 阶段

初期使用 Docker Compose 建立可重复的开发和测试部署。

建议目录：

```
deploy/
├── docker/
│   ├── frontend/
│   │   └── Dockerfile
│   ├── java-platform/
│   │   └── Dockerfile
│   ├── python-api/
│   │   └── Dockerfile
│   └── python-worker/
│       └── Dockerfile
│
├── compose/
│   ├── compose.infrastructure.yml
│   ├── compose.application.yml
│   ├── compose.observability.yml
│   └── compose.test.yml
│
├── nginx/
│   ├── nginx.conf
│   └── conf.d/
│
├── config/
│   ├── development/
│   ├── test/
│   └── staging/
│
└── scripts/
    ├── start.sh
    ├── stop.sh
    ├── health-check.sh
    └── backup.sh
```

此目录为建议目标结构，不表示当前仓库已经存在这些文件。

Compose 部署必须注意：

- 持久化 Volume。
- 独立网络。
- 健康检查。
- 启动依赖。
- 优雅关闭。
- 数据备份。
- 容器重建后数据保持。
- 密钥不写入镜像。
- 不把内部端口全部映射到公网。

Compose 适合初期开发、集成测试和有限规模部署，不等于自动获得生产级高可用。

## 7.3 Kubernetes 阶段

当以下条件成立时，再考虑 Kubernetes：

- 多节点部署成为必要。
- 服务需要自动扩缩容。
- Worker 数量明显增长。
- 故障恢复需要自动化。
- 发布需要滚动升级。
- 多环境管理复杂度显著提高。
- 团队具备 Kubernetes 运维能力。

目标资源类型：

| 服务            | Kubernetes 资源         |
| ------------- | --------------------- |
| React         | Deployment 或静态资源托管    |
| Java API      | Deployment + Service  |
| Python API    | Deployment + Service  |
| Python Worker | Deployment            |
| 定时任务          | CronJob               |
| 配置            | ConfigMap             |
| 密钥引用          | Secret / 外部 Secret 管理 |
| 网络隔离          | NetworkPolicy         |
| 自动扩容          | HPA / 自定义扩缩容          |

数据库、MQ、对象存储是否运行在 Kubernetes 内，应独立评估，不要求所有基础设施都必须容器化部署在同一集群中。

# 8. 服务健康检查与优雅关闭

## 8.1 健康检查分类

每个应用至少提供三类状态：

| 检查类型      | 含义           |
| --------- | ------------ |
| Liveness  | 进程是否仍然正常运行   |
| Readiness | 是否能够接收新请求或任务 |
| Startup   | 是否完成必要启动过程   |

健康检查不得返回：

- 数据库密码。
- Provider Key。
- 内部 Token。
- 完整配置。
- 用户隐私数据。

## 8.2 Java 关闭流程

Java 关闭时：

1. 停止接收新请求。
2. 完成允许完成的在途请求。
3. 停止接收新的业务消息。
4. 提交已经开始的数据库事务。
5. 释放资源。
6. 退出进程。

## 8.3 Python Worker 关闭流程

Python Worker 关闭时：

1. 停止拉取新任务。
2. 对正在执行的任务执行受控停止策略。
3. 按执行协议保存 Checkpoint。
4. 正确处理 Lease。
5. 未完成任务交由恢复机制处理。
6. 释放消息消费者。
7. 退出进程。

不得因为容器被停止，就把尚未确认的外部副作用标记为已取消。

## 8.4 健康检查与业务状态分离

Python API 健康，不代表模型 Provider 一定可用。

Java API 健康，不代表 Python AI Engine 一定可用。

需要区分：

- 进程健康。
- 服务就绪。
- 数据库可用。
- 消息系统可用。
- 外部 Provider 可用。
- AI 执行能力可用。

不能把所有下游依赖都放进 Liveness 检查，导致一个外部 Provider 故障引起应用不断重启。

# 9. 高可用与故障隔离

## 9.1 应用层高可用

生产环境建议：

- Java API 多实例。
- Python API 多实例。
- Python Worker 多实例。
- Nginx 或入口层具备故障切换能力。
- 关键服务配置合理的超时和连接池。
- Worker 支持 Lease 和 Fencing。

单实例部署仅作为初期开发或受限规模运行方案。

## 9.2 故障隔离矩阵

| 故障组件                | 影响           | 预期处理                  |
| ------------------- | ------------ | --------------------- |
| React               | 用户界面不可用      | 恢复静态资源或回滚前端           |
| Nginx               | 公网入口不可用      | 入口高可用和配置回滚            |
| Java API            | 平台业务 API 不可用 | 多实例切换                 |
| Python API          | 新执行入口受影响     | Java 保留管理能力，AI 请求明确降级 |
| Python Worker       | 执行处理暂停       | Lease 过期、恢复和重新调度      |
| PostgreSQL Platform | 平台管理不可用      | 数据库恢复                 |
| PostgreSQL Engine   | AI 执行状态不可用   | Engine 数据库恢复          |
| Redis               | 缓存和限流能力降级    | 限流保护及缓存重建             |
| MinIO               | 文件处理受影响      | 对象存储恢复                |
| RocketMQ            | 命令和事件传递延迟    | Outbox 积压、恢复后补投       |
| Provider            | 模型能力受影响      | 有限降级、重试或失败            |
| Observability       | 诊断能力下降       | 业务事实继续可靠保存            |

## 9.3 Java 故障

Java 不可用时：

- React 公共 API 无法正常工作。
- Python 不得自行接管平台身份认证。
- 已经运行的 Python 执行可按既定授权和有效租约策略处理。
- 需要重新授权的高风险操作不得绕过 Java。
- Java 恢复后通过事件和状态核验恢复投影。

## 9.4 Python 故障

Python 不可用时：

- Java 用户管理仍可用。
- Java 配置管理仍可用。
- Java 审计查询仍可用。
- 新 AI 执行可以排队或明确拒绝。
- 已接收任务根据持久化执行事实恢复。
- 不允许 Java 伪造 Python 执行终态。

## 9.5 MQ 故障

MQ 不可用时：

- 两端本地事务仍然可以提交可靠 Outbox。
- Relay 保留待发送记录。
- Outbox 积压必须告警。
- MQ 恢复后继续投递。
- Consumer 继续执行幂等处理。
- 需要对账的事件通过业务事实源核验。

不得因 MQ 故障而改成跨库直接写入。

## 9.6 外部 Provider 故障

Provider 不可用时：

- 按模型路由策略选择允许的备用模型。
- 备用模型必须满足租户、能力、数据驻留和成本策略。
- 不得绕过 Java 发布的模型路由策略。
- 不得无限重试。
- 已发出但结果不确定的请求必须保留 UNKNOWN 状态。
- 不得盲目重复执行可能产生费用或副作用的请求。

# 10. 备份与恢复架构

## 10.1 备份范围

必须覆盖：

| 数据资产                         | 备份要求        |
| ---------------------------- | ----------- |
| platform_db                  | 必须          |
| ai_engine_db                 | 必须          |
| PostgreSQL WAL               | 根据 RPO 策略   |
| MinIO 对象                     | 必须          |
| RocketMQ 必要消息数据              | 根据消息保留和恢复策略 |
| Java 配置及版本                   | 必须          |
| Python Manifest              | 必须          |
| Checkpoint                   | 必须          |
| Prompt / Agent / Workflow 定义 | 必须          |
| 密钥引用和密钥管理元数据                 | 必须          |
| 部署配置                         | 必须          |
| 数据库 Migration                | 必须          |
| 镜像版本和摘要                      | 必须          |

不能只备份数据库，而忽略对象存储、密钥引用和执行恢复所需的版本信息。

## 10.2 PostgreSQL 备份

建议采用：

- 定期全量备份。
- 增量备份或 WAL 归档。
- 异地备份。
- 备份加密。
- 备份完整性检查。
- 定期恢复演练。

具体备份方式需结合 PostgreSQL 部署形态确定。

## 10.3 对象存储备份

MinIO/S3 需要考虑：

- Bucket 数据备份。
- 对象版本。
- 删除标记。
- 生命周期规则。
- 跨区域复制（如有要求）。
- 恢复后对象元数据核验。

对象存储恢复必须与数据库元数据进行一致性核对。

## 10.4 Checkpoint 恢复

Python Checkpoint 必须关联：

- run_id。
- execution_id。
- manifest_hash。
- AgentVersion。
- WorkflowVersion。
- 当前执行节点。
- Lease / Fencing 信息。
- 资源预算。
- 恢复所需的非秘密上下文。

禁止把永久 Provider Key 写入 Checkpoint。

恢复时必须重新验证：

- 当前租户状态。
- 用户授权。
- 资源 ACL。
- Tool 是否仍然允许使用。
- 当前审批是否有效。
- Manifest 与版本是否匹配。

配置版本冻结不代表授权永久有效。

## 10.5 备份恢复顺序

建议恢复顺序：

```
1. 恢复密钥管理能力
          |
          v
2. 恢复 PostgreSQL
          |
          v
3. 恢复对象存储
          |
          v
4. 恢复 MQ / Redis
          |
          v
5. 恢复 Java Platform
          |
          v
6. 恢复 Python AI Engine
          |
          v
7. 校验 Manifest / Checkpoint
          |
          v
8. 校验 ACL / Generation
          |
          v
9. 校验 Outbox / Inbox / Usage
          |
          v
10. 逐步开放业务流量
```

实际恢复顺序应依据故障类型和数据依赖调整。

在权限、数据版本和执行状态没有核验前，不得直接开放全部 Worker。

# 11. RPO / RTO 设计

## 11.1 定义

RPO：允许的数据恢复点目标。

RTO：允许的业务恢复时间目标。

两者需要按数据类别和业务等级分别确定。

## 11.2 初始目标建议

以下为待评审的初始候选值，不是生产 SLA 承诺。

| 数据或服务              | RPO 候选         | RTO 候选  |
| ------------------ | -------------- | ------- |
| Java Platform 核心数据 | ≤ 5 分钟         | ≤ 1 小时  |
| Python 执行事实        | ≤ 5 分钟         | ≤ 1 小时  |
| Python Checkpoint  | ≤ 5 分钟         | ≤ 1 小时  |
| Usage Fact         | ≤ 5 分钟         | ≤ 1 小时  |
| Usage Ledger       | ≤ 5 分钟         | ≤ 1 小时  |
| 对象存储               | ≤ 15 分钟        | ≤ 4 小时  |
| Redis 缓存           | 可重建            | ≤ 30 分钟 |
| Trace / 普通日志       | 允许短期缺失，具体按保留策略 | ≤ 4 小时  |

正式目标必须根据：

- 数据重要程度。
- 备份频率。
- WAL 归档能力。
- 存储成本。
- 业务合同。
- 可接受停机时间。
- 恢复演练结果。

进行评审。

## 11.3 业务恢复优先级

建议：

1. 身份认证与授权。
2. Java 核心管理能力。
3. 数据库及关键业务数据。
4. 执行状态和 Checkpoint。
5. 消息传递与任务恢复。
6. Usage 与账本对账。
7. 文档和索引能力。
8. 观测及分析能力。
9. 非核心报表与离线任务。

索引可以根据原始文档和版本元数据重建，但不能把“向量可重建”理解为原始文档和执行事实可以不备份。

# 12. 灾难恢复场景

## 12.1 PostgreSQL 主库故障

处理流程：

1. 确认数据库不可用范围。
2. 暂停依赖数据库的受保护写入。
3. 根据复制状态决定故障切换或备份恢复。
4. 校验数据库一致性。
5. 校验 Migration 版本。
6. 校验关键业务表。
7. 恢复应用连接。
8. 检查 Outbox / Inbox。
9. 检查 Run 与 Usage。
10. 通过恢复检查后开放流量。

## 12.2 Worker 节点故障

处理流程：

1. Worker 停止心跳。
2. Lease 过期。
3. 新 Worker 获取执行租约。
4. Fencing 阻止旧 Worker 提交过期状态。
5. 根据 Checkpoint 恢复。
6. 对外部副作用进行结果核验。
7. 不确定结果保持 UNKNOWN。
8. 记录恢复事件。

## 12.3 MQ 故障

处理流程：

1. 监控发现消息积压。
2. 保留本地 Outbox。
3. 暂停不必要的重复重试。
4. 恢复 MQ 服务。
5. 恢复 Relay 投递。
6. Consumer 幂等消费。
7. 核对事件投影。
8. 核对 Usage Ledger。

## 12.4 MinIO 故障

处理流程：

1. 阻止新的文件处理任务。
2. 保留原始文档元数据。
3. 恢复对象存储。
4. 校验对象版本和完整性。
5. 恢复文档解析任务。
6. 检查 Chunk 和 Generation。
7. 确认检索授权过滤仍然有效。

## 12.5 整体区域故障

如需要跨区域容灾，必须进一步设计：

- 异地 PostgreSQL 备份或复制。
- 异地对象存储复制。
- 密钥恢复能力。
- DNS 和入口切换。
- MQ 恢复策略。
- 服务镜像与配置同步。
- 数据一致性核验。
- 区域切换后的执行状态核验。

跨区域双活不是本阶段默认要求。

是否建设异地热备或双活，需要根据业务规模和 RTO/RPO 评审后决定。

# 13. CI/CD 与发布架构

## 13.1 独立流水线

必须建立四条主要流水线：

| 流水线                    | 主要职责                    |
| ---------------------- | ----------------------- |
| React Pipeline         | 前端测试、构建、镜像或静态资源发布       |
| Java Pipeline          | 编译、测试、架构检查、Migration 验证 |
| Python API Pipeline    | 静态检查、类型检查、单测、集成测试       |
| Python Worker Pipeline | 静态检查、执行测试、消息与恢复测试       |

另外建立共享契约检查流程。

## 13.2 质量门禁

Java：

- Maven 编译。
- JUnit。
- ArchUnit。
- Migration Integration Test。
- API Contract Test。
- 数据库权限测试。

Python：

- Ruff。
- Mypy。
- Pytest。
- Alembic Migration Test。
- PostgreSQL / pgvector Integration Test。
- Worker Lease / Fencing Test。
- Execution Recovery Test。

React：

- TypeScript Typecheck。
- ESLint。
- Vitest。
- Build。
- Playwright。

跨服务：

- OpenAPI 契约检查。
- Event Schema 检查。
- 双端兼容性检查。
- Delegation 验证。
- Outbox / Inbox 幂等。
- Usage 对账。
- 敏感信息扫描。
- 文档一致性检查。

外部基础设施没有就绪时，应标记 BLOCKED，而不是跳过后整体 PASS。

## 13.3 发布版本

每次发布至少记录：

- Git Commit。
- 应用版本。
- 镜像摘要。
- 依赖锁文件。
- 数据库 Migration 版本。
- API 契约版本。
- Event Schema 版本。
- 配置版本。
- 发布时间。
- 发布执行人。
- 审批记录。
- 回滚版本。

## 13.4 发布顺序

推荐：

```
1. 共享契约兼容检查
          |
          v
2. 数据库向前兼容 Migration
          |
          v
3. Python / Java 后端部署
          |
          v
4. 消息消费者和 Worker 验证
          |
          v
5. React 前端发布
          |
          v
6. 健康检查
          |
          v
7. 灰度验证
          |
          v
8. 全量发布
```

具体顺序应根据接口和事件兼容策略调整。

## 13.5 数据库回滚

数据库迁移不能简单依赖应用镜像回滚。

必须优先采用向前兼容的迁移策略：

- Expand：增加兼容字段或结构。
- Migrate：迁移历史数据。
- Contract：在确认旧版本不再依赖后删除旧结构。

破坏性 Migration 必须经过独立评审和备份确认。

应用回滚不能自动恢复已产生的业务副作用。

# 14. 发布与回滚策略

## 14.1 发布方式

初期可以采用：

- 停机发布。
- 滚动发布。
- 小流量灰度。

后续根据部署能力引入：

- 蓝绿发布。
- Canary 发布。
- 自动回滚。

## 14.2 灰度检查

至少检查：

- Java API 错误率。
- Python API 错误率。
- Worker 消费延迟。
- Run 成功率。
- Tool UNKNOWN 数量。
- Model Provider 错误率。
- Outbox 积压。
- Usage 入账延迟。
- 数据库连接数。
- 内存和 CPU。

灰度期间出现严重异常时，应停止扩大流量。

## 14.3 回滚边界

必须区分：

- 前端静态资源回滚。
- Java 应用回滚。
- Python 应用回滚。
- Worker 版本回滚。
- 数据库 Migration 处理。
- Event Schema 兼容处理。
- 已发生业务副作用的补偿处理。

不允许简单地把所有组件回滚到旧版本而忽略消息格式和数据库兼容性。

# 15. 生产运维体系

## 15.1 运维职责

| 领域     | 运维内容                       |
| ------ | -------------------------- |
| 应用运维   | 服务部署、扩容、重启、版本管理            |
| 数据库运维  | 备份、恢复、慢查询、容量               |
| 消息运维   | Topic、消费延迟、积压、死信           |
| 对象存储运维 | 容量、备份、权限、生命周期              |
| 安全运维   | 密钥轮换、证书更新、访问审计             |
| AI 运维  | Provider 健康、模型限流、Worker 容量 |
| 观测运维   | 日志、指标、Trace、告警             |
| 发布运维   | CI/CD、灰度、回滚                |
| 灾备运维   | RPO/RTO、恢复演练               |

## 15.2 日常检查

每日：

- 核心服务健康。
- API 错误率。
- Worker 队列。
- MQ 积压。
- Outbox 积压。
- 数据库连接数。
- 磁盘容量。
- Provider 错误率。
- UNKNOWN 执行数量。
- Usage 未入账数量。
- 删除任务积压。

每周：

- 备份任务检查。
- 慢查询分析。
- 容量趋势分析。
- 失败任务分析。
- 死信队列分析。
- 密钥和证书有效期检查。
- 告警规则有效性检查。

每月：

- 备份恢复抽测。
- 权限复核。
- 生产访问审计。
- 成本分析。
- 容量规划。
- 版本和依赖漏洞检查。
- 容灾演练计划复核。

## 15.3 运维操作审计

以下操作必须记录审计：

- 生产部署。
- 应用回滚。
- 数据库恢复。
- 数据导出。
- 权限变更。
- 密钥轮换。
- Provider 配置修改。
- Worker 人工恢复。
- 死信消息重放。
- Usage 人工调整。
- 数据删除与恢复。

生产人工操作必须具备操作者、时间、原因和执行结果。

# 16. 安全部署要求

## 16.1 网络安全

- 公网只暴露必要入口。
- Python 内部 API 不对公网开放。
- 数据库端口不暴露公网。
- MQ 管理接口限制访问。
- MinIO 管理端口限制访问。
- 内部服务使用认证。
- 服务间通信采用 TLS 或受控的安全网络。
- 生产管理面与业务面尽可能隔离。

## 16.2 身份与密钥

必须分别管理：

- Java 数据库账号。
- Python 数据库账号。
- Redis 账号。
- MinIO 账号。
- MQ Producer 身份。
- MQ Consumer 身份。
- Java → Python 服务身份。
- Delegation 签名密钥。
- Provider Key。
- TLS 证书。

密钥轮换必须考虑：

- 新旧密钥过渡。
- 密钥版本。
- 在途任务。
- 已签发 Delegation 的有效期。
- 旧密钥撤销。
- 失败恢复。

## 16.3 容器安全

- 非 root 用户运行。
- 限制容器权限。
- 禁止不必要的特权模式。
- 使用只读文件系统（可行时）。
- 限制 CPU 和内存。
- 限制网络出口。
- 扫描镜像漏洞。
- 固定基础镜像版本。
- 不在镜像层保存秘密。

## 16.4 Python Worker 特殊安全

由于 Worker 执行 Agent、Tool、MCP 和外部调用，必须额外考虑：

- 网络出口白名单。
- SSRF 防护。
- 文件系统隔离。
- 临时目录隔离。
- 代码执行沙箱。
- 执行超时。
- 内存限制。
- 子进程限制。
- 工具权限范围。
- 租户资源配额。

生产 Worker 不应因为与 API 运行在同一容器网络，就获得所有内部服务的访问权限。

# 17. 容量规划与扩缩容

## 17.1 扩容原则

不同组件应依据不同指标扩容。

| 组件            | 主要扩容依据          |
| ------------- | --------------- |
| React 静态资源    | 流量、带宽           |
| Java API      | QPS、P95、CPU、连接池 |
| Python API    | 请求量、P95、CPU、内存  |
| Python Worker | 队列长度、任务等待时间、并发  |
| PostgreSQL    | CPU、IOPS、连接数、存储 |
| Redis         | 内存、命中率、延迟       |
| MinIO         | 存储容量、IO、吞吐      |
| RocketMQ      | 消息吞吐、积压、磁盘      |

## 17.2 Worker 扩容

Worker 扩容必须考虑：

- Provider 并发限制。
- 租户并发配额。
- 模型费用预算。
- 内存消耗。
- 单任务执行时长。
- 数据库连接池。
- 消息队列消费能力。

不能简单地将 Worker 数量无限提高。

## 17.3 资源隔离

不同任务类型可采用独立 Worker Pool：

- 普通 Agent 执行。
- 高资源模型执行。
- 文档解析。
- Embedding。
- 索引构建。
- Evaluation。
- 高风险 Tool。

是否独立部署成不同 Worker 组，应以资源竞争和安全隔离需求为依据。

# 18. 与 ARCH-009 的观测体系衔接

所有部署组件必须接入 ARCH-009。

## 18.1 监控范围

至少覆盖：

- 应用健康。
- 容器健康。
- 数据库健康。
- Redis 健康。
- MQ 健康。
- MinIO 健康。
- Java API。
- Python API。
- Python Worker。
- Provider 调用。
- Outbox / Inbox。
- Usage Ledger。
- Checkpoint 恢复。
- 数据备份和恢复任务。

## 18.2 告警要求

重点告警：

- 服务不可用。
- 数据库连接耗尽。
- 数据库磁盘空间不足。
- Redis 内存不足。
- MQ 消息积压。
- Outbox 长期未发送。
- Inbox 消费失败。
- Worker Lease 大量过期。
- Run UNKNOWN 数量异常增长。
- Usage 未入账。
- 备份失败。
- 证书即将过期。
- 对象存储容量不足。
- 恢复演练失败。

## 18.3 关联要求

运维人员必须能够通过：

- 服务版本。
- Git Commit。
- Trace ID。
- Run ID。
- Execution ID。
- Message ID。
- Usage Fact ID。

定位故障发生时的服务版本和执行上下文。

Trace 不能代替业务审计，日志不能代替执行事实。

# 19. 部署验收标准

| 编号      | 验收项           | 验收条件                          |
| ------- | ------------- | ----------------------------- |
| DEP-001 | 前端部署          | React 可以独立构建和部署               |
| DEP-002 | Java 部署       | Java API 独立构建和部署              |
| DEP-003 | Python API 部署 | Python API 独立构建和部署            |
| DEP-004 | Worker 部署     | Python Worker 独立运行和扩容         |
| DEP-005 | 公网入口          | 公网 API 仅进入 Java               |
| DEP-006 | Python 隔离     | 浏览器不能直接访问 Python 内部 API       |
| DEP-007 | 双数据库          | 存在 platform_db 与 ai_engine_db |
| DEP-008 | 数据库权限         | Java/Python 跨库访问被拒绝           |
| DEP-009 | Migration     | 两端独立迁移且可追溯                    |
| DEP-010 | Redis 隔离      | Java/Python Namespace 和账号隔离   |
| DEP-011 | MinIO 隔离      | Bucket 和访问权限受控                |
| DEP-012 | MQ 隔离         | Topic 和服务身份受控                 |
| DEP-013 | 环境隔离          | 四种环境不共享生产秘密                   |
| DEP-014 | 镜像安全          | 镜像无生产秘密                       |
| DEP-015 | 健康检查          | Liveness/Readiness/Startup 正确 |
| DEP-016 | 优雅关闭          | Worker 不丢失已持久化执行事实            |
| DEP-017 | Outbox 恢复     | MQ 故障后支持补投                    |
| DEP-018 | 幂等消费          | 重复消息不产生重复业务结果                 |
| DEP-019 | 数据备份          | 两个数据库和对象数据具备备份                |
| DEP-020 | 数据恢复          | 完成数据库与对象恢复测试                  |
| DEP-021 | Checkpoint 恢复 | 能够恢复合法执行状态                    |
| DEP-022 | UNKNOWN       | 外部副作用未知时不盲目重试                 |
| DEP-023 | 发布回滚          | 应用支持版本回滚                      |
| DEP-024 | Migration 兼容  | 发布回滚不破坏数据库兼容性                 |
| DEP-025 | 容灾目标          | RPO/RTO 经过评审和演练               |
| DEP-026 | 观测接入          | 所有关键服务接入观测体系                  |
| DEP-027 | 告警            | 关键基础设施故障可以告警                  |
| DEP-028 | 运维审计          | 生产敏感操作有审计记录                   |
| DEP-029 | 容量控制          | Worker 和应用资源受限                |
| DEP-030 | 网络安全          | 内部服务和数据服务不暴露公网                |

# 20. 待决策事项

以下决策尚未冻结。

| 决策编号        | 决策主题          | 待确定内容                      |
| ----------- | ------------- | -------------------------- |
| DEP-DEC-001 | PostgreSQL 部署 | 初期单实例还是分离实例                |
| DEP-DEC-002 | PostgreSQL HA | 主从及故障切换方案                  |
| DEP-DEC-003 | Redis 部署      | 单实例、哨兵或集群                  |
| DEP-DEC-004 | RocketMQ 部署   | Broker 高可用拓扑               |
| DEP-DEC-005 | MinIO 部署      | 单节点、分布式或托管 S3              |
| DEP-DEC-006 | 容器编排          | Compose 到 Kubernetes 的迁移条件 |
| DEP-DEC-007 | 密钥管理          | 外部 Secret Manager 方案       |
| DEP-DEC-008 | TLS           | 内部服务证书和轮换机制                |
| DEP-DEC-009 | 备份策略          | 全量、增量和 WAL 归档参数            |
| DEP-DEC-010 | RPO/RTO       | 正式目标值                      |
| DEP-DEC-011 | 异地容灾          | 是否建设异地备份或热备                |
| DEP-DEC-012 | 发布方式          | 灰度、蓝绿和自动回滚                 |
| DEP-DEC-013 | Worker Pool   | 是否按任务类型拆分                  |
| DEP-DEC-014 | 资源配额          | CPU、内存和并发默认值               |
| DEP-DEC-015 | 镜像仓库          | 镜像存储和签名方案                  |
| DEP-DEC-016 | CI/CD         | 流水线与部署平台                   |
| DEP-DEC-017 | 监控部署          | 观测组件的实际部署拓扑                |
| DEP-DEC-018 | 生产网络          | VPC、子网和安全组设计               |

# 21. 下游文档依赖

ARCH-010 将约束以下文档：

| 下游文档     | 需要承接的内容                    |
| -------- | -------------------------- |
| 部署实施文档   | Compose、Dockerfile、网络、环境配置 |
| CI/CD 设计 | 构建、测试、发布、回滚                |
| DB 详细设计  | 备份、Migration、恢复            |
| 运维手册     | 健康检查、告警、故障处置               |
| 安全实施文档   | Secret、TLS、网络隔离            |
| 测试验收文档   | 故障注入、恢复、权限隔离               |
| 灾备方案     | RPO、RTO、恢复演练               |
| 容量规划     | Worker、数据库、MQ、对象存储资源       |

## 21.1 下游不得违反的约束

1. React 不得直接访问 Python 内部 API。
2. Java 与 Python 必须独立部署。
3. Java 只能访问 `platform_db`。
4. Python 只能访问 `ai_engine_db`。
5. 两端数据库账号必须独立。
6. Redis、MinIO、RocketMQ 必须有独立访问权限。
7. 开发和测试环境不得使用生产秘密。
8. Worker 必须支持 Lease 和 Fencing。
9. MQ 采用至少一次投递和幂等消费。
10. UNKNOWN 不得自动映射为 FAILED。
11. 数据库回滚不能忽略已产生的业务副作用。
12. 备份恢复必须核验 Manifest、Checkpoint、ACL、Generation 和 Usage。
13. 观测系统故障不得破坏关键业务事实。
14. 生产操作必须有权限控制和审计记录。

# 22. 实施阶段建议

## M0.1：工程和部署基础

- 锁定 Java、Python、React 版本基线。
- 建立独立构建流程。
- 建立 Dockerfile。
- 建立开发环境 Compose。
- 建立 PostgreSQL 双数据库。
- 建立独立账号和跨库拒绝测试。
- 建立环境配置管理。
- 建立基础健康检查。

## M1：核心服务运行

- Java Platform API 部署。
- Python AI API 部署。
- Python Worker 部署。
- Java 与 Python 内部认证。
- Delegation。
- Redis Namespace 隔离。
- MinIO Bucket 隔离。

## M2：可靠消息与执行

- RocketMQ 接入。
- Java Outbox。
- Python Inbox。
- Python Outbox。
- Java Inbox。
- Run 状态投影。
- Worker Lease 和 Fencing。
- Checkpoint 恢复。

## M3：生产观测

- OpenTelemetry 等观测标准接入。
- Java / Python Trace。
- Metrics。
- 结构化日志。
- 告警。
- 审计查询。
- Usage 对账。

## M4：生产可靠性

- 数据库备份。
- 对象存储备份。
- 恢复演练。
- 故障注入。
- Worker 宕机恢复。
- MQ 故障恢复。
- 灰度发布。
- 回滚演练。

## M5：规模化部署

- 评估 Kubernetes。
- Worker 自动扩缩容。
- 多节点高可用。
- 数据库高可用。
- 异地备份。
- 容量规划。
- 正式 RPO/RTO 验收。

上述阶段是实施建议，不代表项目当前已经完成相应阶段。

# 23. 结论

ARCH-010 确立了企业级 AI Agent / RAG 平台的目标部署和运维架构。

核心部署边界：

- React：用户交互和管理工作台。
- Nginx：公网 HTTPS 入口。
- Java Platform：唯一公共业务 API 和治理中心。
- Python AI API：内部 AI 执行入口。
- Python Worker：异步 AI 执行。
- `platform_db`：Java 平台业务数据。
- `ai_engine_db`：Python AI 执行数据。
- Redis：受控缓存与辅助协调。
- MinIO：私有对象存储。
- RocketMQ：双向可靠消息传递。
- Observability：统一运行观测。

核心运维原则：

**服务独立部署、数据独立管理、权限严格隔离、消息可靠传递、执行状态可恢复、发布过程可追溯、故障处理可验证。**

本文件为 V1.0-DRAFT。具体镜像版本、部署节点、生产资源规格、RPO/RTO 和高可用拓扑必须经过兼容性验证、容量评估和恢复演练后冻结。

---

# 24. 与既有真源的冲突修正记录

## 24.1 数据库账号命名（`java_platform_user`/`python_engine_user` → `platform_app_role`/`ai_engine_app_role`）

| 项目 | 用户稿 | 真源 |
|---|---|---|
| Java 数据库应用身份 | `java_platform_user` | **`platform_app_role`**（`ADR-203` §5.1） |
| Python 数据库应用身份 | `python_engine_user` | **`ai_engine_app_role`**（`ADR-203` §5.1） |

**后果**：若按用户稿命名，`ADR-203` 中所有 `GRANT`/`REVOKE CONNECT`、迁移身份（`platform_owner_role`/`engine_owner_role`）、只读身份（`platform_readonly_role`/`engine_readonly_role`）及运维脚本全部失效。此为 `ARCH-007` 已登记过的同类问题（`DEP-ARCH-025`）。✅ §5.1/§5.2 已按真源改名，并保留 `owner/readonly` 角色分层说明。

---

# 25. 修订历史

| 版本 | 日期 | 内容 | 状态 |
|---|---|---|---|
| **V1.0-DRAFT** | 2026-12-14 | 建立部署/环境隔离/容灾/运维架构；三进程部署；七类网络分区；四种环境隔离；Compose→K8s 分阶段；健康检查与优雅关闭；12 项故障隔离矩阵；备份恢复；RPO/RTO；DR 场景；四条 CI/CD 流水线；30 项验收（DEP-001~030）；18 项待决（DEP-DEC-001~018）；**登记 ARCH 编号第四轮偏离（`DEP-ARCH-035`）并修正数据库角色命名** | **DRAFT** |

---

**文档状态：V1.0-DRAFT。本文档定义的是目标部署架构，不代表项目已经完成部署、容灾或生产环境验证。具体镜像版本、生产资源规格、RPO/RTO 与高可用拓扑必须经兼容性验证、容量评估和恢复演练后冻结。**
