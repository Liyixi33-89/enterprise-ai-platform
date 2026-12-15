# ADR-205：配置冻结与运行 Manifest 发布校验决策

| 项目 | 内容 |
|---|---|
| ADR 编号 | ADR-205 |
| 文档名称 | 配置冻结与运行 Manifest 发布校验决策 |
| 所属项目 | 企业级 AI Agent / RAG Platform |
| 架构基线 | V2.0-DUAL |
| 文档治理版本 | V3.0 |
| 决策状态 | `CONFIRMED`（架构原则） |
| 文档状态 | `DRAFT` |
| 实现状态 | `NOT_VERIFIED` |
| 验收状态 | `NOT_ACCEPTED` |
| ADR 生命周期 | `OPEN` |
| 建立日期 | 2026-12-15 |

本 ADR 承接 ADR-201/203/206/208，确定「Java 冻结配置 → Python Validate 回执绑定 Hash → Java 发布 → Run 创建时冻结 Manifest」这一核心决策，并明确**配置冻结不冻结权限**的边界。

> **依据来源声明**：本 ADR 的全部规范依据均来自 Enterprise AI Agent / RAG Platform 自身文档，见 §1.2 证据链。
>
> **本 ADR 解决的建档缺口**：`DOC-001` §3.3 长期将 ADR-205 标记为 ❌ 未建档；`DEP-PRD-012` 已登记「`PRD-03` §10.3 双 Hash 结构 → ADR-205（未建档）」为 `OPEN` 并注明「ADR-205 建档时需覆盖」。**本 ADR 即该缺口的正式关闭。**

---

## 1. 决策背景

### 1.1 问题陈述

平台存在以下结构性矛盾：

1. **Java 管理配置，Python 才掌握执行能力。** Java 无法自行判断某份 Agent/Workflow 配置在 Python 侧是否真能执行。
2. **配置会被并发修改。** 若发布时校验的内容与最终发布的内容不是同一份，校验形同虚设。
3. **运行期间配置会继续变更。** 若不冻结，同一个 Run 在不同时刻可能使用不同配置，导致结果不可复现。
4. **权限会随时变更。** 若把权限一并冻结，撤权将对该 Run 永久失效——这是越权窗口。
5. **秘密绝不能进入配置快照。** Provider Key 一旦进入 Manifest/Checkpoint/事件，泄漏面呈指数级扩大。

### 1.2 证据链（本项目唯一来源）

| 层级 | 文件 | 本 ADR 采用的内容 | 该文件的既有程度 |
|---|---|---|---|
| **主契约（需求）** | `01-产品需求/PRD-03-Prompt模板与版本管理需求.md` §10.3 / §12 | **双 Hash 双层职责 + 六条规则**；Run Manifest 记录项；冻结 8 条规则；动态授权与冻结分离 | ✅ **已有且明确**（2026-12-14 补充） |
| **主契约（需求）** | `01-产品需求/PRD-15-平台配置版本发布与环境管理需求.md` | 配置版本、发布、环境管理需求 | ✅ 已有 |
| **数据契约** | `06-数据库设计/数据字典.md` §2 | `ai_*_version` 表与 `hash`/`definition_hash`/`validation_receipt`；`platform_task.manifest_hash`；`engine_execution.manifest_json`/`hash`；`engine_inbox`「同 command 不同 hash 拒绝」 | ✅ **字段与约束已有**，无 Manifest Schema 版本枚举 |
| **接口契约** | `07-接口与事件契约/API契约.md` §3 §4 | `POST /internal/v1/definitions/validate`（返回 `valid/errors/engineProtocolVersion/receiptHash/expiry`）；`POST /api/v1/{resource}/{id}/publish`（**先 Python validate 同 hash 回执，再 CAS 发布**） | ✅ **已有**，非机器可校验 Schema |
| **授权约束** | `02-系统架构/ADR/ADR-206-mTLS服务身份与短期Delegation授权上下文设计.md` §8.1/§8.1.1 | `auth_epoch`/`permission_epoch` 双 Epoch；Delegation 字段 | ✅ `CONFIRMED` |
| **架构细化** | `02-系统架构/ARCH-013-配置版本与运行Manifest架构设计.md` | Canonical JSON、依赖解析、Receipt 绑定 6 条件、竞态处置、Manifest Hash 边界、恢复兼容 | ✅ V1.0-DRAFT（本 ADR 为其**决策层收敛**） |
| **消息可靠性** | `02-系统架构/ADR/ADR-208-PlatformTask与Outbox可靠消息投递设计.md` | Outbox/Inbox 归属、幂等、Lease/Fencing | ✅ `CONFIRMED` |
| **架构约束** | `02-系统架构/Java-Python职责边界.md` §5 | Java 管配置、Python 管执行；Python 预检查不是新的配置真源 | ✅ 已有 |
| **验收依据** | `10-测试与验收/测试验收矩阵.md` | 配置版本、Manifest、恢复用例 | 场景已有，未形成可执行用例 |

