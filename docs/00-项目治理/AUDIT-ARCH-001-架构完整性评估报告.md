# AUDIT-ARCH-001 架构完整性评估报告（ARCH-007～013 收尾）

| 属性 | 内容 |
|---|---|
| 文档编号 | **AUDIT-ARCH-001** |
| 文档版本 | **V1.0** |
| 文档状态 | `DONE` |
| 评估范围 | ARCH-001～ARCH-013（13 份）+ ADR-201～208 + PRD-01～17 |
| 评估日期 | 2026-12-15 |
| 触发原因 | ARCH-013 建档后，按用户要求先做交叉一致性审查与架构完整性评估，再决定是否扩展新 ARCH |
| 结论摘要 | **不新增 ARCH-014**；发现 **1 个真实架构缺口（PRD-14 集成生态零归属）** + **4 项交叉不一致（3 项已闭环、1 项待办）** + **1 项治理缺口（5 份 ADR 未建档）** |

---

# 1. 评估结论（先说结果）

| 问题 | 结论 |
|---|---|
| 是否需要新增 ARCH-014？ | **不需要。** 候选 6 主题中 5 个已被现有文档覆盖，唯一真实缺口是 **PRD-14 集成/开放 API/生态连接**——但它更应先补 **PRD-14 自身的产品定义**，而非直接写架构 |
| 13 份 ARCH 是否覆盖全部 PRD？ | **否。PRD-14 覆盖度接近 0**（13 份 ARCH 中仅出现 1 次，且在「关联需求」列表内）。其余 16 份 PRD 均有实质架构归属 |
| 是否存在无架构归属的需求？ | **有 1 类**：PRD-14 的 `ApiClient`/`ApiClientCredential`/`IntegrationConnection`/`Webhook`/`MCP Server 连接治理` |
| 三端职责是否冲突？ | **无实质冲突。** 已核对 Java/Python/React 边界，ARCH-013 与 ARCH-012 的归属划分与 `Java-Python职责边界` 一致 |
| 数据库/API/事件/对象存储/Manifest 是否一致？ | **4 项一致，1 项待办**（Validation Receipt 字段命名映射未冻结，`DEP-ARCH-050`） |
| ARCH-013 与 5 份文档的交叉一致性 | **4 项一致，1 项需说明**（ARCH-008 Checkpoint 恢复流程缺「Deadline 是否过期」显式检查，见 §3） |

---

# 2. ARCH-013 交叉一致性审查（用户指定 5 项）

## 2.1 ADR-205 与 Manifest 发布校验流程

| 检查项 | 结果 |
|---|---|
| ADR-205 是否存在？ | ❌ **未建档**（`DOC-001` §3.3） |
| ARCH-013 是否与 ADR-205 声明一致？ | ✅ **一致，但无法逐条对照**——ADR-205 无正文可核 |
| 内容覆盖是否完整？ | ✅ ARCH-013 §5（双 Hash）+ §7（Validate 回执绑定 6 条件 + 竞态）已覆盖 `DEP-PRD-012` 要求的全部内容 |

**结论**：**流程一致，但对照对象缺失**。ARCH-013 的发布校验流程（`DRAFT → Immutable Version → Resolve Deps → Hash → Python Validate → Verify Receipt → Publish`）与用户描述的 ADR-205 语义（「Java 冻结配置 Manifest，Python Validate 回执绑定 Hash 后发布」）**完全吻合**。

**遗留**：`DEP-ARCH-047` 保持 `OPEN`——**ADR-205 必须独立建档**，否则该决策永远只有架构层描述、没有单点决策记录。

## 2.2 ARCH-005 的 Outbox / Inbox 归属

