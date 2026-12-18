# 09-rag-data —— RAG 与数据生命周期规则（DATA）

| 属性 | 内容 |
|---|---|
| 规则域 | `DATA`（RAG、生命周期、Usage 计量） |
| 规则数量 | **22 条**（`AI-RULE-DATA-001` ~ `AI-RULE-DATA-022`） |
| 注册表 | `.ai/governance/AI-GOV-001-开发约束规则清单.md` |
| 版本 | V1.0-DRAFT |
| 建立日期 | 2026-12-17 |

> ⚠️ **当前事实**：RAG 原型存在「后置 ACL 过滤」等缺口（`README.md`「当前真实状态」/ `现状与迁移.md`）。
> 全部 DATA 规则为 `MANUAL`（无 pgvector 真实查询测试、无固定评测集）。

---

## 0. 权威基线（只读引用）

| 主题 | 唯一真源 |
|---|---|
| RAG 与文档处理 | `docs/05-Python-AI架构/RAG与文档处理设计.md`（§4「检索权限是强制条件」、§5「Context 与引用」、§6「质量与验收」） |
| RAG 契约 | `CONTRACT-012`（RAG 检索证据引用与上下文安全契约） |
| RAG 数据库 | `docs/06-数据库设计/DB-010-RAG-Chunk-Embedding与Generation数据库设计.md` |
| 数据隔离 | `docs/02-系统架构/ARCH-007` |
| 生命周期 | `ARCH-012`；`CONTRACT-011`；`docs/06-数据库设计/DB-012` |
| Usage / 账本 | `ARCH-009`（Usage 双层模型）；`docs/10-测试与验收/评估与治理设计.md`；`CONTRACT-009` |
| 状态机 | `SPEC-STATE-001` |

---

## 12.1 RAG

### AI-RULE-DATA-001（MUST / BLOCKER）— RAG 检索必须在 ANN 前应用 Tenant 和 ACL 过滤

**设计依据**：`RAG与文档处理设计.md` §4「检索权限是强制条件」；`ARCH-007` §2.4「五种隔离层次」；根 `AGENTS.md` §4「ACL 在召回前过滤」；`ADR-210`（见 `架构决策记录.md`）。

**检查方法**：检索集成测试（ANN 前过滤）+ 反例（ANN 后才过滤必须 FAIL——检索集成测试）。

**当前检查状态**：`PARTIAL`（已修复：`InMemoryVectorStore.search(..., principal=)` 在**召回前**做 `visible_to` 过滤，`RagEngine.retrieve` 传入 principal 并保留输出前二次校验（DATA-004）；`tests/security/test_negative_security.py` 后置 ACL 反例转正式断言；⚠️ 无 pgvector 真实 ANN 测试）。

---

### AI-RULE-DATA-002（MUST / ERROR）— 必须绑定有效 Generation 和 Document Version

**设计依据**：`RAG与文档处理设计.md` §2「切分与版本」；`DB-010`；`ARCH-012`。

**检查方法**：检索测试（检索必须绑定有效 generation / document version）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-DATA-003（MUST NOT / BLOCKER）— 不得因为召回不足而放宽权限过滤

**设计依据**：`RAG与文档处理设计.md` §4；`ADRS`（ADR-210「召回不足不放宽授权」）；`ARCH-007`。

**检查方法**：安全反例（低召回场景下不得放宽 ACL）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-DATA-004（MUST / BLOCKER）— 输出前必须重新验证证据访问权限

**设计依据**：`RAG与文档处理设计.md` §4、§5；`ARCH-007`；`ADR-210`「ACL 在 ANN 前且输出前复查」。

**检查方法**：安全集成测试（输出前权限复查）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-DATA-005（MUST / ERROR）— 引用必须来自真实 Evidence Map

**设计依据**：`RAG与文档处理设计.md` §5「Context 与引用」；`CONTRACT-012`；根 `AGENTS.md` §5「引用来自真实证据 map，不由模型创建来源」。

**检查方法**：引用测试（引用 ID 必须存在于 Evidence Map）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-DATA-006（MUST NOT / ERROR）— 模型不得自行创建不存在的 Evidence ID

**设计依据**：`RAG与文档处理设计.md` §5；`CONTRACT-012`。

**检查方法**：反例测试（模型编造 Evidence ID 必须被拒）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-DATA-007（MUST / ERROR）— 原始 Locator 必须可追溯到实际文档位置

**设计依据**：`RAG与文档处理设计.md` §5；`CONTRACT-012`；`DB-010`。

**检查方法**：数据测试（Locator 可还原到实际文档位置）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-DATA-008（MUST / ERROR）— 未检索到充分证据时必须允许返回证据不足

**设计依据**：`RAG与文档处理设计.md` §4、§6；`DEC-RAG-001`。

**检查方法**：评测测试（固定评测集验证「证据不足」可返回）。

**当前检查状态**：`MANUAL`。

---

## 12.2 生命周期

### AI-RULE-DATA-009（MUST / BLOCKER）— 文档进入 DELETING 后必须立即撤销访问能力

**设计依据**：`Java-Python职责边界.md` §5「Java 文档 DELETING 立即阻止授权/检索可见集合」；`ARCH-012`；`CONTRACT-011`。

