# 部署现状与双后端目标

当前仅历史compose.infrastructure.yml（MySQL/Redis）与.env.example，未验证为V2.0-DUAL部署；本轮只改文档，不启动/修改容器或环境变量。

目标：Java Platform API、Python AI API、Python Worker独立部署；Nginx静态React/Java公网，Python内部执行；PostgreSQL同实例platform_db/ai_engine_db独立账号，engine pgvector；Redis/MinIO/RocketMQ最小权限与双向事件。

旧MySQL片段不代表当前默认数据库选型。没有既有Java管理数据需要时，不额外默认引MySQL；服务/数据库/driver/迁移需实施卡锁版本验证。

尚未交付：应用镜像、生产Nginx/SSE代理、服务mTLS/delegation、秘密租约/审批、Postgres两库与pgvector、RocketMQ/MinIO、监控/灾备/CI。

索引：[部署架构](../docs/11-部署运维/部署架构.md) / [技术选型](../docs/02-系统架构/技术选型.md) / [迁移任务](../docs/13-项目实施计划/开发任务清单.md)。

禁止将VITE变量或镜像装入ProviderKey；不共享DB账号，不暴露Python内部/秘密端点公网。缺环境BLOCKED，不能以历史Compose启动推断新架构可用。
