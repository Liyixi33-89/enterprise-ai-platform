# 缺口总清算清单（DB 设计前置）

| 文档属性 | 内容 |
|---|---|
| 报告编号 | `AUDIT-GAP-001` |
| 清算日期 | 2026-12-14 |
| 清算范围 | 无表对象 / 建议动作 / 待裁定事项 |
| 目的 | **为数据库设计与契约冻结扫清前置障碍** |
| 依据 | `AUDIT-PRD-001` + `DOC-002` + 数据字典实际 56 表 + 17 份 PRD |
| 结论 | **43 类无表对象（P0 21 / P1 13 / P2 9）+ 25 个建议动作 + 9 项待裁定** |

---

## 0. 清算方法

1. **无表对象**：从 5 份 PRD 核对章节机械提取「❌ 无表」条目，对照数据字典 **56 张实际表**去重。
2. **动作**：`AUTH-SPEC-001` 124 个已定义动作 vs 17 份 PRD 正文引用（**正文引用 0 缺口**），仅统计核对章节的**建议**。
3. **裁定项**：`DOC-002` 中 `OPEN` 且属**设计冲突**（非单纯待填值）的条目。

> ⚠️ **重要区分**：本清单的「无表」指 **PRD 提出的新逻辑对象尚无表**，**不是**「PRD 引用了不存在的表」（后者已由 `AUDIT-PRD-001` F-04 验证为 0）。

---

## 1. 无表对象总表（43 类）

### 1.1 按领域分布

| 领域 | 类数 | P0 | P1 | 来源 |
|---|---|---|---|---|
| **计费** | 7 | **4** | 3 | PRD-16 |
| **评估质量** | 8 | 4 | 4 | PRD-11 |
| **运营监控** | 9 | 5 | 4 | PRD-12 |
| **集成生态** | 8 | 6 | 2 | PRD-14 |
| **安全治理** | 7 | 2 | 5 | PRD-13 |
| **生命周期** | 5 | 3 | 2 | PRD-17 |
| **配置部署** | 3 | 1 | 2 | PRD-15 |
| **合计** | **47** | **25** | **22** | 去重后 **43** |

> 去重说明：`RetentionPolicy` 同时出现在 PRD-12 与 PRD-17 → 合并计 1 类；`数据分类策略`(PRD-13) 与 `Retention Policy` 不同对象，不合并。

---

### 1.2 🔴 P0 无表（21 类）—— **阻塞首版交付**

| # | 逻辑对象 | 领域 | 关键字段/约束 | 阻塞什么 | 来源 |
|---|---|---|---|---|---|
| 1 | **ModelPriceVersion** | 计费 | Provider/Model/计价项/单位/单价/**币种**/生效-失效/版本号 | **FR-16-004 的 12 个字段无处落地**；`ai_model_version.price_version` 是单字段，无法表达「多计价项 × 多币种 × 生效时间」 | PRD-16 |
| 2 | **BudgetAccount** | 计费 | 预算账户 + 策略关联 | FR-16-008 预算控制 | PRD-16 |
| 3 | **BudgetReservation** | 计费 | tenant/user/run/policy + 预留金额 | **FR-16-008 核心**；无表则**无法在花钱前拦住** | PRD-16 |
| 4 | **BudgetSettlement** | 计费 | 实际费用 vs 预留差异 | FR-16-008 结算 | PRD-16 |
| 5 | **ApiClient** | 集成 | 归属租户/稳定标识/生命周期状态 | INT-001 集成主体**全部需求无表** | PRD-14 |
| 6 | **ApiClientCredential** | 集成 | 凭据 + 轮换 + 禁用 | INT-014/015/020 凭据生命周期 | PRD-14 |
| 7 | **ApiPermissionScope** | 集成 | 动作 + 资源范围 | INT-012（可部分复用 `sys_resource_acl`，见 §3.1） | PRD-14 |
| 8 | **IntegrationConnection** | 集成 | 主机/协议/路径/状态 | INT-035~040 连接治理 | PRD-14 |
| 9 | **IntegrationConnectionVersion** | 集成 | 不可变版本 | INT-037 连接版本 | PRD-14 |
| 10 | **McpServerConnection** | 集成 | 地址/协议/认证/健康/审核 | INT-028（**P1 能力，但表需 P0 预判**） | PRD-14 |
| 11 | **RetentionPolicy**（合并） | 生命周期 | policyId/资源类型/租户范围/时长/版本 | FR-17-002；PRD-12 也要求 | PRD-12/17 |
| 12 | **ResourceLifecycleRecord** | 生命周期 | 生命周期状态 + 删除命令关联 | FR-17-001；⚠️ **需决定是否复用各资源 `status`** | PRD-17 |
| 13 | **DeletionAckRecord** | 生命周期 | commandId/清理结果/cleaned-failed items | FR-17-007 ACK 持久化 | PRD-17 |
| 14 | **CleanupManifest** | 生命周期 | 清理范围摘要 + hash | FR-17-007/009；**数据字典 L85 明确「漏项通过 manifest 对账」** | PRD-17 |
| 15 | **LifecycleReconciliationRecord** | 生命周期 | 对账差异 | FR-17-009 | PRD-17 |
| 16 | **Feedback** | 评估 | 用户反馈 | EVAL-REQ 反馈闭环 | PRD-11 |
| 17 | **Quality Issue** | 评估 | 质量问题登记 | 质量治理 | PRD-11 |
| 18 | **Evaluation Case** | 评估 | ⚠️ 字典只有 `sample_object_ref` 指向外部 | 评估用例 | PRD-11 |
| 19 | **Quality Gate** | 评估 | 质量门禁 | 发布门禁 | PRD-11 |
| 20 | **Alert Rule** | 运营 | 规则 + 阈值 | PRD-12 告警 | PRD-12 |
| 21 | **Alert Instance** | 运营 | ⚠️ 已登记 `SPEC-STATE-001` **第 17 项状态机**（6 态），**有状态机无表** | PRD-12 告警 | PRD-12 |