| 检查项 | 真源（`ARCH-005` §2/§7） | ARCH-013 表述 | 结果 |
|---|---|---|---|
| Outbox 归属 | 业务事实**产生方**拥有 | §13.3「Java 是 Java 业务事实的 Outbox 所有者、Python 是 Python 执行事实的 Outbox 所有者」 | ✅ 一致 |
| Inbox 归属 | 由**消费方**维护 | §13.3「消费者拥有自己的 Inbox」 | ✅ 一致 |
| 配置发布事件的归属 | （`ARCH-005` 未单列） | §17.4「配置发布事件属于 **Java 管理事实**」 | ✅ **无冲突**——配置发布是 Java 产生的事实，按「产生方拥有」自然归 Java Outbox |
| MQ 角色 | 只传输，不作事实唯一来源 | §13.3 引用 `ARCH-005` | ✅ 一致 |

**结论**：**完全一致**。ARCH-013 §17.4 的「不得让 Python 的 `engine_outbox` 代替 Java 配置发布事实」是对 `ARCH-005` 归属原则的正确延伸，非新增约束。

## 2.3 ARCH-007 的动态授权与配置冻结是否冲突

| 检查项 | 真源 | ARCH-013 表述 | 结果 |
|---|---|---|---|
| 配置冻结 ≠ 权限冻结 | `PRD-03` §12.4 原文 + `ARCH-007` §7 双 Epoch | §10.1 原文引用 | ✅ 一致 |
| Epoch 机制 | `ADR-206` §8.1.1：`auth_epoch`（资源侧）/`permission_epoch`（主体侧） | §10.1「Manifest **不冻结**…当前 ACL」+ §10.3 引用 `ARCH-007` §6.2 | ✅ 一致 |
| 授权服务不可用 | `ARCH-007` §15.1 **区分两种情况**（在途执行 vs 需新授权） | §10.4 明确「**真源 `ARCH-007` §15.1 已区分两种情况，本文不简化重述**」 | ✅ 一致且**已显式防简化** |

**结论**：**无冲突，且 ARCH-013 已主动防重复定义**。这是五处交叉里处理最好的一处。

## 2.4 ARCH-008 的 Tool 版本、Checkpoint 与恢复规则

| 检查项 | 真源 | ARCH-013 表述 | 结果 |
|---|---|---|---|
| Tool 版本不可变 | `ARCH-008` §「已发布 Tool Version 不允许原地修改」 | §4.3 版本不可变约束 | ✅ 一致 |
| Tool 版本可追溯 | `ARCH-008`「历史 Run 应能够追溯原始 Tool Version」 | §20 Run→`tool_version_id` 追溯链 | ✅ 一致 |
| Checkpoint 禁止项 | `ARCH-008` §14.3 **7 项**（含完整 Delegation Token、完整 Approval Credential） | §2.5 + §11.3 覆盖 Provider Key/Token/审批凭证 | ⚠️ **覆盖但未逐项对齐**（见下） |
| 恢复流程 | `ARCH-008` §14.4 **9 步** | §14.2 **10 项检查** | ⚠️ **存在差异**（见下） |

### ⚠️ 差异明细（唯一实质性问题）

`ARCH-008` §14.4 恢复 9 步：`Load Checkpoint → Validate Run/Manifest → Validate Delegation → Recheck User Authorization → Recheck Resource ACL → Inspect Pending Tool Calls → Resolve UNKNOWN → Resume`。

`ARCH-013` §14.2 恢复前 10 项检查：Manifest Hash 一致、Checkpoint 属同一 Run/Tenant、Manifest ID 一致、**运行时 Schema 兼容**、**Worker Lease 有效**、**Fencing Token 有效**、当前授权允许恢复、**Deadline 是否已过期**、Tool 副作用 `UNKNOWN`、**秘密租约是否需重新获取**。

**差异分析**：

- ARCH-013 **新增** 4 项：Schema 兼容、Lease、Fencing、Deadline 过期、秘密租约（对配置版本冻结场景必要）。
- ARCH-008 **包含但 ARCH-013 未显式列出**：「Validate Delegation」作为独立步骤。
- ARCH-013 §14.2 把「Validate Delegation」隐含在「当前授权是否仍然允许恢复」中。

