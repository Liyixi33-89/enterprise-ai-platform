# 部署现状与双后端目标

当前仅历史compose.infrastructure.yml（MySQL/Redis）与.env.example，未验证为V2.0-DUAL部署；本轮只改文档，不启动/修改容器或环境变量。

目标：Java Platform API、Python AI API、Python Worker独立部署；Nginx静态React/Java公网，Python内部执行；PostgreSQL同实例platform_db/ai_engine_db独立账号，engine pgvector；Redis/MinIO/RocketMQ最小权限与双向事件。

旧MySQL片段不代表当前默认数据库选型。没有既有Java管理数据需要时，不额外默认引MySQL；服务/数据库/driver/迁移需实施卡锁版本验证。

尚未交付：应用镜像、生产Nginx/SSE代理、服务mTLS/delegation、秘密租约/审批、Postgres两库与pgvector、RocketMQ/MinIO、监控/灾备/CI。

索引：[部署架构](../docs/11-部署运维/部署架构.md) / [技术选型](../docs/02-系统架构/技术选型.md) / [迁移任务](../docs/13-项目实施计划/开发任务清单.md)。

禁止将VITE变量或镜像装入ProviderKey；不共享DB账号，不暴露Python内部/秘密端点公网。缺环境BLOCKED，不能以历史Compose启动推断新架构可用。

## RocketMQ 5.x 本地真实端到端（已实测，M2.2）

RocketMQ 5.3.1 本地以 Java 进程方式启动（非容器）：NameServer、Broker、Proxy（gRPC 入口）。
物理 topic 只能使用 `[%|a-zA-Z0-9_-]`，逻辑 topic（含点号）在客户端适配层映射为物理 topic：
`platform.ai.commands` → `platform_ai_commands`；`engine.platform.events` → `engine_platform_events`。

```text
# 1) NameServer（默认监听 9876）
java -cp <rocketmq-classpath> org.apache.rocketmq.namesrv.NamesrvStartup -c namesrv.properties

# 2) Broker（namesrvAddr=127.0.0.1:9876；autoCreateTopicEnable=true）
java -cp <rocketmq-classpath> org.apache.rocketmq.broker.BrokerStartup -c broker.conf

# 3) Proxy（cluster 模式提供 gRPC 入口，默认 grpcServerPort=8081，实测用 18082）
java -cp <rocketmq-classpath> org.apache.rocketmq.proxy.ProxyStartup -pm cluster -pc rmq-proxy.json

# 4) 创建物理 topic 与消费组（必需，gRPC 代理不会按未注册 topic 的默认类型投递）
java -cp <rocketmq-classpath> org.apache.rocketmq.tools.command.MQAdminStartup updateTopic \
  -n 127.0.0.1:9876 -c DefaultCluster -t platform_ai_commands -r 4 -w 4
java -cp <rocketmq-classpath> org.apache.rocketmq.tools.command.MQAdminStartup updateTopic \
  -n 127.0.0.1:9876 -c DefaultCluster -t engine_platform_events -r 4 -w 4
java -cp <rocketmq-classpath> org.apache.rocketmq.tools.command.MQAdminStartup updateSubGroup \
  -n 127.0.0.1:9876 -c DefaultCluster -g python_ai_engine_commands
java -cp <rocketmq-classpath> org.apache.rocketmq.tools.command.MQAdminStartup updateSubGroup \
  -n 127.0.0.1:9876 -c DefaultCluster -g java_platform_runtime_events
```

要点（⚠️ 实测坑）：
- gRPC 客户端 metadata 必须带 `x-mq-client-id` / `x-mq-language: PYTHON`（大写）/ `x-mq-client-version` / `x-mq-protocol`；
- 消费前必须先打开 Telemetry 双向流并发送 `Settings(subscription=...)` 握手（用 `PUSH_CONSUMER` 类型），
  否则 `ReceiveMessage` 返回 `INTERNAL_SERVER_ERROR: settings is null`；
- `ReceiveMessageRequest` 不要带 `long_polling_timeout`（代理 deadline 校验会报 40000）；
- Broker/Proxy 启动会读取 `$ROCKETMQ_HOME/conf/plain_acl.yml`，需存在该文件；
- 事实/命令 topic 若要显式发送 `MessageType.NORMAL`，需给 topic 设置 `-a +message.type=NORMAL`；
  默认 `UNSPECIFIED` 与代理一致即可。

校验：`python-ai/scripts/verify_mq_e2e.py`（真实 broker 收发命令 + 事实 topic；已纳入 `scripts/verify.py`，
不可连时记 BLOCKED）；环境变量 `RMQ_GRPC_ENDPOINT`（默认 `127.0.0.1:18082`）。