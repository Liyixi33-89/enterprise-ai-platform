# 双语言AI平台开发与Agent执行规范

基线V2.0-DUAL。本文件补项目根AGENTS的执行流程，不另定义第二套架构。Java是管理与治理中心，Python是执行中心；不是电商项目，也不是全Python平台。

## 1. 承接任务

先读根README/AGENTS、职责矩阵、现状与迁移、任务卡。任务必须指出Java管理/Python执行/前端消费哪个边界及相关schema/API/表。只实现依赖已满足的单卡，不一次性生成所有模块。

文档定位与实际代码分开：现有python-ai不是目标backend-python，Java尚无工程；禁止删目录当回退或把目录模板标完成。构建/依赖/配置变更必须明确本卡授权。

## 2. Java约束

Java21/Boot3/Security/MyBatis/Springdoc；管理模型/Prompt/KB/Agent/Tool/Workflow配置、身份/权限、Task/账本/审计。domain零框架，Mapper/HTTP/MQ在Adapter。

禁止模型SDK/SpringAI/LangChain4j做AI执行；禁止访问engine内部表。发布以冻结hash的Pythonvalidate回执+CAS，不能再次实现另一套执行图求值器或推理逻辑。

## 3. Python约束

Python≥3.12/FastAPI/Pydantic/SQLAlchemy/Alembic/LangGraph；api/application/domain/infrastructure，协议DTO与领域类型分离，公开Port跨模块。模型调用统一Gateway，SDK只Adapter；RAG不绑定LangGraph节点类型。

不重复实现Java用户/配置发布/批准/账本；只保存执行manifest/step/checkpoint/chunk/vector/memory/evaluation与事实事件。禁止直连platform_db，不因共享数据库实例共享表。

## 4. 前端与契约

React/TS strict、Feature-based、Query服务端缓存/Zustand编辑；Bearer/Key只内存，身份变化清请求/SSE/cache/editor。Tool执行全在Python授权层，Java审核权限与票据；前端不能通过隐藏按钮授予安全权限。

Java/Python各自OpenAPI共享Error/manifest/SSE Schema后生成TS，生成类型不等于运行时校验。API/数据库/模块变更先ADR→真源→全部消费者→正负例→生成diff→文档/证据。

## 5. 运行硬约束

- Java签发短期delegation，Python验证服务身份/audience/run/manifest/严格exp并复查当前授权。
- 高风险批准绑定tenant/user/run/toolVersion/argsHash/nonce/expiry，Java一次CAS消费；非空token/LangGraphinterrupt不是批准。
- 知识tenant/ACL有效版本在ANN前过滤；引用来自真实证据map，不由模型创建来源。
- checkpoint不含Key/长期权限token，恢复原版本，不重放已成功节点/工具；UNKNOWN先核验。
- deadline/Token/工具次数跨attempt共享；SSE断线不取消，GET事件不触发新运行。
- Python逐attempt事实→Java唯一账本，usage unknown不记0，多币种分组。

## 6. 测试与报告

Java编译/JUnit/ArchUnit/真实迁移IT，PythonRuff/Mypy/pytest/真实DB-MQ，前端typecheck/lint/Vitest/build/Playwright、契约diff、固定RAG/Agent评估集。每架构规则用故意违规样本证明FAIL，不能只测合法项目。

Mock/内存正例不等于模型兼容/ACL前置/审批安全/持久恢复。缺依赖环境BLOCKED，未运行NOT_RUN，失败FAIL；整体门禁不允许SKIP后PASS。

完成报告：文件/实现范围、环境/commit/命令/退出码、正负结果/脱敏trace、未完成与阻塞。不能把历史测试数量引用成新架构验收。

## 7. 回写真源

产品PRD；模块/职责/现状文档；双库数据字典/ER；公网内部API与SSE/事件；核心Python设计；安全、测试、部署、任务卡。禁止在README重复定义业务状态真源；README只索引和实施状态。

## 8. AI 工程治理目录（`.ai/`）

- AI Agent 的工程约束规则统一归口 `.ai/`（AI Engineering Governance）：规则注册表为 `.ai/governance/AI-GOV-001-开发约束规则清单.md`，领域规则在 `.ai/rules/`。
- 根 `AGENTS.md` 及各 Agent 原生规则文件只作加载入口；共享规则以 `.ai/` 为唯一管理中心（见 `.ai/README.md`）。
- 当前已落地：`AI-GOV-001`（V1.0-DRAFT，168 条规则注册表）、`.ai/rules/00-core.md`、`.ai/rules/01-architecture.md`；自动化门禁与违规反例尚未建立，不得宣称约束体系已验收通过。
