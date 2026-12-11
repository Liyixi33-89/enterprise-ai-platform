# Java Platform：管理与治理中心

目标：Java21 + Boot3 + Security + MyBatis/MyBatis-Plus + Springdoc，模块化单体。当前Java工程尚未创建；此前Java/电商工程测试不能证明本服务可运行。

## 1. 负责与禁止

负责身份/租户/组织/RBAC/ACL、Provider/Key/模型策略、Prompt/KB/Agent/Tool/Workflow配置版本、平台任务、会话元数据、评估元数据/报表、计费/审计/运维、内部集成API。

不实现模型请求协议、Embedding/Rerank、向量检索、Agent Loop、LangGraph/Workflow节点执行；不直接操作ai_engine_db。Java是管理事务中心，不是“Python不可用时另跑一套AI”的替代引擎。

## 2. 核心用例

| 用例 | Java本地事务 | 对Python的协调 |
|---|---|---|
| 发布Agent/Workflow | 校验管理权限/版本关系，保存发布指针与Outbox | 先按同hash进行结构/能力/图validate，回执过期或hash不同拒绝发布 |
| 创建运行 | 认证、资源授权、预算预留、version manifest、task+outbox | 至少一次发送ExecuteRun，重复key返回原run，不重复执行 |
| 上传/索引 | 文档元数据/安全对象路径、version、任务 | Python处理并回报generation/manifest状态 |
| 配置/密钥禁用 | 版本化状态/permission epoch、审计 | 通知失效；运行在下一工具/检索/输出前复查，通知非唯一防线 |
| 取消/恢复 | 校验运行属主/运维能力，记录意图与command | Python决定安全执行终态/恢复checkpoint |
| 计量入账 | 按callId/attempt去重、Decimal+currency、计价版本 | 消费事实/补账，UNKNOWN费用不能计零 |
| 文档/会话删除 | 撤授权/标DELETING、Outbox | 接清理ACK后最终删除，失败保留待办 |

执行图validate不在数据库长事务内；先冻结草稿hash，调用后短事务用If-Match/CAS确认hash/版本未变。不要先调用外部服务后无条件发布新编辑内容。

## 3. 认证与授权

Java验证用户token，建立tenant/user/authEpoch/permissionEpoch；客户端tenant Header若不匹配已验证身份即拒绝。平台超级管理员用独立能力入口和审计，不提供任意切tenant后继续用普通资源API。

内部接口需服务身份，并校验短期delegation里的issuer/audience/runId/资源/动作；Python不能用自身服务身份代替终端用户权限。新读取/写入/审批检查当前权限，内部请求不是默认可信。

## 4. 密钥与用量

Key采用信封加密与外部KEK，返回maskedKey/hasKey；完整Key仅经短期秘密租约给被授权Python调用，记录访问审计、不放消息payload。

Java拥有定价/配额/usage ledger，Python每attempt报usage来源和ProviderRequestId。预算预留→按实际计量结算，失败可能有费用；账本去重不代表调用exactly-once。多币种分组，实际供应商账单对账另阶段。

## 5. 工程与可靠性

模块与分层真源见 [模块划分](../02-系统架构/模块划分.md)。领域纯Java，Mapper/HTTP/MQ在infrastructure。管理保存/Outbox在同platform_db事务；跨engine无外键/事务。

Relay/消费者用独立执行池或平台后台入口，队列积压可监测；不占Web线程执行文档或AI任务。SSE代理需背压/限流/授权复查/关闭代理buffer，断线不发送取消。

## 6. 验收门

空库迁移、身份租户负例、权限撤销、发布validate hash/CAS、Run创建幂等、审批参数绑定/一次消费、秘密租约权限、事件去重/补账、Python停止时管理API可用。具体版本/插件兼容与真实环境须M0.1验证；本文不标已完成。