**必须明确的两项缺口**（详见 §12）：本 ADR 冻结的 **Manifest Schema 版本兼容策略** 与 **Validate Receipt 有效期数值**，在上述来源中均只有定性要求、无定量结论，属本 ADR 提出并留待决策项。

### 1.3 关联决策

- ADR-201：Java Platform 与 Python AI Engine 权威职责边界
- ADR-203：PostgreSQL 双数据库、独立账号与 pgvector 数据隔离
- ADR-206：mTLS 服务身份与短期 Delegation 授权上下文
- ADR-208：Platform Task、Outbox、Inbox 与可靠消息投递

---

## 2. 核心决策（5 条，逐条可裁定）

> 以下 5 条是本 ADR 的**全部决策内容**。ARCH-013 的全部机制性细节（Canonical JSON 算法、竞态处置流程等）都是这 5 条的展开，不是新增决策。

### 决策 1：配置版本内容不可变，发布指针可变

**裁定**：配置对象（`ai_agent_config` 等）可编辑；**版本内容（`ai_agent_version` 等）一经创建即不可变**；`published_version_id` 是**可变管理元数据**。

**禁止**：
- 修改已发布版本的 JSON 内容、依赖引用、Tool Schema、模型约束、资源绑定、Prompt 正文、执行预算、版本 Hash。
- 复用同一版本号表示不同内容。

**理由**：版本不可变是「校验结果可绑定」与「历史 Run 可复现」的唯一前提。若允许原地改，则任何 Hash 校验都可被绕过。

**影响**：回滚只能「回切发布指针」或「基于历史版本创建新版本」，不能改写历史。变更须创建新版本。

**依据**：`PRD-03` §10.4「版本发布后不允许修改…任何行为变更都必须创建新版本」。

### 决策 2：双层 Hash，外层包含内层（非并列）

**裁定**：

| Hash | 覆盖范围 | 不含 |
|---|---|---|
| **Config Hash**（各类 `*_version.hash` / `definition_hash`） | 配置内容本身（模板正文、变量 Schema、默认值、Template Engine Version） | Model Version、预算、秘密、运行时输入、RAG 检索结果 |
| **Run Manifest Hash** | **包含** Config Hash + Model Version ID + 参数配置 + 预算策略版本 + 其他冻结配置 | **用户授权**、运行时输入、RAG 检索结果、秘密 |

**关键**：**Run Manifest Hash 包含 Config Hash，后者是前者的组成部分，不是并列关系。**

**理由**：若做成并列，Prompt 内容变更无法反映到 Manifest Hash，配置替换将无法被检出。

**影响**：
- 多 Prompt 的 Run 必须记录**每个 Prompt 的独立版本引用**。
- Python 收到配置快照后**必须验证对应 Hash**。
- Model Version 自身的 Hash 由 `PRD-02` 管理，本 ADR 与 Manifest 均**不重复定义**。

**依据**：`PRD-03` §10.3.1 职责表 + §10.3.2 六条规则 + §10.3.4「`Run Manifest Hash` **包含** `Prompt Config Hash`」。

### 决策 3：发布前必须由 Python 校验，回执必须绑定 Hash

**裁定**：Java 发布配置前**必须**调用 Python Validate；**只有回执与目标版本完全一致时才允许发布**。

**发布放行的 6 个必要条件（全部满足）**：

```
receipt.config_version_id == target.version_id
receipt.content_hash      == target.content_hash
receipt.dependency_hash   == target.dependency_hash
receipt.validation_status == PASS
receipt.schema_version    == target.schema_version
receipt.expires_at        >  now
```

