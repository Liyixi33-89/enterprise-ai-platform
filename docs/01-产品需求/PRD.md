# 企业级 AI Agent / RAG 平台 PRD V2.0（双后端架构版）

文档版本：V2.0-DUAL｜更新：2026-12-10｜状态：架构/产品设计基线，尚未完成实现验收。

本版以最新用户决策为准：**Java是平台业务管理与治理中心，Python是AI能力执行中心**。替代此前电商定位及全Python唯一后端方案；保留原企业AI平台功能领域。不通过文字替换把原型标为完整系统。

## 1. 产品定位与目标

面向企业提供统一模型接入、Prompt/知识库、RAG检索、Agent/工具、Workflow、Memory、评估、成本、安全治理、可观测性。支持多模型、多知识库、多Agent、多租户与企业业务API/MCP集成。

三类用户体验：平台管理后台、AI开发/Agent工作台、普通员工私有对话与已授权应用。核心目标是可管理、可追溯、可授权、可恢复的AI应用闭环，不仅是模型API聊天页面。

## 2. 用户与权限

| 角色 | 主要能力 |
|---|---|
| 平台管理员 | 租户/全局政策/服务配置，跨租户操作独立授权与审计 |
| 企业管理员 | 企业用户/角色/配额、资源授权、模型/应用管理 |
| AI开发者 | Prompt/Agent/Tool/Workflow配置、调试、发布 |
| 知识管理员 | KB/文档、ACL、索引与检索调试 |
| 普通员工 | 使用已授权发布应用，私有会话/记忆 |
| 运维/安全人员 | 受权Trace/审计、异常核验、恢复、告警 |

Java维护tenant/user/RBAC/资源ACL/授权epoch；Python每次知识读取、工具调用、恢复与输出再校验。客户端Header/role不能构成权限。私有会话不能因管理员菜单权限被任意读取。

## 3. 分层与职责

| 层 | 技术 | 唯一责任 |
|---|---|---|
| 前端 | React/TypeScript/Vite/AntD/Query/Zustand | 配置交互、可视化/调试、对话与状态展示 |
| Java Platform | Java21/Boot3/Security/MyBatis/Springdoc | 身份租户、配置版本/生命周期、任务入口、账本/审批/审计/报表 |
| Python AI Engine | Python≥3.12/FastAPI/Pydantic/SQLAlchemy/Alembic/LangGraph | 模型调用、文档/索引、RAG、Agent、Workflow、上下文/记忆、评估执行 |
| 基础设施 | PostgreSQL+pgvector/Redis/MinIO/RocketMQ | 两库权限隔离、异步/对象/可丢缓存；ES按需引入 |

Java模型管理≠推理；Java KB管理≠检索；Java Workflow配置≠节点执行。LangGraph只处理执行图/状态/中断，平台CRUD/权限/账本仍独立模块。

## 4. 首版与扩展功能

优先级P0/P1/P2表示产品范围，不是开发阶段编号。

| 功能域 | P0首个业务闭环 | P1扩展 | P2后续 |
|---|---|---|---|
| 平台身份 | 登录/tenant/RBAC/资源ACL/审计 | SSO/组织规则/SDK授权 | 多区域治理 |
| 模型 | Provider/Key/显式能力/发布版本，两类协议真实Chat/stream/Embedding | 受控路由/熔断/降级/Rerank | 自动选模 |
| Prompt | 模板/变量/版本/测试/最小发布 | 版本对比/回滚管理 | 自动优化 |
| KB/Document | PDF/DOCX/TXT/MD、安全上传、解析/段落或定长token切片、索引/重建/删除 | 表格/HTML/PPTX/递归语义父子分块 | OCR/多模态 |
| RAG | 单KB向量TopK/Metadata、ACL前置、Context/真实引用/调试 | QueryRewrite/BM25混合/Rerank/多KB/策略比较 | GraphRAG/多跳/多模态 |
| Agent | Basic/RAG/Tool发布版本、LangGraph多轮、预算/轨迹/checkpoint | Planning/Human-in-loop复杂策略 | Multi-Agent协作 |
| Tool | 内置/受控HTTP、输入输出Schema/授权、低风险幂等/UNKNOWN | MCP Client/Server、只读SQL模板、审批后高风险 | 市场/高级生态 |
| Workflow | 六型单token DAG，ReactFlow配置、Java发布/Python校验与执行、恢复 | Agent/并行/循环/审批/子流程 | 动态编排 |
| Memory/Conversation | 私有会话、最近窗口/完整tool消息配对、删除 | 摘要/显式长期记忆 | 自动语义记忆 |
| Task | Java可靠创建/Outbox、Python租约/检查点、取消意图/安全恢复、事件续传 | 补偿/更复杂调度 | 大规模分布式调度 |
| Evaluation/Governance | 固定质量集、Token来源/估算、限额/审计/Trace/安全门 | 评估任务管理/账单核对/告警管理 | 自动优化策略 |

