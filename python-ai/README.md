# Python AI Engine 原型与目标职责

最新V2.0-DUAL：Java管理配置/身份/权限/任务入口/账本/审计，Python只执行模型、Prompt渲染、文档/Embedding/检索/RAG、LangGraph Agent/Tool/Workflow、Memory与Evaluation。

**当前目录仍是python-ai/src/ai_platform原型**，不是已完成目标backend-python/src/ai_engine；本轮只更新文档，不移动源码。

## 实际实现边界

- ModelGateway接口/有限重试，尚无真实ProviderAdapter/Java秘密租约或逐attempt持久usage。
- PromptRegistry、RAG、Memory、Governance为内存原型；未来Prompt管理/配额/账本/审批权转Java，Python保留执行事实。
- RAG为模拟哈希Embedding+内存向量/简化重排，tenant先滤但ACL后滤，未达到ANN前安全过滤。
- Agent手写循环，LangGraph仅依赖安装；Workflow只有基本图/START-END演示，其他执行器未完整装配。
- SQLAlchemy模型与Alembic env存在，但versions为空，启动create_all不是正式迁移；没有完整Repository/pgvector/Worker/checkpoint。
- 旧审批只检查非空token，身份HMAC尚不具备新delegation/严格exp/实时授权；不能用于高风险或企业私有资料。

详细缺口/迁移真源：[现状与迁移](../docs/02-系统架构/现状与迁移.md)。完整目标：[Python执行架构 ARCH-003](../docs/05-Python-AI架构/ARCH-003-Python-AI-Engine详细架构.md)、[双服务职责](../docs/02-系统架构/Java-Python职责边界.md)。

## 原型单独验证（不是双服务验收）

在本目录可复验：

```powershell
python -m pytest
python -m ruff check .
python -m mypy src apps
```

前轮日志73项测试/Ruff/Mypy通过，当前本轮未重跑。精简Python环境禁用pytest debugging插件是历史本机兼容，不证明生产环境兼容。pyproject仍允许3.11，目标≥3.12在M0.1校准。

## 配置/依赖/启动边界

配置来自Settings的AI_环境变量，当前包含database_url/identity_signing_secret/匿名本地开关等原型字段，不作为生产服务身份协议。禁止提交真实Key或把Key放Prompt/checkpoint/日志。

依赖安装曾在共享开发虚拟环境执行，后续用项目独立虚拟环境/lock复现；默认Postgres启动缺driver/迁移验证，不提供误导的“一条命令上线”。目标Java内部授权/秘密API尚无服务，本原型不能宣称已接通。

## 迁移约束

不访问platform_db，不自建第二用户/配置发布/账本真源；SDK只Adapter，业务只Gateway。高风险审批Java一次消费、工具Schema/幂等/UNKNOWN、ANN前ACL、持久checkpoint是完成门，不用注释或Mock替代。

开发任务见 [任务清单](../docs/13-项目实施计划/开发任务清单.md)，规范见根AGENTS。