---

### 1.3 🟡 P1 无表（13 类）

| # | 逻辑对象 | 领域 | 说明 | 来源 |
|---|---|---|---|---|
| 22 | ProviderBillImport | 计费 | 账单导入批次 | PRD-16 |
| 23 | ProviderBillRecord | 计费 | 账单原始记录 | PRD-16 |
| 24 | BillReconciliationResult | 计费 | 核对结果（7 种分类） | PRD-16 |
| 25 | McpDiscoveredTool | 集成 | MCP 发现结果（⚠️ 跨 Java/Python 归属待定） | PRD-14 |
| 26 | ExternalCallRecord | 集成 | 外部调用记录（⚠️ 归属待决策） | PRD-14 |
| 27 | Evaluator | 评估 | 评估器 | PRD-11 |
| 28 | Annotation Task/Result | 评估 | 标注任务与结果 | PRD-11 |
| 29 | Experiment | 评估 | 实验 | PRD-11 |
| 30 | Quality Report | 评估 | 质量报告 | PRD-11 |
| 31 | Service Metadata | 运营 | 服务元数据 | PRD-12 |
| 32 | Alert Event | 运营 | 告警事件流 | PRD-12 |
| 33 | Notification Policy/Delivery | 运营 | 通知策略与投递 | PRD-12 |
| 34 | Incident | 运营 | ⚠️ 已登记 `SPEC-STATE-001` **第 18 项状态机**（6 态），**有状态机无表** | PRD-12 |

---

### 1.4 🟢 P2 无表（9 类）

| # | 逻辑对象 | 领域 | 说明 |
|---|---|---|---|
| 35 | SLI/SLO Definition | 运营 | 服务等级指标 |
| 36 | Operational Report Metadata | 运营 | 运营报表元数据 |
| 37 | 服务身份注册表 | 安全 | ⚠️ **TR-022 相关，优先级可能被低估**（见 §3.2） |
| 38 | 服务凭据/证书 | 安全 | 同上 |
| 39 | 安全事件 | 安全 | 安全事件流 |
| 40 | 数据分类策略 | 安全 | 分级分类 |
| 41 | 安全策略版本 | 安全 | ⚠️ 仅 `sys_tenant.policy_json` 单字段 |
| 42 | 会话（Security Session） | 安全 | 可能用 Redis（`SEC-DEC-003`） |
| 43 | Legal Hold | 安全 | 法务保留 |

> **另有 3 类配置部署对象**（环境定义 / 部署记录 / 构建产物登记）见 §3.3 —— 属运维范畴，**建议不进业务库**。

---

## 2. 建议动作（25 个 → 建议采纳 18 / 驳回 3 / 不采纳 2 / 已有 2）

### 2.1 ✅ 建议采纳（18）