外加：回执签发主体可信、回执未被撤销或失效。

**Python Validate 不得做的事**：创建配置版本、修改配置内容、发布配置、授予用户权限、签发审批、生成新业务配置版本。

**理由**：Java 管理配置但不掌握执行能力。Python 是唯一能判断「这份配置在引擎侧是否可执行」的一方；但 Python **不能因此成为配置权威**——它只出回执，不做决策。

**影响**：
- **旧 Hash 的回执不能发布新内容**（这是最常见的绕过尝试）。
- **过期回执不能发布**。
- Python **不得自行发布** Java 配置。

**依据**：`PRD-03` §10.3.2 规则 6；`API契约` §3 `definitions/validate`；`API契约` §2 `publish`「先 Python validate 同 hash 回执，再 CAS 发布」。

### 决策 4：Run 创建时冻结 Manifest，执行中不重读最新配置

**裁定**：Manifest 在 **Run 创建时**生成并保存为权威快照；Python 执行全程使用该 Manifest，**不得在任意节点重新读取最新配置**。

**Manifest 必须包含**：运行标识、租户与主体绑定、入口版本（Agent/Workflow）、依赖配置版本集合、资源绑定（含 Generation）、配置内容 Hash、模型路由约束、执行预算、绝对 Deadline、运行时能力要求、Manifest Schema Version。

**Manifest 不得包含**：Provider API Key、数据库密码、永久 Token、用户可构造的授权角色、未授权 Tool、未批准资源范围、**需要动态复查的最终授权结论**。

**恢复规则**：恢复**必须使用原 Manifest**。禁止「旧 Checkpoint + 读取最新配置 → 继续执行」。

**理由**：不冻结则同一 Run 不可复现；不禁止重读则冻结形同虚设。

**影响**：
- 配置变更对已有 Run **不生效**（这是设计意图，不是缺陷）。
- Checkpoint **不能替代 Manifest**。
- 多 Prompt 时必须记录每个独立版本。

**依据**：`PRD-03` §12.2/§12.3（冻结 8 条，含「断点恢复不能自动读取最新 Prompt」「Workflow 节点恢复必须沿用原 Run Manifest」）。

### 决策 5：配置冻结 ≠ 权限冻结（本 ADR 最关键的一条）

**裁定**：Manifest **冻结执行配置**，**不冻结授权结论**。运行期间必须在关键节点重新检查当前授权。

**Manifest 冻结**：Agent/Prompt/Tool/Model/Workflow/Routing Policy Version、执行预算、资源绑定版本、索引 Generation、执行参数与约束。

**Manifest 不冻结**：用户当前是否有效、租户是否被禁用、当前 ACL、当前文档访问权限、Tool 是否被紧急禁用、审批是否有效、Provider Key 是否已禁用、资源是否被撤销、网络出口策略是否仍允许。

**必须复查的节点**（10 项，真源 `ARCH-007` §6.2）：Run 开始前、每次受保护 Tool 调用前、每次访问 KB/私有资源前、高风险审批消费前、Checkpoint 恢复前、运行结果输出前、受保护资源范围变化时等。

**授权失效机制**：**双 Epoch**（`auth_epoch` 资源侧 / `permission_epoch` 主体侧），**不得合并为单一 epoch**。任一不一致即拒绝并要求重新授权。

**授权服务不可用**：受保护动作**失败关闭（Fail Closed）**，不得使用长期缓存放行。

**理由**：这是安全与可用性的分界。若冻结权限，则撤权对在途 Run 永久失效——`ADR-206` §8.1.1 原话「**这是越权窗口，不是性能问题**」。

**影响**：长任务必须支持**续期/重新授权**，续期**不等于**自动继承原权限。

**依据**：`PRD-03` §12.4 原文「**配置冻结不等于授权永久有效**」；`ADR-206` §8.1.1；`ARCH-007` §7。

---

## 3. 决策与既有真源的对应关系