高风险操作在Java审批真实验证/一次性消费完成前**禁用**，不能因为P1审批UI未做就以字符串批准。权限/Key保护/预算/基础评估/可观测性随首版建设，不拖到最后。

## 5. 模型管理与网关

Java管理Provider配置/Key权限与生命周期、模型能力/价格/路由版本；Python经受限秘密租约执行协议转换、模型连接、Chat/Embedding/Rerank、超时/重试/健康与计量。

能力须配置/实际探测，不猜模型名称。两种实际协议普通/流式调用纳入验收；已输出文本不透明重试，降级不重放已完成工具。每attempt记录usage来源PROVIDER/ESTIMATED/UNKNOWN，Java唯一账本、Decimal与币种分组。

## 6. Prompt

Java保存template/variables/schema/version/hash/发布引用；Python纯渲染/预算/测试。缺变量/类型/未知变量明确422，不eval模板代码。运行冻结版本，修改草稿不影响已创建Agent/Workflow实例。

## 7. 知识库、文档与RAG

Java拥有KB/document metadata、ACL、原始对象生命周期与active版本指针。Python异步扫描/解析/清洗/切片/Embedding/向量generation，回报READY/删除ACK，Java维护可管理状态投影。

文档保留chunkId/documentVersion/title/页码或locator/tenant/ACL；不同profile维度不混索引。删除先Java撤访问，Python异步清理后ACK。检索强制tenant/有效版本/ACL在ANN前；回答前再复查不替代前置过滤。

PythonPipeline：预处理→Embedding→受权召回→可选混合/Rerank→Context/token预算→Chat→引用核验。引用只能来自服务端本次evidence map，生成答案与原文证据分离，无证据拒答或明确不足。P1阶段不显示伪Query改写/重排结果。

## 8. Agent、Tool与Memory

Java创建Agent配置/绑定/版本/权限与Tool注册/Schema/审核/审批。PythonLangGraph用StateGraph+持久checkpointer执行模型→工具→模型循环，记录step/iteration/toolCalls/tokens/deadline，支持安全WAITING/resume；不将所有管理业务封装节点。

Tool权限交集=用户∩AgentVersion绑定∩Tool策略∩数据/网络范围。完整参数Schema后执行；审批票据绑定tenant/user/run/toolVersion/action/argsHash/expiry并Java一次消费。UNKNOWN外部副作用先结果查询/人工核验，禁止盲重放。

Java管理Conversation元数据、私有所有权与删除/保留；Python存消息/context/summary/memory策略与检索。窗口不能截断tool-call/result对，长期记忆按用户tenant隔离且可真实删除。

## 9. Workflow与任务

Java编辑definition/uiMetadata、版本/权限、发布与任务查询；Python完整图/变量类型/支配校验回执绑定同hash，Java才CAS发布。Python节点执行原版本checkpoint，SUCCESS节点不重放。

JavaTask+Outbox原子创建→MQ至少一次→Python inbox/execution租约→step/checkpoint/event/outbox提交→Java状态/账本/审计投影。MQ双向受控命令与结果，重复/乱序按command/hash/eventSeq去重并对账，不跨库事务。

取消是独立Java授权意图，Python确认后才CANCELED；SSE断线不取消。恢复原run不换最新配置，不把lease续期当延长deadline。

## 10. 前端产品与复杂工作台

管理/开发工作台：Dashboard、Provider/Model、Prompt、KB/Document、RAG调试、AgentPlayground、Tool/MCP、Workflow、Task、费用/Trace/审计、用户/角色。员工工作区：发布应用列表、AI问答、私有会话与引用/记忆。

