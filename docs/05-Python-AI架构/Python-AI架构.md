# Python AI Engine：执行中心

目标Python≥3.12/FastAPI/Pydantic/SQLAlchemy2/Alembic/LangGraph。当前目录仍为python-ai/src/ai_platform原型，未来按任务迁为backend-python/src/ai_engine，不在文档提交中移动代码。

## 1. 执行模块

| 模块 | 拥有能力 | 输入真源 |
|---|---|---|
| model | Chat/Embedding/Rerank Adapter、路由执行、并发/超时/逐attemptusage | Java模型/路由版本与秘密租约 |
| prompt | 纯模板渲染、变量/上下文预算、实际测试 | JavaPromptVersion |
| document | 扫描/解析/清洗/切分、版本处理状态 | JavaDocumentVersion/对象读取授权 |
| embedding/retrieval | profile维度、索引、mandatory ACL/metadata filter、召回 | 冻结KB profile与实时ACL |
| rag | 可组合stage、重排/Context/真实引用 | Query/授权/Prompt与模型版本 |
| agent | LangGraph推理图、tool call、预算、checkpoint | Agent manifest |
| tool | 参数/输出Schema、授权回查、执行Adapter、UNKNOWN | Java审核ToolVersion/审批票据 |
| workflow | 图validate与确定性调度、节点/分支/审批等待、恢复 | JavaWorkflowVersion |
| memory | 上下文/摘要/长期记忆与用户隔离、清理 | JavaConversation/删除与保留政策 |
| evaluation | Provider/RAG/Agent向量执行、评估结果 | Java数据集/配置与任务 |

管理CRUD、发布、账本和审核不移入LangGraph。模块公开application API，domain/infrastructure分层见 [模块划分](../02-系统架构/模块划分.md)。

## 2. API 与Worker

API内部入口：验证服务身份/短期delegation→manifest hash/版本→创建或返回同run→读取状态/持久事件。耗时执行交给Worker；只有健康探针可无业务身份，不公开调试正文或秘密。

Worker：读取本库execution intent→claim DB租约/fencing→校验截止与实时授权→调用TaskHandler→短事务保存step/checkpoint/events/outbox。令牌/裸角色不永久复制到checkpoint；恢复时获取当前授权，不使用历史批准放行新参数。

## 3. LangGraph边界

用StateGraph/checkpointer承载Agent状态图与interrupt/resume，但不把LangGraph内部state当平台公开协议。平台executionId/threadId/checkpointId明确映射，版本与租户绑定；Postgres持久checkpointer选型需验证迁移/序列化/并发。

LangGraph不会自动确保副作用幂等、资源授权或同步死循环中断。外部工具先登记intent，UNKNOWN人工/结果查询核验；运行deadline用可取消IO+Worker管理，不能靠模型自觉停。

## 4. 数据层

SQLAlchemy Repository只连接ai_engine_db；切片、向量、execution、step、checkpoint、memory、evaluation结果属于执行层。Java配置ID在本库是不可变manifest里的弱引用，不建跨库FK。权限撤销/删除以Java权威状态复查，即使本库旧记录未清也不得读取。

PostgreSQL正式迁移用Alembic，禁止启动时create_all；SQLite只能标注测试适配，不证明Postgres/pgvector/RLS或双账号隔离。

## 5. Provider /事件/秘密

业务模块只调ModelGateway；SDK由Adapter封装。秘密在有期限的调用内存上下文，过期/禁用fail-closed，脱敏输出/审计；不记录raw headers/异常body。

每个attempt使用callId+attemptNo；usage_source PROVIDER/ESTIMATED/UNKNOWN。执行Outbox至少一次上报Java，ack/事件状态不等于账本结算。

## 6. 当前边界与完成定义

当前73项历史测试覆盖内存与Mock，LangGraph未实际接入，向量/Repository/Worker未完成；详见 [现状与迁移](../02-系统架构/现状与迁移.md)。真正验收需真实Provider、两库权限、MQ重投、Worker崩溃恢复、SSE重放、ACL前置和审批核验，不以安装框架标执行引擎完成。