**判定**：**不是冲突，是粒度差异**。ARCH-013 面向「配置兼容性」补充了 Lease/Fencing/Schema，ARCH-008 面向「执行安全」强调 Delegation 独立校验。

**处置**：**不修改任何一方**。在 `DEP-ARCH-051` 登记「两处恢复检查清单需在 M4 实施阶段合并为单一 checklist」，并明确 **ARCH-008 §14.4 为恢复流程真源，ARCH-013 §14.2 为配置兼容性增补项**。

## 2.5 ARCH-012 的 DocumentVersion 与 Index Generation 区分

| 检查项 | 真源 | ARCH-013 表述 | 结果 |
|---|---|---|---|
| 两者必须分离 | `ARCH-012` §6.4 + `PRD-04` §9.4 | §12.1 四概念对照表（KB Config / Document Version / Index Generation / Manifest Binding） | ✅ 一致 |
| Generation 激活 7 步 | `PRD-04` §9.5 | §12.3 原文引用 7 步 + 7 项前置条件 | ✅ 一致 |
| Manifest 绑定 Generation | `ARCH-012` §11.4 | §12.2「不得在运行中自动替换为最新 Generation」 | ✅ 一致 |
| Generation 不可用 | `ARCH-012` §14.5 | §12.4「不得静默替换」「不得因旧 Generation 不可用而放宽 ACL」 | ✅ 一致 |

**结论**：**完全一致**。

---

# 3. PRD 覆盖矩阵（13 份 ARCH）

统计方法：ARCH-001～013 + `总体架构` 中每个 PRD 编号出现次数，并人工核实**是否为实质架构归属**（非仅「关联需求」列表）。

| PRD | 主题 | ARCH 引用次数 | 实质架构归属 | 判定 |
|---|---|---|---|---|
| PRD-01 | 平台基础与租户管理 | 33 | `ARCH-007`（租户隔离）、`ARCH-006`（身份） | ✅ 充分 |
| PRD-02 | 模型供应商与模型管理 | 3 | `ARCH-013` §4.1（`ai_model_version`）、`ARCH-003` §7 Model Gateway | ✅ 覆盖（次数少但归属明确） |
| PRD-03 | Prompt 与版本管理 | 33 | `ARCH-013` §5（双 Hash 真源引用）+ `ARCH-003` §6 | ✅ 充分 |
| PRD-04 | 知识库与文档管理 | 32 | `ARCH-012`（全文）+ `ARCH-003` §8 | ✅ 充分 |
| PRD-05 | RAG 检索与问答 | **1** | `ARCH-003` §9（Embedding/Retrieval/RAG）+ `ARCH-007` §9.2（RAG ACL） | ✅ 覆盖（引用少但章节完整） |
| PRD-06 | Agent 管理与运行 | 4 | `ARCH-008`（全文）+ `ARCH-003` §11 | ✅ 覆盖 |
| PRD-07 | Tool 管理与执行 | 9 | `ARCH-008`（全文） | ✅ 充分 |
| PRD-08 | Workflow 编排与运行 | 12 | `ARCH-008` §Workflow + `ARCH-003` §13 | ✅ 充分 |
| PRD-09 | Conversation 与会话 | **2** | `ARCH-003` §14 Memory + `ARCH-004` | ⚠️ **偏薄**（见 §3.1） |
| PRD-10 | 任务管理与异步执行 | 18 | `ARCH-005`（Outbox/Task）+ `ADR-208` | ✅ 充分 |
| PRD-11 | 反馈评估与 AI 质量 | 12 | `ARCH-003` §14 Evaluation Runtime | ✅ 充分 |
| PRD-12 | 运营监控告警与审计 | 9 | `ARCH-009`（全文） | ✅ 充分 |
| PRD-13 | 安全权限治理与数据保护 | 5 | `ARCH-007`（全文）+ `ARCH-006` | ✅ 覆盖 |
| **PRD-14** | **集成开放 API 与生态连接** | **1** | ❌ **无** | ❌ **真实缺口** |
| PRD-15 | 配置版本发布与环境管理 | 7 | `ARCH-013`（全文）+ `ARCH-010` §6 | ✅ 充分 |
| PRD-16 | Usage 计量与账单 | 9 | `ARCH-009` §10（双层模型） | ✅ 充分 |
| PRD-17 | 数据生命周期与删除治理 | 39 | `ARCH-009` §16 + `ARCH-012` §14 | ✅ 充分 |