| Action | 域 | 风险 | 理由 |
|---|---|---|---|
| `api_client:manage_credential` | 集成 | **CRITICAL** | 客户端凭据是平台对外开放唯一门，泄露=平台被接管 |
| `api_client:create` | 集成 | HIGH | 等于发放平台访问权 |
| `mcp:manage` | 集成 | **CRITICAL** | INT-029「发现≠授权」，审核是唯一闸门 |
| `price:manage` | 计费 | **CRITICAL** | 改价污染全部后续账单；FR-16-013 禁改历史版本，设错只能新增版本补救 |
| `budget:manage` | 计费 | HIGH | 预算策略 |
| `budget:view` | 计费 | LOW | |
| `usage:view_all_tenants` | 计费 | **CRITICAL** | FR-16-011 第 4 条要求跨租户独立授权 |
| `usage:correct` | 计费 | **CRITICAL** | BILL-OPEN-08 待评审；人工改账本 |
| `bill:import` | 计费 | HIGH | |
| `bill:reconcile` | 计费 | HIGH | |
| `config:rollback` | 配置 | HIGH | CFG-018「回退是一次新的管理变更」 |
| `config:disable_version` | 配置 | HIGH | CFG-017 |
| `deploy:execute` | 部署 | **CRITICAL** | 最高风险 |
| `deploy:rollback` | 部署 | **CRITICAL** | |
| `environment:manage` | 部署 | **CRITICAL** | 误配置致生产事故 |
| `lifecycle:view` | 生命周期 | LOW | |
| `lifecycle:retry` | 生命周期 | HIGH | FR-17-017 受控重试 |
| `lifecycle:reconcile` | 生命周期 | MEDIUM | |

### 2.2 ❌ 建议驳回（3）

| Action | 驳回理由 |
|---|---|
| `config:publish` | **会与已定义的 `prompt:publish`/`agent:publish`/`tool:publish`/`workflow:publish` 产生笼统-具体冲突**，违反 AUTH-SPEC-001 §4.2「禁止用笼统动作代替具体操作」 |
| `deletion:force` | 违反 PRD-17 §5.8 第 8 条「**不允许用重试次数上限替代删除完成**」 |
| `deletion:force_complete` | 同上 |

### 2.3 🔵 已有，无需新增（2）

| Action | 状态 |
|---|---|
| `retention:manage` | ✅ **已存在**（PRD-12 轮已补，CRITICAL） |
| `usage:view` | ✅ 已有基础查看 |

### 2.4 ⚪ 待确认（2）

| Action | 待确认 |
|---|---|
| `conversation:delete` | 是否已由 PRD-09 定义（本次未检出精确匹配，需确认） |
| `monitor:manage_channel` | PRD-12 是否需要独立于 `alert:*` |

---

## 3. 需要裁定的事项（9 项）

### 3.1 【DB 设计阻塞】三实体关系基数 — `DEP-PRD-056`

| 项 | 内容 |
|---|---|
| **冲突** | `ADR-208 §4` 四条关系标「待确认」；PRD-10 未擅自冻结基数 |
| **影响** | 无法确定 FK 与唯一约束 |
| **建议** | 由 `TASK-DEC-002` 裁定。**必须先定，否则 DDL 无法写** |

### 3.2 ✅【已闭环】TR-018 双库隔离 — `DEP-PRD-092` / `DEP-PRD-102`

> **2026-12-14 修正并已闭环**。初次清算时我写「无正式文档」——**该判断错误**。

| 项 | 事实 |
|---|---|
| **权威文档** | **`ADR-203`（34.9 KB / 19 章）已存在**，决策状态 `CONFIRMED`，覆盖数据权威归属、账号权限隔离、禁止跨库读取（6 类）、正确通信方式（7 场景）、跨服务关联 ID、验收标准 |
| **真实缺口** | **引用覆盖不足**：初次审查仅 PRD-04 / PRD-05 引用 ADR-203，其余 15 份在遵守约束但未写出处 |
| **已执行** | **2026-12-14 补齐至 17/17 全覆盖**，每份按自身域写明「哪些数据在哪个库」 |
| **遗留** | ADR-203 文档状态仍为 `DRAFT`，待专项评审（不影响引用完整性） |

### 3.3 【需确认归属】3 类配置部署对象 — PRD-15

| 对象 | 建议 |
|---|---|
| 环境定义 / 部署记录 / 构建产物登记 | **建议不进业务库**。属 CI/CD 与运维元数据，可放配置文件或独立运维库。**若进 `platform_db`，会与「业务配置 vs 环境配置分离」（CFG-025）冲突** |

### 3.4 【需决策】账本修正方案 — `DEP-PRD-085` / `BILL-OPEN-11`

| 项 | 内容 |
|---|---|
| **问题** | PRD-16 §5.4 排除「直接覆盖」，但**未定** A（负数修正行）还是 B（原记录标 `VOID`） |
| **影响** | `SUM(total_cost)` 的语义、报表查询方式 |
| **建议** | **方案 A（负数修正行）**，理由：符合「追加式账本」原则，且财务报表惯例；需在查询层加 `WHERE correction_of_id IS NULL OR ...` 过滤 |

### 3.5 【需决策】生命周期状态存哪一份 — `DEP-PRD-086`

| 项 | 内容 |
|---|---|
| **风险** | 若既建 `ResourceLifecycleRecord.lifecycle_status` 又在 `ai_document.status` 存一份 → **双状态真源** |
| **建议** | **各资源自身 `status` 为准**（`ai_document.status` 已存在且有 `deleted_at`），`ResourceLifecycleRecord` **只存跨资源通用的治理字段**（`retention_policy_id`/`expires_at`/`deletion_command_id`），**不重复存 `lifecycle_status`** |

