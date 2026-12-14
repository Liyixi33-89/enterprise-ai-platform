# React AI平台前端

最新目标：管理/开发admin工作台 + 私有AI应用workspace，共享契约/组件；浏览器只访问Java公网API，PythonAI执行由Java受权代理。

当前仍是单React SPA，五原型页：chat/rag/prompts/tools/monitoring。不是电商三应用，也不是完整AgentPlayground/ReactFlow编排器。

## 当前与目标

- 当前API_BASE=/api/v1/ai、开发代理直连Python8090，SSE使用GET Query启动原型运行；目标POST Java运行创建+GET同run观察，不在URL放message/secret。
- Token/Key只内存、退出清Query/store/SSE；当前完整身份/权限与细粒度缓存清理尚未实现。
- TS/React/Vite/AntD/Query、ReactFlow/Monaco依赖已声明，未完成复杂编辑器与CSP验证。
- 当前package-lock.json/npm安装，不是pnpm workspace或已迁移双应用。精确Node engines/peer与锁文件在M0.1复验，不继续用旧“全构建E2E通过”描述。

## 单独原型命令

```powershell
npm run typecheck
npm run test
npm run lint
npm run build
npm run test:e2e
```

前一轮只确认typecheck/16项单测；当前本轮不重跑、不安装。lint/build/E2E与后端真实联调需要实施任务验证，业务依赖Java尚未就绪。

## 设计/验收索引

[页面与工程 ARCH-004](../docs/03-前端架构/ARCH-004-React前端应用架构.md) / [API/SSE](../docs/07-接口与事件契约/API契约.md) / [原型差距](../docs/02-系统架构/现状与迁移.md) / [同步任务卡](../docs/13-项目实施计划/开发任务清单.md)。

完成必须是配置/调试页面→Java授权/版本→Python实际执行→状态/证据/账本/SSE；不能把Mock测试或静态页标用户功能完成。
