# backend-java —— Java Platform（平台管理与治理中心）

模块结构真源：`docs/02-系统架构/模块划分.md` §1/§2；分层：`docs/04-Java后端架构/ARCH-002-Java-Platform详细架构.md` §4.1。
Java 是用户、租户、RBAC/ACL、配置版本、任务控制、计费账本与审计的唯一权威；**不执行 AI 推理**。

## 当前状态（2026-12-17）

| 项 | 状态 |
|---|---|
| 工程 | ✅ 17 模块多模块 Maven（父 POM `platform-parent`，Spring Boot 3.5.5 / Java 21 / ArchUnit 1.5.1） |
| 业务代码 | ⏳ 仅分层空包与 `platform-common` 基础类型；**尚未实现任何业务功能** |
| 架构门禁 | ✅ `ModuleArchTest`（15 业务模块依赖集合 + domain 无框架 + api 不依赖 infrastructure）+ `ArchRulesNegativeTest`（3 违规反例必须 FAIL） |
| 测试 | ✅ `mvn -o test` → 26 tests PASS（common 4 / tenant 1 / security 10 / bootstrap 11） |

## 模块结构

```text
backend-java/
├── pom.xml                     # platform-parent（打包 pom；模块与依赖管理）
├── platform-common/            # 通用类型/TraceId/ErrorResponse/Paginated/ClockProvider（禁止含业务与 SDK）
├── platform-security/          # 认证、授权、Delegation（api/application/domain/infrastructure）
├── platform-tenant/            # 租户、组织、成员（含 TenantStatus 5 态）
├── platform-user/              # 用户账户与资料
├── platform-model/             # Provider、Key、Model、路由
├── platform-prompt/            # Prompt 模板、版本、发布
├── platform-knowledge/         # KB、Document 元数据、ACL
├── platform-agent/             # Agent 配置、绑定、版本
├── platform-tool/              # Tool 注册、版本、风险、审批策略
├── platform-workflow/          # Workflow 定义、版本、发布
├── platform-conversation/      # Conversation 元数据与访问控制
├── platform-task/              # Task、Run 控制、状态投影
├── platform-evaluation/        # 评估数据集与任务管理
├── platform-billing/           # 配额、计价、Usage 账本
├── platform-audit/             # 审计记录与受权查询
├── platform-integration/       # Python 协调、外部集成、事件适配
└── platform-bootstrap/         # Spring Boot 启动、配置、模块装配（组合根）
```

依赖方向（`模块划分.md` §2）：`security → tenant`；`user/model/prompt/knowledge/tool/task/conversation/evaluation/billing → security`；
`agent/workflow → model, prompt, tool, knowledge`；`integration → task, billing, audit`。所有模块可依赖 `platform-common`。

## 分层（每个业务模块内）

```text
api              # HTTP DTO、Controller、参数验证（禁止直接调用 Mapper/infrastructure）
application      # 用例编排、事务、权限协调
domain           # 领域模型、规则、Repository Port（只依赖 JDK 与 platform-common）
infrastructure   # Mapper、Repository 实现、MQ/HTTP Adapter
```

## 构建与验证

```powershell
cd backend-java
mvn -o test          # 离线构建 + 测试（本机 .m2 已含 Boot 3.5.5 / ArchUnit 1.5.1）
```

> ⚠️ 缺少的依赖/工具标 `BLOCKED`，未执行标 `NOT_RUN`；不得跳过之后整体 `PASS`（`AI-RULE-CORE-008`）。

## 禁止事项（ARCH-002 §7.1 / §3.3 / JAVA-007）

- Java 只连接 `platform_db`，**禁止** 连接/查询 `ai_engine_db`（`verify_dependencies.py` 的 `JAVA-004` 静态扫描）。
- 禁止引入 Spring AI / LangChain4j / 模型供应商 SDK（`verify_dependencies.py` 的 `ARCH-003/JAVA-007`）。
- `platform-common` 禁止承载业务逻辑（ArchUnit 规则 `commonMustNotDependOnBusinessModules`）。
- `domain` 禁止依赖 Spring/MyBatis/JPA/Servlet（ArchUnit 规则 `domainMustNotDependOnFrameworks`）。