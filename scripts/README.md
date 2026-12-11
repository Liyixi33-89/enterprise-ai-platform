# 检查脚本现状

本轮只更新文档，没有改scripts中的Python源码。统一门禁必须在后续M0.1迁移修复后才可视作全栈验收。

## 当前缺口

- verify.py仍查backend/执行Maven，再用pnpm跑前端；当前无backend目录，Python执行后端未纳入。
- 该脚本可能缺工具标SKIP后仍输出PASS；不能将这种结果当验收。
- verify_docs.py基础检查链接/JSON/ER/模块循环/任务编号，但仅扫描docs/backend/frontend/deploy/scripts，不包括python-ai或目标backend-*；Markdown同名索引也有局限。
- 文档检查不会验证SQL迁移/服务身份/审批/ACL/Provider/任务恢复/浏览器实际执行。

## 本轮文档验证

使用既有verify_docs的纯检查函数加本次临时只读检查，显式包含python-ai中的README；验证本地链接、基础JSON/ER/依赖/任务引用与旧架构残留。报告只是文档一致性，不写虚构业务PASS。

## 原型单独复验

在python-ai目录：

```powershell
python -m pytest
python -m ruff check .
python -m mypy src apps
```

在frontend目录：

```powershell
npm run typecheck
npm run test
npm run lint
npm run build
npm run test:e2e
```

当前没有Java工程命令可执行。目标Java/Python/前端/契约/真实IT的统一门禁见 [验收矩阵](../docs/10-测试与验收/测试验收矩阵.md) 与 [任务清单](../docs/13-项目实施计划/开发任务清单.md)。未执行NOT_RUN、缺环境BLOCKED，不跳过后整体PASS。