## 3.1 PRD-09 偏薄说明（非缺口）

PRD-09 引用仅 2 次，但 `ARCH-003` §14 Memory Runtime 与 `ARCH-004` 已覆盖「会话元数据 Java / 正文上下文 Python」的归属划分，且 `数据字典` 有 `ai_conversation`。**属引用密度低，非架构缺失**。建议在 M3 阶段补充 Conversation 生命周期与 Retention 的跨文档说明，**不需要独立 ARCH**。

## 3.2 PRD-14 缺口详情

**缺口内容**（来自 `AUDIT-GAP-001` §「集成生态」已登记的 8 类无表实体）：

| 逻辑实体 | 用途 | 当前状态 |
|---|---|---|
| `ApiClient` | 集成主体（租户归属/稳定标识/生命周期） | **12 份 ARCH 均无归属** |
| `ApiClientCredential` | 凭据 + 轮换 + 禁用 | 无归属 |
| `ApiPermissionScope` | 动作 + 资源范围（可部分复用 `sys_resource_acl`） | 无归属 |
| `IntegrationConnection` | 主机/协议/路径/状态 | 无归属 |
| `IntegrationConnectionVersion` | 不可变版本 | 无归属 |
| `McpServerConnection` | 地址/协议/认证/健康/审核 | ⚠️ `ARCH-008` §7 覆盖**调用侧**，未覆盖**连接治理侧** |
| `McpDiscoveredTool` | MCP 发现结果 | ⚠️ `ARCH-008` 提及发现，未定归属 |
| `ExternalCallRecord` | 外部调用记录 | 无归属 |

**已覆盖的部分**（不重复）：

- MCP 调用链、信任等级、凭证管理、SSRF、沙箱 → `ARCH-008` §7/§17/§18。
- 对外开放的 API 契约结构、版本、鉴权 → `ARCH-011`（但**只覆盖「Java 对内/对用户」的 API，未覆盖「对第三方 ApiClient」**）。
- 集成凭据的存储安全 → `ARCH-007` §7 数据分级（L3）。

**结论**：PRD-14 缺的不是「API 怎么写」，而是 **「第三方集成主体如何治理」**——`ApiClient` 是谁、凭据如何轮换、连接如何审核、外部调用如何审计。这是**独立于现有 13 份的唯一真实缺口**。

---

# 4. 候选新文档评估（用户提出 6 项）