| 本 ADR 决策 | 已有真源（不需重复定义） | 本 ADR 的角色 |
|---|---|---|
| 决策 1 版本不可变 | `PRD-03` §10.4 | **收敛为决策条款** |
| 决策 2 双 Hash | `PRD-03` §10.3.1/§10.3.2 | **收敛为决策条款**（`DEP-PRD-012` 关闭） |
| 决策 3 Validate 回执绑定 | `API契约` §2/§3 + `PRD-03` §10.3.2 规则 6 | **收敛为 6 个必要条件** |
| 决策 4 Manifest 冻结 | `PRD-03` §12.2/§12.3 | **收敛为决策条款** |
| 决策 5 冻结 ≠ 授权冻结 | `PRD-03` §12.4 + `ADR-206` §8.1.1 + `ARCH-007` §7 | **收敛为决策条款** |
| 机制细节（Canonical JSON / 竞态 / 依赖解析 / 恢复兼容） | **`ARCH-013`** | **本 ADR 不重复**，指向 ARCH-013 |

---

## 4. 发布流程（决策 1+2+3 的合成时序）

```
DRAFT（可编辑）
   ↓ 创建不可变版本
Immutable Version（内容冻结，计算 Config Hash）
   ↓ 解析依赖版本 + 依赖集合 Hash
Resolve Dependencies
   ↓
Python Validate（提交 version_id + content_hash + dependency_hash）
   ↓ 返回 Receipt（绑定上述三者 + schema_version + expires_at）
Verify Receipt（6 条件全满足）
   ↓
Java 权限 / 审批检查
   ↓
Publish Transaction（本地事务：状态 + 发布指针 + 审计 + Outbox）
   ↓
PUBLISHED
```

**发布事务必须在 Java 单一本地事务内完成**，不得跨库（`ADR-203`）。Python Validate 是**远程能力检查**，不参与 Java 事务。

**竞态处置**（决策 1 已使「校验后内容被改」不可能）：
1. 发布请求绑定明确 `version_id` + `content_hash`。
2. 发布时**再次核对**版本 Hash。
3. 发布事务内校验回执与目标版本完全一致。
4. 状态变更使用乐观锁（`If-Match`/`row_version`）。
5. 任何不一致**拒绝发布**。

> 残余竞态只剩「回执过期」与「发布指针并发」，由 1-4 覆盖。

---

## 5. Run 创建流程（决策 4 的合成时序）

```
BEGIN（platform_db 本地事务）
  1. 验证调用者身份
  2. 校验租户与资源授权
  3. 解析已发布配置版本
  4. 解析全部依赖版本（禁止 latest）
  5. 构建不可变 Manifest（计算 Manifest Hash）
  6. 持久化 Manifest
  7. 创建 Platform Task / Run 控制记录
  8. 写入命令 Outbox
COMMIT
   ↓ MQ（至少一次）
Python 消费（10 项验证）
  1. 服务身份（mTLS）  2. Delegation  3. Tenant/Run 绑定
  4. Manifest Hash     5. Manifest Schema  6. 引擎能力
  7. Deadline          8. 当前授权      9. 建立本地执行记录
  10. 进入执行状态机
   ↓
执行（全程使用原 Manifest）
```

**任一关键验证失败，不得开始执行。**

**依据**：`ADR-208`（Outbox 同事务 + 幂等）；`ARCH-013` §13。

---

## 6. 秘密隔离（决策 4 的强制约束）

**Provider Key 不得进入**：Manifest、Checkpoint、MQ 事件、SSE、日志、Trace、API 响应、错误消息、Prompt、模型上下文。

**正确形态**：Manifest 只保存 `secret_ref`（受控引用标识，非 Key 本身、非可兑换永久凭据的令牌）。

**Python 获取方式**：短期 Secret Lease，绑定 `tenant_id`/`run_id`/`provider_id`/`model_version_id`/`purpose`/`expires_at`。

**使用规则**：只在 Adapter 调用范围内使用；不写库/日志/MQ/Checkpoint；**不得缓存为长期共享 Key**；Key 禁用后不得获取新租约。

**依据**：`PRD-03` §「禁止保存秘密位置」；`API契约` §4 `secret-leases`（响应 `no-store`）。

---

## 7. 状态机归属（决策 1 的配套）

| 状态机 | 状态集 | Owner |
|---|---|---|
| **配置版本** | `DRAFT` / `VALIDATING` / `VALIDATION_FAILED` / `VALIDATED` / `PUBLISHED` / `DEPRECATED` / `REVOKED`（7 态） | `ARCH-013` §2.2 → 已登记 `SPEC-STATE-001` §4.1 #19 |
| **Platform Task** | 13 态 | `ADR-208` §5.1 → `SPEC-STATE-001` #2 |
| **Python Execution** | 9 态 | `ADR-208` §5.2 → `SPEC-STATE-001` #3 |