**检查方法**：集成测试（DELETING 状态立即不可检索/不可访问）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-DATA-010（MUST / ERROR）— Python 清理成功后必须发送删除 ACK

**设计依据**：`Java-Python职责边界.md` §5「Python 异步清向量/chunk/对象相关产物，按 commandId 幂等 ACK」；`ARCH-012`；`CONTRACT-011`。

**检查方法**：事件测试（ACK 必须发出且幂等）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-DATA-011（MUST / ERROR）— Java 收到有效 ACK 后才可以完成最终删除状态

**设计依据**：`Java-Python职责边界.md` §5「Java 收 ACK 才最终 DELETED；清理失败保留待办」；`ARCH-012`。

**检查方法**：状态测试（无 ACK 不得置 DELETED）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-DATA-012（MUST / ERROR）— Generation 必须先构建并验证，再由 Java 控制面激活

**设计依据**：`Java-Python职责边界.md` §5「新 Embedding profile/维度或切片策略生成新索引 generation，Python 构建核验后报告 READY，Java 控制面决定激活元数据指针」；`ARCH-012`。

**检查方法**：流程测试（未 READY 不得激活）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-DATA-013（MUST NOT / BLOCKER）— 未 READY 或未激活的 Generation 不得参与检索

**设计依据**：`Java-Python职责边界.md` §5「用 generation 与授权前置白名单阻止双活/未就绪数据」；`DB-010`。

**检查方法**：负例测试（未 READY generation 检索必须为空/拒绝）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-DATA-014（MUST / ERROR）— Memory 必须具备用户和租户范围隔离

**设计依据**：`docs/05-Python-AI架构/Agent工具与记忆设计.md` §5「Memory 与会话」；`ARCH-007`；`ARCH-003` §13。

**检查方法**：安全集成测试（跨用户/跨租户记忆不可见）。

**当前检查状态**：`MANUAL`。

---

## 12.3 Usage 与计量

### AI-RULE-DATA-015（MUST / BLOCKER）— Java 是唯一 Usage 账本

**设计依据**：`Java-Python职责边界.md` §1（Billing 行）、§3；`ARCH-009`；`CONTRACT-009`（Usage 计量 Token 消耗与成本归集契约）。

**检查方法**：数据一致性测试 + 架构检查（无第二账本）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-DATA-016（MUST / ERROR）— Python 必须逐 Provider Attempt 上报原始计量事实

**设计依据**：`Java-Python职责边界.md` §1「Python：逐 attempt 上报 Provider/估算/未知 usage」；`ARCH-003` §6；`CONTRACT-009`。

**检查方法**：事件测试（逐 attempt 上报；字段完整）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-DATA-017（MUST NOT / BLOCKER）— Python 不得建立第二套独立业务计费账本

**设计依据**：`Java-Python职责边界.md` §1、§6；`ARCH-003`；`ARCH-009`。

**检查方法**：架构检查 + 代码审查。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-DATA-018（MUST / ERROR）— callId 与 attemptNo 必须能够唯一识别实际调用尝试

**设计依据**：`CONTRACT-009`；`ARCH-003` §6；`DB-009`（Python AI Engine 执行数据库设计）。

**检查方法**：唯一索引测试（`callId + attemptNo` 唯一约束）。

**当前检查状态**：`MANUAL`（DDL 侧未针对该唯一约束做自动化门禁）。

---

### AI-RULE-DATA-019（MUST / BLOCKER）— 未知 Token 或成本不得记为 0

**设计依据**：`数据字典.md` §1「usage 未知字段 NULL，不以 0 代表未知」；`Java-Python职责边界.md` §1；`ARCH-009`。

**检查方法**：数据测试（未知必须 NULL，不是 0）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-DATA-020（MUST / ERROR）— Usage 重复事件必须幂等处理

**设计依据**：`CONTRACT-009`；`ARCH-009`；`ADR-208`（Outbox/Inbox 至少一次 + 去重）。

**检查方法**：并发/重复投递测试（重复事件只记一次）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-DATA-021（MUST / ERROR）— 多币种成本必须保留原始币种

**设计依据**：`数据字典.md` §1「金额用 NUMERIC(20,8)+currency」；`ARCH-009`；`CONTRACT-009`。

**检查方法**：数据测试（多币种分组保留原始币种）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-DATA-022（MUST / ERROR）— Pricing Snapshot 必须绑定明确版本

**设计依据**：`ARCH-009`；`CONTRACT-009`；`DB-008`（审批/Usage/计费/审计数据库设计）。

**检查方法**：账本测试（用量记录必须绑定 pricing snapshot 版本）。

**当前检查状态**：`MANUAL`。

---

## 附：检查状态汇总

| 规则 | 当前检查状态 |
|---|---|
| DATA-001 | `PARTIAL`（`search(..., principal=)` 召回前 ACL 过滤 + `retrieve` 二次校验；后置 ACL 反例转正式断言；无 pgvector ANN 真实测试） |
| DATA-002 ~ DATA-022 | `MANUAL`（无 pgvector 真实测试、无固定评测集、无 MQ 重复投递测试） |

**说明**：`DEC-RAG-001`（RAG 七项决策）与 `CONTRACT-012` 作为设计依据已存在；但设计已定 ≠ 已实现 ≠ 已验证。