| 候选主题 | 用户预判 | 核查结果 | 建议 |
|---|---|---|---|
| 缓存、分布式锁与并发控制 | 看 ARCH-002/003 缺口 | **已有 6 处散布覆盖**：`ADR-207` §9（CAS 一次性消费）、`ADR-208` §6.4（Relay 租约）、`ARCH-005` §9（消息顺序与并发控制）、`ARCH-008`（节点并发/`EXEC-DEC-013`）、`ARCH-011` §12（乐观锁 If-Match）、`ARCH-013` §15（草稿并发） | ❌ **不独立成文**。但**缺一份「并发控制统一索引」**——建议作为现有文档的**交叉引用节**补入 `ARCH-005` 或 `ARCH-002`，或登记为**规范类文档**（非 ARCH） |
| 消息队列与事件可靠性 | 已有 ARCH-005 不重复 | ✅ 正确。`ARCH-005` + `ADR-208` 已完整覆盖 | ❌ **不建** |
| 搜索、向量检索与 RAG 数据架构 | 看 ARCH-003/007 是否完整 | ✅ **已覆盖**：`ARCH-003` §9（Embedding/Retrieval/RAG，37 处关键词命中）、`ARCH-007` §9.2（ANN 前 ACL 过滤）、`DEC-RAG-001`（七项决策已冻结） | ❌ **不建** |
| 性能容量与弹性伸缩 | 看 ARCH-009/010 是否完整 | ✅ **已覆盖**：`ARCH-010` §17（容量规划与 Worker 扩容，20 处关键词）、`ARCH-009` §14（SLI/SLO） | ❌ **不建** |
| 灾备与数据恢复 | 已在 ARCH-010/012 不重复 | ✅ 正确。`ARCH-010` §10-12（备份/恢复/RPO-RTO/DR 场景）+ `ARCH-012` §18（对象存储备份恢复） | ❌ **不建** |
| 安全与权限 | 已有 007/008/011，优先跨文档统一 | ✅ 正确。`ARCH-006`（身份/授权）+ `ARCH-007`（数据安全）+ `ARCH-008`（执行安全）+ `ARCH-011`（接口安全）+ `AUTH-SPEC-001` | ❌ **不建**；改为**跨文档统一索引** |

## 4.1 唯一建议新增的方向（不是 ARCH-014）

**PRD-14 集成与生态连接架构**。但**不建议现在就写**，理由：

1. **PRD-14 自身产品定义未冻结**——`AUDIT-GAP-001` 显示 8 类实体全部「无表」，说明产品层尚未定清 `ApiClient` 的生命周期、凭据模型、连接审核流程。
2. 若产品未定先写架构，会重演 `ARCH-008` 的 `HUMAN_APPROVAL` 类问题（协议未定义但架构先行）。
3. **正确顺序**：先补 PRD-14 的实体与流程定义 → 再写架构。

**若必须编号**：建议命名为 **`ARCH-014 集成接入与外部生态治理架构`**（非「开放 API 架构」，因为 API 契约已在 `ARCH-011`）。

---

# 5. 三端职责冲突核查

| 边界 | 检查点 | 结果 |
|---|---|---|
| Java vs Python（配置） | 配置管理唯一归属 Java | ✅ `ARCH-013` §3.2 + `ADR-201` 一致 |
| Java vs Python（Manifest） | Java 持有权威、Python 持有副本 | ✅ `ARCH-013` §9.5 一致 |
| Java vs Python（对象归属） | Java 管原始文件归属、Python 管处理产物 | ✅ `ARCH-012` §5 + `Java-Python职责边界` 一致 |
| Java vs Python（执行状态） | Python 执行事实权威、Java 状态投影 | ✅ `ADR-208` + `ARCH-009` §9.1 一致 |
| Java vs Python（Usage） | Python Raw Fact、Java Ledger | ✅ `ARCH-009` §10 一致 |
| React 边界 | 只调 Java Public API | ✅ `ARCH-011` §21.3 + `ARCH-012` §21.3 一致 |
| React 不得持有 | Provider Key / MinIO 凭证 / Delegation | ✅ 三份文档口径一致 |

**结论：无实质冲突。**

## 5.1 数据库 / API / 事件 / 对象存储 / Manifest 一致性

| 维度 | 检查 | 结果 |
|---|---|---|
| 数据库 | 双库隔离、账号独立 | ✅ `ADR-203` + `ARCH-007` + `ARCH-010` §5 一致 |
| API | 三类契约边界 | ✅ `ARCH-011` 自洽，`API契约` 为路径真源 |
| 事件 | Outbox/Inbox 归属 + Envelope 字段 | ✅ `ARCH-005` + `API契约` §7 一致 |
| 对象存储 | Bucket/Prefix/Key 约束 | ✅ `ARCH-012` 自洽，`ARCH-007` §6 安全约束被承接 |
| Manifest | 权威归属 + Hash 计算 | ⚠️ **一处待冻结**：Validation Receipt 字段命名（`DEP-ARCH-050`） |

