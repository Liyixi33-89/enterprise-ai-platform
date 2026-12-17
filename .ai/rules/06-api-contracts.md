# 06-api-contracts —— API 与事件契约规则（API）

| 属性 | 内容 |
|---|---|
| 规则域 | `API`（API 与事件契约） |
| 规则数量 | **12 条**（`AI-RULE-API-001` ~ `AI-RULE-API-012`） |
| 注册表 | `.ai/governance/AI-GOV-001-开发约束规则清单.md` |
| 版本 | V1.0-DRAFT |
| 建立日期 | 2026-12-17 |
| 机器契约真源 | `contracts/`（仓库根，不在 docs 内） |

> ⚠️ 本域**已有部分自动化门禁**（`scripts/contracts/validate_contracts.py`，L2 语法 + L3 语义 + L4 兼容性政策 + 引用完整性）；
> 但「运行期契约测试 / E2E」类规则仍为 `MANUAL`。

---

## 0. 权威基线（只读引用）

| 主题 | 唯一真源 |
|---|---|
| API 设计规范 | `docs/07-接口与事件契约/API契约.md`（§1 公共规则、§2 Java 公网、§3 Java→Python 内部、§4 Python→Java 内部、§5 信任上下文、§6 SSE、§7 消息事件、§8 生成与兼容、§9 错误码） |
| 契约主文档 | `docs/07-接口与事件契约/CONTRACT-001` ~ `CONTRACT-015` |
| 契约产物映射 | `docs/07-接口与事件契约/CONTRACT-001-契约产物清单与目录映射.md` |
| 机器契约 | `contracts/openapi/`、`contracts/errors/`、`contracts/events/`、`contracts/security/`、`contracts/compatibility/` |
| 校验脚本 | `scripts/contracts/validate_contracts.py` |
| 兼容性政策 | `contracts/compatibility/*.yaml`（`breaking-change-policy` / `version-policy` / `compatibility-matrix` / `contract-consumers` / `deprecation-policy`） |

---

### AI-RULE-API-001（MUST / BLOCKER）— Java Public API 与 Python Internal API 必须明确分离

**设计依据**：`API契约.md` §1「公网只到 Java `/api/v1/**`；Python 内部 `/internal/v1/**`」；`ADR-204`（Java 公网入口与 Python 内部 API 边界，见 `架构决策记录.md`）；`ARCH-011`。

**检查方法**：OpenAPI 检查（`contracts/openapi/java-platform/public-v1.yaml` 与 `python-ai-engine/internal-v1.yaml` 路径前缀分离 `/api/v1` vs `/internal/v1`）。

**当前检查状态**：`PARTIAL`（`verify_contracts.py` 校验 OpenAPI servers 前缀与路径边界 + 反例 CV-001/CV-002；`validate_contracts.py` 校验公共 Schema 引用）。

---

### AI-RULE-API-002（MUST / BLOCKER）— 内部 API 必须校验服务身份

**设计依据**：`API契约.md` §3；`ADR-206`（mTLS 服务身份）；`ARCH-006` §2.2；`安全设计.md` §1。

**检查方法**：安全集成测试（无服务身份访问 `/internal/v1/**` 必须被拒）。

**当前检查状态**：`MANUAL`（无内部 API 实现；无安全集成测试）。

---

### AI-RULE-API-003（MUST / ERROR）— 请求和响应结构必须与正式 Schema 一致

**设计依据**：`API契约.md` §1、§8；`CONTRACT-002`（公共基础 Schema 与统一响应契约）；`contracts/openapi/common/`。

**检查方法**：JSON Schema 校验 + `validate_contracts.py`（L3 语义 + 引用完整性 + 双向 fixtures）。

**当前检查状态**：`IMPLEMENTED`（`scripts/contracts/validate_contracts.py`：Schema `$ref` 可解析、`examples` 自检、`compatibility/fixtures` 正/负用例执行）。

---

### AI-RULE-API-004（MUST NOT / BLOCKER）— 不得在未批准的情况下修改已发布接口字段语义

**设计依据**：`GOV-DOC-027` §8.6「API/事件契约变更门禁」；`contracts/compatibility/breaking-change-policy.yaml`；`CONTRACT-001` §4.5。

**检查方法**：OpenAPI Diff（对比 `contracts/compatibility/baseline/`）+ 人工审批记录。

**当前检查状态**：`MANUAL`（`contracts/compatibility/baseline/` 未建立；L4 演进 diff 未启用——已知缺陷）。

---

### AI-RULE-API-005（MUST / ERROR）— 破坏性 API 变更必须有版本和迁移方案

**设计依据**：`API契约.md` §8「生成与兼容」；`contracts/compatibility/version-policy.yaml`；`CONTRACT-002` §9。

**检查方法**：契约兼容检查（`validate_contracts.py` 的 L4 兼容性政策校验）+ 人工审查。

**当前检查状态**：`PARTIAL`（`validate_contracts.py` 校验兼容性政策文件自身完整性与 L4 规则；**演进 diff 未启用**，因为 baseline 未建）。

