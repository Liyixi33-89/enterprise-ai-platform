# 检查清单：开发（Development）

| 属性 | 内容 |
|---|---|
| 用途 | 开发阶段自检（开工前 / 改代码中 / 提交前） |
| 关联规则 | `AI-RULE-CORE-001~010` |
| 版本 | V1.0-DRAFT |
| 建立日期 | 2026-12-17 |

---

## A. 开工前（Before）

- [ ] 已读取根 `AGENTS.md`（`AI-RULE-CORE-001`）
- [ ] 已读取本次涉及的 `.ai/rules/*.md`
- [ ] 已读取任务涉及的 PRD / ARCH / DB / CONTRACT 真源（`AI-RULE-CORE-002`）
- [ ] 已明确：目标 / 修改范围 / 验收条件（`AI-RULE-CORE-003`）
- [ ] 已确认前置依赖满足；阻塞项已登记（`BLOCK-*`）
- [ ] 若涉及冻结设计 → 已先提变更建议并取得批准（`AI-RULE-CORE-006`）

## B. 修改中（During）

- [ ] 只在任务授权范围内改动（`AI-RULE-CORE-004`）
- [ ] 未改无关文件、未删除既有功能（`AI-RULE-CORE-005`）
- [ ] 遵守对应领域规则（`.ai/rules/` 的 JAVA / PY / FE / DB / API / SEC / AI / DATA）
- [ ] 不擅自新增依赖（`AI-RULE-ARCH-015`）
- [ ] 未降低安全要求 / 未绕过审批、授权、审计（`AI-GOV-001` §1.1）

## C. 提交前（Before Commit）

- [ ] 已跑本次可执行的验证命令（见 `.ai/checklists/testing.md`）
- [ ] 已如实记录命令 + 退出码（`AI-RULE-CORE-007`）
- [ ] 未把 `NOT_RUN` / `BLOCKED` / `SKIP` 写成 `PASS`（`AI-RULE-CORE-008`）
- [ ] 未删除测试 / 未降低断言 / 未忽略失败（`AI-RULE-CORE-009`）
- [ ] 若改契约 → 已走 `.ai/workflows/contract-change.md`
- [ ] 若改 DB → 已走 `.ai/workflows/database-migration.md`
- [ ] 若改规则 → 已更新 `AI-GOV-001` 注册表（`AI-RULE-GOV-005`）

## D. 完成后（After）

- [ ] 已按 `.ai/checklists/delivery.md` 输出报告
- [ ] 未解决 / 阻塞项已如实列出