### 3.6 【需决策】Workflow 节点 P0 范围 — `DEP-PRD-091`

| 项 | 内容 |
|---|---|
| **冲突** | 总 PRD「六型」vs PRD-08 原定「11 型」 |
| **关键澄清** | **争点不是安全而是产品表达力**：因 PRD-07 已定「未实现审批前高风险 Tool 禁用」，6 型方案也能**安全**交付，只是 Workflow 内只能用低风险 Tool |
| **建议** | 若首版需「含审批的流程」→ 方案 C（9 型）；若接受「Workflow 仅低风险工具」→ 方案 B（6 型）。**产品决策** |

### 3.7 【需决策】Outbox 租约字段不足 — `DEP-PRD-055`

| 项 | 内容 |
|---|---|
| **问题** | `ADR-208` 已登记 `BLOCK-ADR208-003`：缺 `retry_count`/`lease_owner`/`last_error`，`lease` 需拆为 `lease_owner`+`lease_until` |
| **对比** | `engine_execution` **已有完整三字段**，两种租约建模**不一致** |
| **建议** | **以 `engine_execution` 为模板统一**；须 DDL 迁移，PRD 层无法解决 |

### 3.8 【需确认】会话 `agent_id` 单值 — `DEP-PRD-049`

| 项 | 内容 |
|---|---|
| **问题** | 会话允许受控切换 Agent，但字段单值 |
| **建议** | `agent_id` 降为「**默认/偏好**」语义，**不作为授权依据**；实际归属以每次 Run 的 `agentVersionId` 为准 |

### 3.9 【需确认】`ai_document.kb_id` 单值 — `DEP-PRD-015`

| 项 | 内容 |
|---|---|
| **问题** | 文档属单一 KB，PRD-04 §20-3 提问是否支持多 KB |
| **影响** | 多 KB 需改表（M:N 关联表） |
| **建议** | 首版**保持单 KB**（与当前设计一致），多 KB 列为 P1 扩展并预留迁移路径 |

---

## 4. 可复用 / 不需新建（重要，避免重复建表）

| PRD 提出的对象 | 可复用的现有表 | 说明 |
|---|---|---|
| ToolDefinition / ToolVersion / ToolExecution | ✅ `ai_tool_config`/`ai_tool_version`/`tool_execution` | 完备 |
| IntegrationAuditRecord | ✅ `ai_audit_log` | append-only |
| LifecycleAuditRecord | ✅ `ai_audit_log` | 同上 |
| ApiPermissionScope | ⚠️ **可部分复用 `sys_resource_acl`** | 但「API 动作授权」语义与「资源 ACL」不同，**建议独立表** |
| 发布记录 | ⚠️ `ai_workflow_version.validation_receipt` 部分覆盖 | 建议补 `ai_publish_record` 或扩字段 |
| DeletionCommandRecord | ⚠️ `platform_outbox` 部分承载 | 缺 `command_status`/`retry_count`/`deletion_scope`，建议独立表或扩字段 |
| 修正记录 | ⚠️ `ai_usage_record` 追加行 + `pricing_snapshot` | 缺显式 `correction_of_id`，建议加字段 |

---

## 5. 建议的 DB 设计推进顺序

```text
阶段 0（裁定，无代码）
  ├─ 3.1 三实体基数
  ├─ 3.2 TR-018 双库隔离文档
  ├─ 3.5 生命周期状态归属
  ├─ 3.6 Workflow 节点范围
  └─ 3.7 Outbox 租约字段
        ↓
阶段 1（P0 表，21 类）
  ├─ 计费 4 表（价格版本/预算×3）← 最高优先，FR-16-008 完全无支撑
  ├─ 集成 6 表
  ├─ 生命周期 5 表
  ├─ 评估 4 表（Feedback/QualityIssue/Case/Gate）
  └─ 运营 2 表（Alert Rule/Instance）
        ↓
阶段 2（动作冻结，18 个）
        ↓
阶段 3（P1 表，13 类）
```

> **为什么计费优先级最高**：`BudgetReservation` 缺失意味着**平台无法在花钱前拦住**。这不是"功能缺失"，而是**成本失控风险**。

---

## 6. 修订历史

| 版本 | 日期 | 内容 |
|---|---|---|
| `AUDIT-GAP-001` V1.0 | 2026-12-14 | 首次缺口总清算；**43 类无表（P0 21 / P1 13 / P2 9）+ 25 建议动作（采纳 18 / 驳回 3）+ 9 项裁定**；含可复用表清单（避免重复建表）与四阶段推进顺序 |