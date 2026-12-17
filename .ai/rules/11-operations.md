# 11-operations —— 运维与交付规则（OPS）

| 属性 | 内容 |
|---|---|
| 规则域 | `OPS`（运维与交付） |
| 规则数量 | **8 条**（`AI-RULE-OPS-001` ~ `AI-RULE-OPS-008`） |
| 注册表 | `.ai/governance/AI-GOV-001-开发约束规则清单.md` |
| 版本 | V1.0-DRAFT |
| 建立日期 | 2026-12-17 |

> ⚠️ **当前事实**：`deploy/` 目录仅骨架（`README.md`「目标工程（尚未迁移完成）」）；无 CI/CD 流水线。
> 全部 OPS 规则为 `MANUAL`。

---

## 0. 权威基线（只读引用）

| 主题 | 唯一真源 |
|---|---|
| 部署架构 | `docs/11-部署运维/部署架构.md`（§1 进程与网络、§2 独立构建与发布、§3 配置与秘密、§4 故障与恢复、§5 CI 与真实环境、§6 交付前检查） |
| 部署/环境隔离/容灾 | `docs/02-系统架构/ARCH-010-部署架构环境隔离容灾与运维设计.md`（§3 拓扑与网络区域、§5 数据库双库与权限、§5.3 迁移） |
| 三进程部署 | `ADR-202` |
| 可观测性 | `ARCH-009`（三层观测体系） |
| 迁移规范 | `docs/06-数据库设计/DB-013` |
| 任务与里程碑 | `docs/13-项目实施计划/开发任务清单.md`；`docs/00-项目治理/PLAN-001` |

---

### AI-RULE-OPS-001（MUST / ERROR）— 所有环境配置必须区分开发、测试和生产

**设计依据**：`ARCH-010` §3.2「网络区域划分」、§3.3「公网入口规则」；`部署架构.md` §3「配置与秘密」。

**检查方法**：配置检查（环境配置文件/环境变量命名隔离 dev/test/prod）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-OPS-002（MUST NOT / BLOCKER）— 不得将真实生产 Secret 提交到 Git

**设计依据**：`部署架构.md` §3；根 `AGENTS.md` §4；`.gitignore` 已有 `.env.*` / `*.pem` / `*.key` / `secrets/` 规则。

**检查方法**：Secret Scanner（提交前扫描）+ 人工审查。

**当前检查状态**：`MANUAL`（无 Secret Scanner；仅 `.gitignore` 有粗粒度规则）。

---

### AI-RULE-OPS-003（MUST / ERROR）— 数据库迁移必须具备版本记录

**设计依据**：`DB-013`；`ARCH-010` §5.3「数据库迁移」；`database/README.md`。

**检查方法**：Migration 检查（`database/scripts/check_ddl.py`：migrations 文件命名规范 / 与 ddl 表集合一致 / rollback 覆盖）。

**当前检查状态**：`IMPLEMENTED`（`check_ddl.py` 的 migrations / rollback / M6 门禁）——但 **Flyway 引擎版本待 M0.1 锁定**（`DB-013` 记录）。

---

### AI-RULE-OPS-004（MUST / ERROR）— 生产发布必须执行质量门禁

**设计依据**：`部署架构.md` §5「CI 与真实环境」；`ARCH-010`；`docs/12-AI-Agent开发规范/AI-Agent开发规范.md` §6。

**检查方法**：CI/CD（流水线必须跑 testcases / contracts / ddl / docs 四类校验；缺环境标 BLOCKED 不得 PASS）。

**当前检查状态**：`MANUAL`（无 CI 流水线；`scripts/verify.py` 仍是旧 backend/Maven，需 M0.1 修复）。

---

### AI-RULE-OPS-005（MUST / ERROR）— 关键操作必须具备 TraceId 和可审计记录

**设计依据**：`ARCH-009`（三层观测体系）；`安全设计.md` §6；`docs/06-数据库设计/DB-008`（`ai_audit_log`）；`CONTRACT-015` §4「Trace」。

**检查方法**：集成测试（关键操作必须有 traceId 与审计记录）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-OPS-006（MUST / ERROR）— 监控必须覆盖服务健康、错误率、延迟和资源使用

**设计依据**：`ARCH-009`；`ARCH-010`；`docs/06-数据库设计/DB-015`（运营监控告警与通知数据库设计）。

**检查方法**：监控检查（四类指标覆盖）。

**当前检查状态**：`MANUAL`（无监控部署）。

---

### AI-RULE-OPS-007（MUST / ERROR）— 部署必须具备回滚和故障恢复方案

**设计依据**：`ARCH-010`（RPO/RTO）；`部署架构.md` §4「故障与恢复」；`DB-013` §7「回滚三档」。

**检查方法**：发布验收（回滚脚本 + 演练记录）。

**当前检查状态**：`MANUAL`（数据库层有 `database/*/rollback/` 反向脚本；**应用层回滚方案未建**）。

---

### AI-RULE-OPS-008（MUST NOT / BLOCKER）— 不得将本地开发环境通过当作生产部署验收

**设计依据**：`README.md`「本轮完成文档架构升级…没有启动服务」；`版本基线.md` §2；`部署架构.md` §6「交付前检查」。

**检查方法**：部署验收（必须在目标环境验证；本地开发通过不得写成生产验收）。

**当前检查状态**：`MANUAL`。

---

## 附：检查状态汇总

| 规则 | 当前检查状态 |
|---|---|
| OPS-003 | `IMPLEMENTED`（`check_ddl.py` 迁移/回滚门禁；Flyway 版本待 M0.1） |
| OPS-001、OPS-002、OPS-004 ~ OPS-008 | `MANUAL` |

**可复跑命令**：`python database/scripts/check_ddl.py`（migrations / rollback 覆盖）。