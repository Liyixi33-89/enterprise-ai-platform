# Java / Python 职责与唯一真源

V2.0-DUAL。**Java管理配置与治理，Python管理执行事实**；禁止职责重叠，禁止跨服务查表。本文件替代旧电商职责矩阵。

## 1. 模块归属

| 能力 | Java Platform唯一职责 | Python AI Engine唯一职责 |
|---|---|---|
| 用户/租户/组织/RBAC/ACL | 身份、成员、授权、撤权、租户状态 | 验证可信上下文，执行前复查细粒度授权 |
| Provider/Key/Model | 供应商配置、显式能力、Key加密/轮换/禁用、发布版本 | 连接测试、实际Chat/Embedding/Rerank调用、协议适配 |
| 模型路由 | 路由策略、成本/驻留/能力约束版本 | 选择符合条件模型、负载/健康、有限重试/降级 |
| Prompt | 模板/变量定义、版本/发布/权限 | 渲染、预算、实际模型测试执行 |
| KB/Document | 元数据、ACL、对象归属、生命周期与版本指针 | 扫描/解析/切分/索引generation、Embedding、检索/引用 |
| Agent | 创建/配置/绑定/发布/权限 | LangGraph循环、工具调度、预算、checkpoint |
| Tool/MCP | 注册/Schema/版本/审核/风险/连接策略与审批 | 在授权能力内发现/执行/校验输出；不自注册扩大权限 |
| Workflow | 定义/布局/版本/资源绑定、发布入口、任务查询 | 完整可执行性校验、确定性节点、分支/并行/审批等待与恢复 |
| Conversation/Memory | 私有会话元数据、可读范围、删除/保留政策 | 消息/上下文、摘要/长期记忆策略与检索、清理执行 |
| Task/Run | 创建任务与意图、取消/恢复授权、状态投影 | 执行租约、attempt、检查点、实际终态、运行事件 |
| Evaluation | 数据集元数据/权限、评估任务/报表 | 模型/RAG/Agent评估执行、结果与误差 |
| Billing | 配额策略、计价版本、唯一账本、币种/账单对账 | 逐attempt上报Provider/估算/未知usage，不生成第二账本 |
| Audit/Monitoring | 审计策略、受权查询、平台指标与告警管理 | 脱敏执行事件/Trace、运行指标，不另设审核入口 |

前端只提供交互/可视化/体验预校验。Java模型管理不是推理实现，Java KB管理不是RAG实现。

## 2. 校验分工而非双重执行

Java负责结构/资源同租户/管理权限；Python负责执行图、变量类型/支配、模型能力与运行预算。发布时Java调用Python无副作用validate接口，携带准确version/hash；校验回执绑定同hash后Java才发布。运行继续校验已冻结manifest及当前授权。

Java不得实现另一套LLM/Agent/RAG以“备用”；Python不得独立发布Java管理对象。Python预检查不是新的配置真源。

## 3. 内部协作

| 协作 | 方向 | 要点 |
|---|---|---|
| Validate / Run / 状态 / SSE | Java→Python | 服务认证+短期run绑定delegation，不透传用户任意身份Header |
| 配置manifest与秘密租约 | Python→Java | 同tenant/run/模型版本、Key用途校验，不返回管理全量密钥 |
| 工具/知识授权 / 审批消费 | Python→Java | 操作、资源、参数hash、执行主体，拒绝则不执行 |
| 执行命令 / 取消 / 索引删除 | Java→MQ→Python | Outbox/inbox、版本、稳定commandId、截止时间 |
| run事件 / usage / 删除ACK / evaluation | Python→MQ→Java | Python事件真源，Java投影去重与对账 |

MQ是双向的受控命令/结果通道，不再是旧版单向商品同步。

### 3.1 身份与审批的唯一归属

| 机制 | 唯一权威 | 不可替代 | 设计真源 |
|---|---|---|---|
| 服务身份 | 证书体系（mTLS） | 不能代替用户授权 | ADR-206 |
| Delegation | **仅 Java 可签发** | 不能代替审批；不能扩大用户权限 | ADR-206 |
| Approval | **仅 Java 保存状态机** | 决策≠消费，消费≠执行成功 | ADR-207 |
| Manifest | Java 冻结版本 | 不等于授权凭据 | ADR-205（**未建档**，见下） |

Python 不得签发 delegation、不得自行修改 Approval 状态、不得以本地 Checkpoint 的 `approval_status` 作为审批证据。Java 不得代替 Python 判定执行终态。

**已知文档缺口**：ADR-205（Manifest/版本发布/Hash 与校验回执协议）被 ADR-201/202/203/206/207 与需求追踪矩阵 TR-004/008/012/017 引用，但独立记录尚未建档。当前 Manifest 语义暂以本文 §3.1 与《系统架构设计》§3 的摘要为准；建档时须回写此处并解除「未建档」标记。同类缺口还有 ADR-204、ADR-208～ADR-213。

## 4. 状态与副作用

- Java `platform_task` 状态是执行投影加控制意图，不作为第二执行状态机。拒绝、未接收、排队可记；接收后的执行终态由Python事件/核验决定。
- 取消是cancelRequested，Python确认CANCELED前不能显示已取消；超deadline由执行层终止/核验，不靠Java切终态掩盖仍运行。
- 复用已SUCCESS工具结果；UNKNOWN请求外部结果查询或经Java核验审批，不能从头重跑Agent/Workflow。
- 高风险审批由Java保存七态状态机（PENDING/APPROVED/REJECTED/EXPIRED/REVOKED/CONSUMED/CANCELLED），一次性消费走数据库原子CAS；LangGraph interrupt只代表等待，不代表批准，Checkpoint 不是审批证据。
- 审批消费成功但 Worker 崩溃时，Approval 不回滚为 APPROVED，凭消费记录与执行幂等键判定；外部写结果未知时不重复消费、不盲目重发。

## 5. 元数据生命周期

Java文档DELETING立即阻止授权/检索可见集合；Python异步清向量/chunk/对象相关产物，按commandId幂等ACK。Java收ACK才最终DELETED；清理失败保留待办，不反复允许旧证据访问。

新Embedding profile/维度或切片策略生成新索引generation，Python构建核验后报告READY，Java控制面决定激活元数据指针，Python接收激活命令切检索副本。用generation与授权前置白名单阻止双活/未就绪数据，丢消息对账恢复。

## 6. 禁止项

禁止跨库读写、裸role/Header授权、任意秘密下载、客户端造审批token、Python签发delegation、模型修改URL/Key/预算、前端直接访问Python内网入口、共享执行table、无证明自动重试外部写、以Checkpoint替代审批权威、把已消费Approval回滚为APPROVED、用SQLAlchemy create_all当正式迁移。

当前原型并未达到这些约束；具体缺口唯一登记在 [现状与迁移](现状与迁移.md)，不以旧单测数量证明生产安全。