**配置版本状态的终态是 `REVOKED` / `DEPRECATED`，不是 `DELETED`**——版本是审计证据，撤销后仍需可追溯（`SPEC-STATE-001` §4.3 规则 12）。

---

## 8. 后果分析

### 8.1 正面后果

| 后果 | 说明 |
|---|---|
| **运行可复现** | 任何 Run 可回答「用了哪些配置版本、依赖哪些资源、什么预算」 |
| **校验不可绕过** | Hash 绑定 + 版本不可变 + 发布事务复核，三重保证 |
| **撤权即时生效** | 双 Epoch 使旧授权失效，不依赖 Token 自然过期 |
| **秘密零泄漏面** | Key 不进 Manifest/Checkpoint/事件 |
| **回滚安全** | 回切指针不破坏历史，不需 DB 迁移 |

### 8.2 负面后果与缓解

| 负面后果 | 缓解 |
|---|---|
| 配置变更对在途 Run 不生效（可能违反运营直觉） | 属**设计意图**；如需生效须创建新 Run，不做隐式替换 |
| 长任务需频繁重新授权，可能中断执行 | 续期机制（`ARCH-013` §8.2）；且这是安全换来的成本 |
| Validate 引入跨服务调用，发布链路变长 | 回执有效期 + 缓存；仅在发布时调用，不在每次 Run 调用 |
| 历史版本永久保留，存储增长 | 生命周期策略（`ARCH-009` §16）；`DEPRECATED` 允许归档 |

### 8.3 不采用的替代方案

| 方案 | 不采用原因 |
|---|---|
| **Python 自行决定配置** | 违反 `ADR-201` Java 是配置唯一权威 |
| **不冻结、每次读最新** | 运行不可复现；同一 Run 结果不确定 |
| **冻结权限** | 撤权对在途 Run 永久失效——**越权窗口**（`ADR-206` §8.1.1） |
| **只用一个 Hash** | 无法区分「配置变了」与「依赖变了」，定位失效 |
| **Java 自行校验执行能力** | Java 不掌握 Python 引擎能力，校验不可信 |
| **Key 放进 Manifest 简化传递** | 泄漏面从单点扩到 Manifest/Checkpoint/事件/日志全链路 |
| **版本原地可改** | 任何 Hash 校验都可被绕过 |

---

## 9. 验收标准

| 编号 | 验收项 | 通过条件 |
|---|---|---|
| ADR205-001 | 版本不可变 | 已发布版本正文无法被原地修改 |
| ADR205-002 | 版本号唯一 | 并发分配不重复；同一版本号不表示不同内容 |
| ADR205-003 | 双 Hash 包含关系 | Run Manifest Hash **包含** Config Hash，可验证 |
| ADR205-004 | Config Hash 边界 | 不含 Model Version、预算、秘密、运行时输入 |
| ADR205-005 | Manifest Hash 边界 | 不含用户授权、RAG 检索结果、秘密 |
| ADR205-006 | 多 Prompt | 多 Prompt 的 Run 记录每个独立版本引用 |
| ADR205-007 | 发布前校验 | Java 发布必调 Python Validate |
| ADR205-008 | 回执六条件 | 6 条件任一不满足即拒绝发布 |
| ADR205-009 | 旧 Hash 回执 | 旧 Hash 回执不能发布新内容 |
| ADR205-010 | 过期回执 | 过期回执不能发布 |
| ADR205-011 | Python 无发布权 | Python 不能自行发布 Java 配置 |
| ADR205-012 | Manifest 冻结 | Run 创建时冻结，执行中不重读最新配置 |
| ADR205-013 | 恢复用原 Manifest | 恢复不读取最新配置 |
| ADR205-014 | 禁止 latest | `latest` 不能进入正式 Manifest |
| ADR205-015 | 冻结≠授权冻结 | 用户撤权后后续受保护动作被拒绝 |
| ADR205-016 | 双 Epoch | `auth_epoch` 与 `permission_epoch` 分别生效 |
| ADR205-017 | Fail Closed | 授权服务不可用时受保护动作拒绝 |
| ADR205-018 | 秘密隔离 | Key 不进入 Manifest/Checkpoint/MQ/SSE/日志 |
| ADR205-019 | 发布事务本地化 | 不跨库事务；Validate 不参与 Java 事务 |
| ADR205-020 | 发布/运行事实分离 | 配置发布事实属 Java Outbox；执行事实属 Python Outbox |