---

### AI-RULE-API-006（MUST / ERROR）— MQ 消息必须有稳定消息 ID 和幂等处理

**设计依据**：`API契约.md` §7「消息事件协议」；`ADR-208`；`ARCH-005`；`contracts/events/`。

**检查方法**：集成测试 + 事件 Schema 检查（消息必须含 `messageId` / `commandId` 等稳定标识）。

**当前检查状态**：`MANUAL`（无 MQ 实现；事件 Schema 已建但无幂等集成测试）。

---

### AI-RULE-API-007（MUST / BLOCKER）— Outbox/Inbox 必须支持至少一次投递和去重

**设计依据**：`ADR-208` §3、§4；`ARCH-005`；`Java-Python职责边界.md` §3；`docs/08-业务流程与状态机/核心业务流程.md`。

**检查方法**：故障注入测试（重复投递必须被去重；至少一次投递语义）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-API-008（MUST NOT / ERROR）— 不得宣称跨服务端到端 Exactly Once

**设计依据**：`ADR-208`；`架构决策记录.md` §2 ADR-208「至少一次/去重/对账，无跨库 exactly-once 承诺」；`Java-Python职责边界.md` §6。

**检查方法**：文档与代码审查（不得出现「端到端 exactly-once」的宣称）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-API-009（MUST / ERROR）— SSE 必须支持原 Run 事件重放

**设计依据**：`API契约.md` §6「SSE 封装与续传」；`ADR-212`（独立运行创建 POST 与事件 GET，SSE 重放原 run）；`ARCH-011`；`CONTRACT-001`。

**检查方法**：E2E（断线重连 + `Last-Event-ID` 重放）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-API-010（MUST NOT / BLOCKER）— SSE 断线不得自动创建新 Run

**设计依据**：`API契约.md` §6；`ADR-212`；根 `AGENTS.md` §3「SSE 断线不等于取消，重连观察原 runId，不重发任务」。

**检查方法**：E2E（断线重连不得出现新 runId）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-API-011（MUST / ERROR）— API 错误响应必须遵守统一错误契约

**设计依据**：`API契约.md` §1「错误 `{error:{code,message,details:{errors?:[...]}},traceId}`」；`CONTRACT-015`；`contracts/errors/error-response.schema.json`；`contracts/errors/error-catalog.yaml`。

**检查方法**：Contract Test（错误码必须来自 `error-catalog.yaml`）+ `validate_contracts.py`（错误码注册表校验：前缀策略、模块视图一致性、租户/安全/认证/成员错误码门禁）。

**当前检查状态**：`PARTIAL`（`verify_contracts.py` 校验 error-catalog↔模块视图双向覆盖 + 反例 CV-003；`validate_contracts.py` 校验注册表与响应 Schema；运行期 Contract Test 未建）。

---

### AI-RULE-API-012（MUST / BLOCKER）— 请求幂等键必须绑定租户、主体、操作和请求内容

**设计依据**：`API契约.md` §1「创建运行/任务/删除/审批消费用 Idempotency-Key 绑定 tenant/user/action/key+规范化请求 hash，同键不同内容 409」；`CONTRACT-002`。

**检查方法**：安全集成测试（同键不同内容必须 409；同键同内容必须幂等）。

**当前检查状态**：`MANUAL`。

---

## 契约变更必须完成的 6 步（`AI-GOV-001` §9，逐条对照）

| 步骤 | 当前可自动化程度 |
|---|---|
| 1. 修改唯一事实来源 | `validate_contracts.py` 校验机器契约；文档层 `verify_docs.py` |
| 2. 检查所有生产者和消费者 | `contracts/compatibility/contract-consumers.yaml`（登记存在；自动比对未建） |
| 3. 执行 Schema 校验 | ✅ `validate_contracts.py`（L2/L3） |
| 4. 执行兼容性 Diff | ⚠️ 政策已校验；**baseline 未建，演进 diff 未启用** |
| 5. 执行正例与负例测试 | ✅ `contracts/compatibility/fixtures/{positive,negative}/cases.yaml`（当前 30 条） |
| 6. 生成变更报告 | ⏳ `.ai/reports/` 未建 |

---

## 附：检查状态汇总

| 规则 | 当前检查状态 |
|---|---|
| API-003 | `IMPLEMENTED`（Schema + 引用 + 双向 fixture + `verify_contracts.py` CONTRACT-001 引用检查） |
| API-001、API-005、API-011 | `PARTIAL`（`verify_contracts.py` + 反例 CV-001 / CV-002 / CV-003；`validate_contracts.py` 公共 Schema） |
| API-002、API-004、API-006 ~ API-010、API-012 | `MANUAL` |

**可复跑命令**：`python scripts/contracts/validate_contracts.py`（当前：错误码 49 / 模块视图 13 / 安全契约 11 / 授权原因码 17 / Fixture 正 12 负 18）。