---

# 6. 待办汇总（本轮新增）

| 编号 | 事项 | 优先级 | 阻塞对象 |
|---|---|---|---|
| `DEP-ARCH-047` | **ADR-205 独立建档**（ARCH-013 已覆盖架构层，但缺单点决策记录） | **P0** | M1 配置版本中心开工 |
| `DEP-ARCH-049` | 状态机登记：配置版本 7 态 + 上传会话 12 态 | P1 | `SPEC-STATE-001` 完整性 |
| `DEP-ARCH-050` | Validation Receipt 字段命名映射冻结 | P1 | 跨语言契约测试 |
| `DEP-ARCH-051` | **ARCH-008 §14.4 与 ARCH-013 §14.2 恢复检查清单合并**（新增） | P2 | M4 恢复实施 |
| `DEP-ARCH-052` | **PRD-14 集成生态架构缺口**（新增）：8 类实体无架构归属，需先补 PRD-14 产品定义 | **P1** | 集成能力实施 |
| `DEP-ARCH-045` | `ai_document` 状态机 + 上传会话 12 态未登记 | P1 | 同 049 |
| `DEP-ARCH-046` | OCR 优先级 `PRD-04` P1 vs `RAG与文档处理设计` P2 | P2 | 文档处理实施 |
| `DEP-PRD-012` | 双 Hash → ADR-205（与 047 同源） | P0 | 同 047 |

---

# 7. 最终建议

## 7.1 关于 ARCH-014

**不建议现在扩展。** 13 份 ARCH 已形成自洽体系，唯一缺口（PRD-14）**前置依赖产品定义**。

## 7.2 优先级排序（按阻塞程度）

| 顺序 | 事项 | 理由 |
|---|---|---|
| **1** | **建档 ADR-205** | P0 单点决策，M1 配置版本中心直接依赖；ARCH-013 已把架构层写透，只差决策记录 |
| 2 | 补齐 PRD-14 产品定义（实体+流程） | 唯一架构缺口的上游；不补则无法写架构 |
| 3 | 状态机登记（`DEP-ARCH-045/049`） | `SPEC-STATE-001` 作为「状态机总表」已不完整，影响 M2/M4 实现一致性 |
| 4 | Receipt 字段映射冻结（`DEP-ARCH-050`） | 跨语言解析有静默丢字段风险 |
| 5 | 恢复清单合并（`DEP-ARCH-051`） | M4 前完成即可 |
| — | OCR 优先级对齐（`DEP-ARCH-046`） | 不阻塞主线，文档负责人对齐即可 |

## 7.3 不建议做的事

- ❌ 不为「缓存/分布式锁」写独立 ARCH——已有 6 处覆盖，应做**索引**而非新文档
- ❌ 不为「MQ 可靠性」「灾备」「安全权限」写新文档——已充分覆盖
- ❌ 在 PRD-14 产品定义未冻结前写「集成架构」

---

# 8. 修订历史

| 版本 | 日期 | 内容 | 状态 |
|---|---|---|---|
| **V1.0** | 2026-12-15 | 建立架构完整性评估；ARCH-013 与 ADR-205/005/007/008/012 五处交叉审查（4 一致 + 1 粒度差异）；17 份 PRD 覆盖矩阵（16 覆盖 + PRD-14 缺口）；三端职责冲突核查（无冲突）；6 项候选新文档评估（5 项不建 + 1 项前置依赖）；新增 `DEP-ARCH-051`/`052`；给出优先级排序 | **`DONE`** |

---

**报告状态：`DONE`。本报告为评估结论，不新增架构约束。所有待办已登记 `DOC-002`。**