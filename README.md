# 企业级 AI Agent / RAG 平台

**PRD V2.0 双后端架构版（V2.0-DUAL，2026-12-10）**

Java是平台业务管理与治理中心；Python是AI能力执行中心；React提供管理/开发工作台与私有对话。保留模型、Prompt、KB/RAG、Agent/Tool、Workflow、Memory、MCP、评估、成本、安全、审计与可观测性领域。

不是电商系统，也不是全Python唯一后端。两个服务独立构建/部署，不跨服务直接读写内部表，不重复实现一套配置/权限/执行。

## 当前真实状态

- 本轮完成**文档架构升级**，没有生成Java后端、修改Python/React代码、安装依赖或启动服务。
- 当前代码仍以 `python-ai/` 与 `frontend/` 原型为主；`backend-java/`（17 模块 + ArchUnit 门禁，2026-12-18）已落地业务实现：`platform-security` 登录/JWT/`/auth/login`/`/auth/me`/`/auth/refresh`（Refresh Token 轮换）+ **Delegation 签发与校验（ES256）** + **内部授权检查** + **资源 ACL 管理** + **角色/用户管理 API**、`platform-tenant` `/tenants`、`platform-tool` **审批决策/审批创建/审批策略/一次性 CAS 消费**、`platform-task` **冻结 Manifest**/**runtime-events**、`platform-model` **秘密租约（AES-256-GCM 信封）**、`platform-audit` `ai_audit_log`、服务身份断言过滤器；种子权限目录补齐 AUTH-SPEC §15 的 agent/tool/workflow 26 条（101→127）。其余业务模块仍为分层空包。前端已接入 Java 网关（auth store + 登录页 + 租户页，`API_BASE=/api/v1`），五个原型页过渡仍走 Python 8090（`/api/v1/ai`）。
- Python有模型网关接口、内存Prompt/RAG/Memory、手写Agent循环、基础Workflow、SQLAlchemy模型/Alembic环境；没有正式迁移、真实Provider、pgvector、持久Worker或实际LangGraph图。
- 前端当前单SPA五页：对话、RAG、Prompt、Tool、Monitoring；不是已完成双工作区/三复杂工作台。
- 历史73项Python/16项前端测试只证明原型部分行为，本轮未重跑业务门禁；旧Java/电商测试不能用于此架构。
- 失效脚本、后置ACL/假审批等缺口见 [现状与迁移](docs/02-系统架构/现状与迁移.md)。未修前不用于真实企业数据/高风险操作。

## 唯一职责

| Java Platform | Python AI Engine | React |
|---|---|---|
| 用户/tenant/RBAC/ACL、Provider/Key/Prompt/KB/Agent/Tool/Workflow配置与版本、会话元数据、Task入口、计费/审批/审计/报表 | ModelGateway/Prompt渲染、文档/Embedding/检索/Rerank/RAG、LangGraph Agent/Tool/Workflow、执行/检查点、上下文/Memory、Evaluation与usage事实 | 配置/编辑/调试、ReactFlow/Monaco/引用与轨迹、Java公网API、SSE观察 |

配置冻结不等于权限冻结；Java终端用户授权与Python执行权限双检查。Python报告实际终态，Java保存可对账投影；秘密短租约、审批绑定参数hash一次消费、ANN前ACL过滤、外部UNKNOWN不盲重放。

## 文档索引

| 主题 | 文档真源 |
|---|---|
| 治理 | [文档索引](docs/00-项目治理/文档索引.md) / [术语表](docs/00-项目治理/术语表.md) / [文档状态与变更规范](docs/00-项目治理/文档状态与变更规范.md) / [需求追踪矩阵](docs/00-项目治理/需求追踪矩阵.md) / [V3.0审计清单](docs/00-项目治理/全量文档审计与重构清单.md) |
| 产品 | [完整PRD V2.0](docs/01-产品需求/PRD.md) |
| 总体 | [总体架构 ARCH-001](docs/02-系统架构/总体架构.md) / [职责](docs/02-系统架构/Java-Python职责边界.md) / [模块](docs/02-系统架构/模块划分.md) |
| 决策/状态 | [ADR 索引与摘要](docs/02-系统架构/架构决策记录.md) / [ADR-201 职责边界](docs/02-系统架构/ADR/ADR-201-Java-Platform与Python-AI-Engine权威职责边界.md) / [ADR-202 三进程部署](docs/02-系统架构/ADR/ADR-202-双后端模块化单体与三进程部署架构.md) / [ADR-203 双库隔离](docs/02-系统架构/ADR/ADR-203-PostgreSQL双数据库与pgvector数据隔离设计.md) / [ADR-206 mTLS与Delegation](docs/02-系统架构/ADR/ADR-206-mTLS服务身份与短期Delegation授权上下文设计.md) / [ADR-207 审批状态机](docs/02-系统架构/ADR/ADR-207-Approval审批状态机与一次性消费设计.md) / [ADR-208 可靠投递](docs/02-系统架构/ADR/ADR-208-PlatformTask与Outbox可靠消息投递设计.md) / [技术选型](docs/02-系统架构/技术选型.md) / [版本边界](docs/02-系统架构/版本基线.md) / [现状与迁移](docs/02-系统架构/现状与迁移.md) |
| Java | [平台管理与治理架构](docs/04-Java后端架构/ARCH-002-Java-Platform详细架构.md) |
| Python | [执行架构](docs/05-Python-AI架构/ARCH-003-Python-AI-Engine详细架构.md) / [模型与Prompt](docs/05-Python-AI架构/模型网关与Prompt设计.md) / [文档RAG](docs/05-Python-AI架构/RAG与文档处理设计.md) |
| 执行 | [Agent/Tool/Memory](docs/05-Python-AI架构/Agent工具与记忆设计.md) / [Workflow/Task](docs/05-Python-AI架构/Workflow与异步任务设计.md) |
| 前端 | [工作区与复杂工作台](docs/03-前端架构/ARCH-004-React前端应用架构.md) |
| 数据 | [数据字典](docs/06-数据库设计/数据字典.md) / [双库ER](docs/06-数据库设计/ER图.md) |
| 契约/流程 | [API/SSE/事件](docs/07-接口与事件契约/API契约.md) / [平台流程](docs/08-业务流程与状态机/核心业务流程.md) |
| 治理/验收 | [安全](docs/09-安全设计/安全设计.md) / [评估计费](docs/10-测试与验收/评估与治理设计.md) / [验收矩阵](docs/10-测试与验收/测试验收矩阵.md) |
| 开发/部署 | [迁移任务卡](docs/13-项目实施计划/开发任务清单.md) / [部署](docs/11-部署运维/部署架构.md) / [双语言执行规范](docs/12-AI-Agent开发规范/AI-Agent开发规范.md) / [AGENTS](AGENTS.md) |

## 目标工程（尚未迁移完成）

```text
enterprise-ai-platform/
  frontend/{admin,workspace,packages}/
  backend-java/             # 平台配置/身份/治理模块化单体
  backend-python/           # Python AI API + Worker，共执行模块
  deploy/{docker,compose,monitoring}/
  contracts/{openapi,json-schema,events,generated}/   # 机器可读契约真源（目录已建，内容待补）
  docs/00-项目治理 … 13-项目实施计划/                  # V3.0 编号目录已建
  scripts/
```

`docs/` 已按 V3.0 编号完成目录迁移：07 改为「接口与事件契约」、08 改为「业务流程与状态机」、10 改为「测试与验收」，开发任务清单移入「13-项目实施计划」，三份治理文档移入「00-项目治理」。子目录骨架（`表设计/`、`DDL/`、`ADR/`、`OpenAPI/` 等）仅建目录，内容仍待编写，不放占位假文档。

当前实际是 `frontend/` 单应用、`python-ai/` 原型；不在文档变更中重命名代码目录。默认PostgreSQL两库独立账号（platform_db/ai_engine_db+pgvector），Redis/MinIO/RocketMQ按需引入，MySQL非默认额外数据库。

## 开工顺序与验证

> ⚠️ **当前所处阶段：第二阶段【系统架构设计】。**
> 项目顺序已由 [PLAN-001 项目建设阶段与治理计划](docs/00-项目治理/PLAN-001-项目建设阶段与治理计划.md) 裁定为九阶段：产品需求 → 系统架构 → 数据库 → API 契约 → 业务流程 → 测试验收 → 部署运维 → **项目治理与基线（第八阶段）** → 正式开发。
> **现在应先完成设计文档，不开始编码。** 下文 M0～M7 属于**第九阶段（正式开发）**的技术依赖顺序，不是当前阶段任务。

第九阶段正式开发时，从任务M0.1记录可复现基线/安全负例与修复检查器，M0.2增建Java与Python路径映射，M1身份/两库/manifest/delegation，M2可靠Task/SSE，再逐域迁移模型/Prompt→文档/RAG→Agent/Tool→Workflow/Memory→治理部署。

`scripts/verify.py` 已修复（指向 `backend-java`/npm，缺工具 `BLOCKED`，13 步含 `.ai governance` + `import-linter` + 真实 PG IT）——不要据此宣称全栈PASS。`backend-java/` 当前可独立执行 `mvn -o test`（26 tests：common 4 + tenant 1 + security 10 + bootstrap 11，含 ArchUnit 正向/反向）。现有文档检查器不扫描python-ai，需M0.1更新。单独原型命令/边界见 [脚本说明](scripts/README.md)。缺环境BLOCKED、未运行NOT_RUN，不跳过后整体PASS。

**完成标准：真实页面→Java管理与授权→Python执行→事件/账本/结果→故障恢复证据；不是写完代码或画出架构图。**