AgentPlayground左配置/中对话/右轨迹；Workflow左节点库/中ReactFlow/右属性/底日志，支持拖拽连线/键盘/undo/保存/校验/发布/错误定位；RAG左右参数/召回/实际Context/证据/timings。

前端访问Java同源公网API，不直连Python内网。Query管服务端数据、Zustand编辑/连接、表单独立；注销/身份变化中止请求/SSE与清敏感缓存，Key不落URL/VITE/localStorage。OpenAPI两端共享契约生成TS，运行时JSON另验证。前端预校验不替代服务端规则。

## 11. 数据与配置版本

默认platform_db/ai_engine_db在同Postgres实例不同库/账号。Java持管理表/唯一账本，Python持execution/checkpoint/chunk/vector/memory/evaluation。跨服务API/事件同步，不跨库外键/读写；正式迁移分别管理。

Key仅Java加密保管并发短期租约；manifest保存非秘密版本/hash。版本冻结与动态授权分离；授权撤销在下一受保护动作前生效，已交付数据无法追回。

## 12. API、SSE与服务安全

公网Java `/api/v1`、执行内部Python `/internal/v1`；Java→Python执行/校验/状态，Python→Java授权/配置/秘密/审批/事件。服务mTLS+短期签名delegation绑定audience/user/tenant/run/manifest/actions/resources/iat/exp/jti，Python再次验证，不信任裸Header。

POST创建202 runId，GET事件只观察、Last-Event-ID续传，持久seq事务分配，过期410。内部错误脱敏且稳定码，不原样回供应商body。执行/usage/审计事件W3C traceparent贯穿，日志禁秘密/完整正文。

## 13. 非功能与故障目标

普通管理API P95<500ms（固定环境压测，不含模型/解析/检索），所有长任务异步/预算/可恢复。业务创建、结果、事件与账本分别用本库事务/Outbox，不承诺端到端exactly-once。

Python故障时Java用户/配置/权限/审计管理仍可用；AI调用明确依赖不可用，不假成功。Java授权不可用时Python受保护操作fail-closed。质量/Token/延迟分别测，模型幻觉不能靠口号“完全防止”。

## 14. 路线与验收

先文档与当前差距→工程/契约门禁→Java管理骨架+Python迁移→两库身份授权/秘密/版本→可靠Task/SSE→真实模型/Prompt→文档/RAG→Agent/Tool→Workflow/Memory→MCP/评估/治理→全栈故障与部署。多Agent后续独立范围。

五最终场景：多Provider真实调用；PDF安全索引/可核验引用；两授权工具Agent/UNKNOWN安全恢复；两路径Workflow原版本恢复；重复消息/worker宕机/审批重放/撤权/跨tenant/断线续传/双库恢复。Mock与原型单测不能替代。

交付源码、双端迁移、Compose、OpenAPI/共享Schema、架构/ER/流程图、核心设计、性能/安全/恢复报告、操作手册、演示视频、README。

## 15. 文档索引与当前状态

- [总体架构](../02-系统架构/总体架构.md) / [唯一职责](../02-系统架构/Java-Python职责边界.md) / [模块](../02-系统架构/模块划分.md)
- [Java管理架构](../04-Java后端架构/ARCH-002-Java-Platform详细架构.md) / [Python执行架构](../05-Python-AI架构/ARCH-003-Python-AI-Engine详细架构.md)
- [模型/Prompt](../05-Python-AI架构/模型网关与Prompt设计.md) / [RAG](../05-Python-AI架构/RAG与文档处理设计.md) / [Agent/Tool/Memory](../05-Python-AI架构/Agent工具与记忆设计.md) / [Workflow/Task](../05-Python-AI架构/Workflow与异步任务设计.md)
- [数据字典](../06-数据库设计/数据字典.md) / [API](../07-接口与事件契约/API契约.md) / [前端](../03-前端架构/ARCH-004-React前端应用架构.md)
- [安全](../09-安全设计/安全设计.md) / [验收](../10-测试与验收/测试验收矩阵.md) / [任务](../13-项目实施计划/开发任务清单.md) / [部署](../11-部署运维/部署架构.md)

当前只有Python/React原型，Java工程尚不存在，SQLAlchemy/Alembic未形成生产迁移；LangGraph安装不等于实际接入。详情见 [现状与迁移](../02-系统架构/现状与迁移.md)。本轮只改文档，不再改项目目录或声称历史测试覆盖新架构。
