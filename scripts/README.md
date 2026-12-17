# 检查脚本现状

本轮只更新文档，没有改scripts中的Python源码。统一门禁必须在后续M0.1迁移修复后才可视作全栈验收。

## 当前状态（2026-12-17 更新）

- `verify.py` 已修复：指向 `backend-java/`（Maven `test`）与 `frontend/`（npm 优先，其次 pnpm）；
  缺工具/目录标 `BLOCKED`（不再 SKIP 后整体 PASS）；新增 `.ai governance` 与 `python import-linter` 步骤；
  退出码 0 = 无 FAIL（可能含 BLOCKED），1 = 有 FAIL。
- 当前可直接执行：`python scripts/verify.py`（10 步 PASS，含 `python import-linter`）。
- `verify_docs.py` 基础检查链接/JSON/ER/模块循环/任务编号，扫描 `docs/backend/frontend/deploy/scripts/.ai`（排除 `.ai/fixtures/`）；
  仍不包括 python-ai 或目标 backend-python；Markdown 同名索引也有局限。
- 文档检查不会验证 SQL 迁移/服务身份/审批/ACL/Provider/任务恢复/浏览器实际执行。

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

Java 工程在 `backend-java/`：`mvn -o test` 可执行（Spring Boot 3.5.5 / Java 21 / ArchUnit 1.5.1；当前 18 reactor 模块、16 tests PASS，M0.2 骨架阶段，业务模块尚未实现）。统一门禁见 `python scripts/verify.py`（9 步 PASS）与 [验收矩阵](../docs/10-测试与验收/测试验收矩阵.md) / [任务清单](../docs/13-项目实施计划/开发任务清单.md)。未执行NOT_RUN、缺环境BLOCKED，不跳过后整体PASS。
