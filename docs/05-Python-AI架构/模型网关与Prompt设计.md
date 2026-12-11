# Model Gateway / Prompt Engine（Python执行）

Java管理Provider/Key/能力/价格/路由/Prompt版本；Python只执行。配置/表/API归属以职责边界、数据字典、API契约为真源。

## 1. 统一端口

```text
ChatPort.complete / stream(manifest, messages, toolDefinitions, responseSchema, deadline)
EmbeddingPort.embed(profileVersion, texts, deadline)
RerankPort.rank(modelVersion, query, evidenceCandidates, deadline)
PromptEngine.render(promptVersion, variables, budget)
```

输入必须带tenant/run/callId/attemptNo/modelVersionId，返回providerRequestId/finishReason/usage来源/延迟和稳定toolCalls。Adapter将OpenAI-compatible/Anthropic等协议映射到统一DTO，业务模块不依赖供应商SDK，不按模型名称猜能力。

Provider实际能力与Java显式配置/探测证据一致才可发布；不支持tool/structured/stream拒绝，不能忽略参数继续。首个集成门要求两类实际协议至少一类完成tool calling。

## 2. 版本与密钥

manifest冻结Provider非秘密出口/timeout/能力/profile/价格version和候选模型；Python不能运行中换成未经授权Provider。Key由Java信封加密与轮换；Python凭run授权申请短期租约，只在Adapter调用内存中解密/使用，禁用/过期停止后续请求。

外发、HTTPS/SSRF/DNS/重定向由平台审核出口策略与Python网络Adapter双层校验；内网模型只经独立运维连接策略，不把管理员填URL当自动放行。

## 3. 路由/重试/熔断

能力/数据驻留/价格上限/租户授权是强约束，负载均衡与健康只能在符合约束候选中选择。降级不重放整个Agent或已完成Tool；有副作用结果UNKNOWN先核验。

逐attempt登记CREATED/RUNNING/SUCCESS/FAILED/UNKNOWN。只重试明确暂时性错误且未输出/未副作用，指数退避+抖动、Retry-After、总deadline；鉴权/Schema错误不重试。流式文本已交付不透明重试拼接；工具参数增量完整JSON+Schema通过前不执行。

熔断是运行健康机制不改变Java配置；需要隔离租户/模型并发和拒绝策略，不能健康探测消耗无限Token。

## 4. Token与账本

Provider usage优先，缺失标ESTIMATED或UNKNOWN；字段可NULL，金额不能填0冒充实测。每attempt独立事件包含callId/attemptNo/run/providerRequestId/modelVersion/priceVersion/input-output-cache tokens/source。

Python事件Outbox至少一次给Java；Java账本以tenant/call/attempt去重，按Decimal与币种计算。重试费用不丢，断流可能计费；精确账单核对另阶段。预算Java预留、Python执行硬上限、实际回报结算，不把缓存Redis当唯一余额。

## 5. Prompt Engine

Java保存template/变量schema/version/hash/发布与权限。Python只渲染指定版本；缺变量/类型错/未知变量返回422，不eval模板代码、不自动加载外部文件。Prompt可分System/User/Agent/RAG/Workflow/Tool类型，但类型不授权。

上下文预算按模型tokenizer计算system+user+history+tool definitions+证据+输出预留+安全余量。保存真实渲染hash与截断摘要供授权debug查询；不保密钥或隐藏思维链。

## 6. 验收与原型边界

两实际Provider普通/stream/tool参数/能力错误/usage缺失/429/超时、Key禁用与租约错用、Prompt变量负例、原版本不变、已输出不重试、逐attempt补账。现有ModelGateway和PromptRegistry为内存/Mock原型，尚未实现租户版本配置/真实Adapter/秘密租约，不能标完成。