---

## 10. 实施边界

| 阶段 | 交付 | 前置 |
|---|---|---|
| **M0** | Canonical JSON 与 Hash 测试；Manifest Schema 定稿；Runtime Capability Version | — |
| **M1** | Java 配置版本中心（草稿/并发/不可变版本/依赖解析/发布指针/审计/撤回回滚） | 本 ADR 冻结 |
| **M2** | Python Validate API + Receipt + 发布竞态测试 | M0 |
| **M3** | Manifest 运行闭环（生成/持久化/验证/追溯/幂等） | M1 + M2 |
| **M4** | Checkpoint 绑定 Manifest + 恢复动态授权 + 秘密租约 + Runtime 兼容 | M3 |

> 本 ADR 定义**决策**，机制细节与验收项以 `ARCH-013` 为准（49 项 CONFIG-001~049）。

---

## 11. 与 ARCH-013 的分工

| 维度 | ADR-205（本文件） | ARCH-013 |
|---|---|---|
| **性质** | 单点决策记录（「为什么这样定」） | 架构设计（「整体怎么组织」） |
| **内容** | 5 条决策 + 后果 + 替代方案 | 概念边界、机制细节、字段模型、49 项验收 |
| **稳定性** | 决策级，变更需走 ADR 修订流程 | 设计级，可随实现细化调整 |
| **读者** | 架构评审、决策追溯 | 实现者、测试者 |

> **二者不重复定义同一内容**：本 ADR 的 5 条决策是 ARCH-013 的**上层收敛**；ARCH-013 的机制是这 5 条的**下层展开**。若二者冲突，**以本 ADR 的决策为准**（决策优先于设计）。

---

## 12. 待决事项（本 ADR 未冻结）

| 编号 | 事项 | 现状 | 关联 |
|---|---|---|---|
| `CONFIG-DEC-001` | 配置 Hash 算法 | 建议 SHA-256，未冻结 | `ARCH-013` §22 |
| `CONFIG-DEC-002` | Canonical JSON 规范化标准 | 建议明确可测试规则，未冻结 | 同上 |
| `CONFIG-DEC-003` | **Manifest Schema 版本兼容策略** | **本 ADR 未冻结**（§1.2 缺口 1） | 同上 |
| `CONFIG-DEC-004` | **Validate Receipt 有效期数值** | **本 ADR 未冻结**（§1.2 缺口 2） | 同上 |
| `CONFIG-DEC-005` | Manifest 存储方式 | Java 权威 / Python 副本，细节待定 | 同上 |
| `CONFIG-DEC-006` | 依赖集合 Hash 计算方法 | 确定性排序，细则待定 | 同上 |
| `CONFIG-DEC-007` | 配置撤销对在途 Run 的策略 | 分新/排队/运行中三档，细则待定 | 同上 |
| `CONFIG-DEC-008` | Runtime 兼容策略 | Capability/Schema 矩阵待定 | 同上 |
| `CONFIG-DEC-013` | Hash 字段命名统一 | `definition_hash` vs `hash` 是否统一（需 DB 迁移） | `DEP-ARCH-048` |

> 上述事项**不因本 ADR 存在而被视为已决定**。

---

## 13. 变更记录

| 版本 | 日期 | 内容 | 状态 |
|---|---|---|---|
| **V1.0** | 2026-12-15 | **建档**（关闭 `DEP-ARCH-047` + `DEP-PRD-012`）：5 条核心决策（版本不可变 / 双 Hash 包含关系 / Validate 回执绑定 6 条件 / Manifest 冻结 / 冻结≠授权冻结）；后果分析与 6 个不采用替代方案；20 项验收；明确与 `ARCH-013` 的分工（决策 vs 设计）；登记 9 项待决 | `DRAFT` |

---

**文档状态：`DRAFT`。决策状态 `CONFIRMED`（架构原则），实现状态 `NOT_VERIFIED`。本 ADR 定义目标决策，不代表数据库表、API、服务或校验机制已经实现并通过生产验收。**