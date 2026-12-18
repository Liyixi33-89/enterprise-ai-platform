# 07-security —— 安全与授权规则（SEC）

| 属性 | 内容 |
|---|---|
| 规则域 | `SEC`（安全与授权） |
| 规则数量 | **23 条**（`AI-RULE-SEC-001` ~ `AI-RULE-SEC-023`） |
| 注册表 | `.ai/governance/AI-GOV-001-开发约束规则清单.md` |
| 版本 | V1.0-DRAFT |
| 建立日期 | 2026-12-17 |
| 优先级 | **安全规则是最高优先级约束**（`AI-GOV-001` §10） |

> ⚠️ **当前事实**：安全类规则**几乎全部为 `MANUAL`**——`python-ai/` 原型存在明确安全缺口（`docs/02-系统架构/现状与迁移.md`），
> 尚无安全集成测试、Secret Scanner、故障注入脚本。**不得宣称安全规则已 VERIFIED。**

---

## 0. 权威基线（只读引用）

| 主题 | 唯一真源 |
|---|---|
| 安全总览 | `docs/09-安全设计/安全设计.md`（§1 信任边界与身份、§2 Tool/审批/副作用、§3 数据与检索、§4 Key/网络/文件、§5 浏览器与 Prompt Injection、§6 留存与可观测性、§7 审批与身份安全验收） |
| 身份与授权架构 | `docs/02-系统架构/ARCH-006-身份认证与授权架构.md` |
| mTLS + Delegation | `ADR-206` |
| 审批状态机 | `ADR-207` |
| 执行安全 | `docs/02-系统架构/ARCH-008-Agent-Tool与Workflow安全执行架构.md` |
| 数据隔离 | `docs/02-系统架构/ARCH-007` |
| 权限动作 / 授权判定 | `docs/01-产品需求/AUTH-SPEC-001-统一权限动作与授权模型规范.md`；`contracts/security/` |
| 密钥 | `ARCH-002` §12；`ARCH-003` §6；`ADR-209`（未建档，见 `架构决策记录.md`） |

---

## 10.1 身份与 Delegation

### AI-RULE-SEC-001（MUST / BLOCKER）— Java 是用户身份与授权的唯一权威

**设计依据**：`Java-Python职责边界.md` §1、§3.1；`ARCH-006` §2.2「身份权威边界」；`ADR-201`。

**检查方法**：安全集成测试 + 代码审查（Python 不得签发 delegation / 不得自建身份体系）。

**当前检查状态**：`PARTIAL`（Java `platform-security` 领域层已实现授权判定：`AuthorizationPolicy` + `SecurityPrincipal` / `AclEntry` / `AuthorizationResult` / `ReasonCode`（SC-016 17 词表）→ 10 个 domain 测试；Python 侧仍为 HMAC 断言原型，尚未接入 Java 授权；M1.2 才接 Delegation）。

---

### AI-RULE-SEC-002（MUST / BLOCKER）— Java→Python 使用 mTLS 和短期签名 Delegation

**设计依据**：`ADR-206`；`ARCH-006` §2.3「八道校验链」；`安全设计.md` §1；`Java-Python职责边界.md` §3。

**检查方法**：安全集成测试（无 mTLS / 无签名 Delegation 的调用必须被拒）。

**当前检查状态**：`MANUAL`（原型用 HMAC/裸 Header，见 `现状与迁移.md`）。

---

### AI-RULE-SEC-003（MUST / BLOCKER）— Delegation 必须验证 iss、aud、tenant、user、run、manifestHash 和授权范围

**设计依据**：`ADR-206`（Delegation 字段）；`ARCH-006` §2.3；`contracts/security/delegation.schema.json`；`CONTRACT-003`。

**检查方法**：正负例测试（逐字段不匹配必须被拒）+ 契约校验（`validate_contracts.py` 的 `check_security_semantics` 已做部分语义断言）。

**当前检查状态**：`PARTIAL`（契约层语义断言 + **运行期** `DelegationVerifierTest`（issuer/audience/过期/runId/manifestHash/动作/资源/撤销/epoch 逐项负例）+ `JwtDelegationTokenServiceTest`（ES256 往返/篡改/异密钥/过期/claims 交叉约束）；⚠️ 仅 Java 侧校验；Python 侧校验与真实 mTLS 未落地）。

---

### AI-RULE-SEC-004（MUST NOT / BLOCKER）— 不得使用裸 Header 或客户端自报角色作为授权依据

**设计依据**：`ARCH-006` §3.6「必须禁止的身份混淆（4 类）」；根 `AGENTS.md` §3「userId/tenantId/role Header 不能独立授权」；`Java-Python职责边界.md` §6。

**检查方法**：静态检查 + 反例测试（带伪造 Header 的请求必须被拒）。

**当前检查状态**：`PARTIAL`（`verify_security.py` 扫描裸信任头 X-User-Id/X-Tenant-Id/X-Role 等 + 反例 SV-003）。

---

### AI-RULE-SEC-005（MUST / BLOCKER）— 必须严格校验 Delegation exp

**设计依据**：`ADR-206`（严格 exp / 时钟偏差）；`ARCH-006`；`CONTRACT-003`。

**检查方法**：边界测试（过期 Delegation 必须被拒；边界时钟偏差用例）。

**当前检查状态**：`PARTIAL`（`verify_security.py` 扫描 verify_signature=False / verify=False + 反例 SV-004；`JwtDelegationTokenServiceTest` 过期 → TokenExpired、`DelegationVerifierTest` 过期 → DELEGATION_EXPIRED；⚠️ 边界时钟偏差用例未建）。

---

### AI-RULE-SEC-006（MUST / ERROR）— 受保护操作执行前必须动态检查当前授权

**设计依据**：`ARCH-006` §2.3；`AUTH-SPEC-001`；`ARCH-008` §4.1「执行前置条件」。

**检查方法**：集成测试（权限撤销后执行前复查必须拒绝）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-SEC-007（MUST / BLOCKER）— Java 授权服务不可用时受保护操作必须 Fail Closed

**设计依据**：`ARCH-006`；`contracts/security/authorization-check-response.schema.json`（fail-closed 说明）；`CONTRACT-003` §15.4；`Java-Python职责边界.md` §2。

**检查方法**：故障注入（授权服务超时/不可用 → 必须拒绝执行）。

**当前检查状态**：`PARTIAL`（Java 侧缺服务身份/缺断言 → 403 SERVICE_IDENTITY_REJECTED（`ServiceIdentityVerifierTest` + `InternalApiIT`）；⚠️ Python 侧 fail-closed 超时注入未建）。

---

### AI-RULE-SEC-008（MUST NOT / BLOCKER）— 不得使用过期 Delegation 放行执行

**设计依据**：`ADR-206`；`ARCH-006`；`CONTRACT-015` §9.2（`DELEGATION_EXPIRED`）。

**检查方法**：反例测试（过期 Delegation 访问受保护操作必须失败）。

**当前检查状态**：`PARTIAL`（`DelegationVerifierTest` 过期 → DELEGATION_EXPIRED；`JwtDelegationTokenServiceTest` 过期 → TokenExpired；⚠️ Python 运行时未接入）。

---

## 10.2 Tool 与审批

### AI-RULE-SEC-009（MUST / BLOCKER）— Tool 权限必须取当前用户授权、发布绑定、Tool Policy 和资源范围的交集

**设计依据**：根 `AGENTS.md` §3「每次工具调用与知识读取按调用者、发布版本绑定、资源 ACL、工具策略取交集」；`ARCH-008` §5.4「Tool Binding」、§6.1「Tool Dispatcher 流水线（14 步）」；`AUTH-SPEC-001` §9.3 授权判定公式。

**检查方法**：权限测试（四者交集语义）+ 代码审查。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-SEC-010（MUST / BLOCKER）— 高风险操作必须经过 Java 审批服务

**设计依据**：`ADR-207`；`ARCH-008` §5.3「Tool 发布流程（7 步）」；`安全设计.md` §2；`Java-Python职责边界.md` §3.1。

**检查方法**：安全集成测试（高风险 Tool 无审批票据必须拒绝）。

**当前检查状态**：`PARTIAL`（审批决策端点已落地：仅显式 APPROVE/REJECT、禁止自审批、重复决策/非法状态/过期全部 409/403；`ApprovalDecisionServiceTest` 10 + `ApprovalDecisionIT`；⚠️ 高风险 Tool 执行侧「无审批票据必须拒绝」的 Python 运行时未建）。

---

### AI-RULE-SEC-011（MUST / BLOCKER）— 审批必须绑定 tenant、user、run、toolVersion、argsHash、action、expiry、nonce

**设计依据**：`ADR-207` §4.1、§4.2；`ARCH-008`；`contracts/security/approval-ticket.schema.json`；根 `AGENTS.md` §3。

**检查方法**：参数绑定测试（逐字段不匹配必须拒绝）+ 契约校验。

**当前检查状态**：`PARTIAL`（`contracts/security/approval-ticket.schema.json` 结构已建；**运行期** `ApprovalConsumeServiceTest`（runId/toolVersionId/userId/action/argsHash 逐项不匹配 → APPROVAL_BINDING_MISMATCH）+ `InternalApiIT`（argsHash 不符 409）+ `ApprovalDecisionIT`（决策端点绑定/状态/自审批）；⚠️ 审批创建端点未实现；nonce 未做防重放校验（消费幂等由 Idempotency-Key 承担））。

---

### AI-RULE-SEC-012（MUST / BLOCKER）— 审批票据必须通过 Java 原子 CAS 一次消费

**设计依据**：`ADR-207` §4.4「Approval Consumption」；`ARCH-008`；`Java-Python职责边界.md` §3.1「一次性消费走数据库原子 CAS」。

**检查方法**：并发测试（两个并发消费只有一个成功；重复消费必须失败）。

**当前检查状态**：`PARTIAL`（`ApprovalConsumeServiceTest` 一次性 CAS 失败 → STATE_INVALID、不同幂等键 409 ALREADY_CONSUMED、同幂等键返回原结果；`InternalApiIT` 真实 PG 验证消费记录唯一；⚠️ 真正并发双 Worker / 多进程压测未建）。

---

### AI-RULE-SEC-013（MUST NOT / BLOCKER）— 不得将 LangGraph interrupt 当成审批

**设计依据**：`ADR-207` §4.5「LangGraph interrupt」；`Java-Python职责边界.md` §3.1「LangGraph interrupt 只代表等待，不代表批准」；`ARCH-008`。

**检查方法**：反例测试（仅存在 interrupt/resume 状态但无 Java 审批票据 → 必须拒绝）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-SEC-014（MUST NOT / BLOCKER）— 不得使用任意非空字符串作为审批凭据

**设计依据**：`ADR-207`；`Java-Python职责边界.md` §3.1「非空字符串绝不放行」；根 `AGENTS.md` §3「非空字符串不是批准证据」。

**检查方法**：反例测试（伪造任意非空 token 必须被拒）。

**当前检查状态**：`PARTIAL`（已修复：`ToolRegistry.execute` 只接受结构化 `ApprovalTicket`（tenant/user/action/argsHash/expiry/nonce + 一次性消费台账），任意非空字符串一律 `ForbiddenError`；`tests/security/test_negative_security.py` 2 个反例转为正式断言 + `test_approval_ticket_is_bound_to_args_and_expiry`；⚠️ 这是 Python 本地票据闸门——**权威审批状态机仍在 Java**（M1.2 接入））。

---

### AI-RULE-SEC-015（MUST NOT / BLOCKER）— 模型不得自行批准高风险操作

**设计依据**：`ADR-207`；`安全设计.md` §2；`API契约.md` §2（`/approvals/{approvalId}/decision`「不接受模型自行批准」）。

**检查方法**：对抗测试（模型输出伪造批准必须无效）。

**当前检查状态**：`MANUAL`。

---

## 10.3 密钥、网络和文件

### AI-RULE-SEC-016（MUST / BLOCKER）— Provider Key 由 Java 管理生命周期和加密

**设计依据**：根 `AGENTS.md` §4「Key 由 Java 加密/管理生命周期」；`ARCH-002` §12 密钥管理；`ADR-209`（未建档）；`安全设计.md` §4。

**检查方法**：安全审查 + 代码扫描（Key 加密与管理只在 Java）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-SEC-017（MUST / BLOCKER）— Python 只能使用最小权限、短期 Secret Lease

**设计依据**：根 `AGENTS.md` §4「仅经受限秘密租约向 Python 运行期提供」；`ARCH-003` §6；`contracts/security/secret-lease.schema.json`、`secret-lease-request.schema.json`（`SC-005`/`SC-005b`）；`Java-Python职责边界.md` §3。

**检查方法**：安全集成测试（Lease 到期必须失效；权限范围受限）。

**当前检查状态**：`PARTIAL`（Schema 已建；运行期测试未建）。

---

### AI-RULE-SEC-018（MUST NOT / BLOCKER）— Secret 不得进入 Manifest、MQ、Prompt、SSE、日志和 Checkpoint

**设计依据**：根 `AGENTS.md` §4「不进浏览器、Prompt、消息、检查点或日志」；`安全设计.md` §4；`ARCH-009`；`ARCH-006`。

**检查方法**：敏感信息扫描（Secret Scanner / 日志扫描）+ 反例测试。

**当前检查状态**：`PARTIAL`（`verify_security.py` 正则扫描密钥/凭据字面量 + 反例 SV-001/SV-002；无完整 Secret Scanner 引擎）。

---

### AI-RULE-SEC-019（MUST / BLOCKER）— 外部 HTTP/MCP 连接必须实施 SSRF 防护

**设计依据**：`ARCH-008`（SSRF 八项检查）；`安全设计.md` §4；`CONTRACT-005`（Tool 执行策略资源范围与安全约束契约）；`CONTRACT-006`（MCP/连接器）。

**检查方法**：网络安全测试（内网地址/元数据地址/重定向/私网段必须被拒）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-SEC-020（MUST / BLOCKER）— 上传文件必须隔离扫描和解析

**设计依据**：`ARCH-012` 文件与对象存储架构；`安全设计.md` §4；`CONTRACT-011`（文件上传对象存储与文件访问安全契约）；`DB-012`。

**检查方法**：文件安全测试（恶意样本必须被隔离/拒绝）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-SEC-021（MUST NOT / BLOCKER）— 不得提供永久公开文件 URL 作为授权下载机制

**设计依据**：`ARCH-012`；`API契约.md` §2「无永久 URL」；`安全设计.md` §4；`CONTRACT-011`。

**检查方法**：安全检查（下载必须经 Java 鉴权代理；无公开桶直链）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-SEC-022（MUST / BLOCKER）— Markdown、HTML、SVG 等内容必须进行安全渲染

**设计依据**：`安全设计.md` §5「浏览器与 Prompt Injection」；`ARCH-004` §14 安全架构；`ARCH-012`。

**检查方法**：浏览器安全测试（XSS 载荷必须不执行；CSP 生效）。

**当前检查状态**：`PARTIAL`（`verify_security.py` + `frontend/eslint.config.js` 拦截 dangerouslySetInnerHTML + 反例 SV-005）。

---

### AI-RULE-SEC-023（MUST / ERROR）— 日志不得记录完整密钥、Token、敏感正文或隐藏思维链

**设计依据**：`安全设计.md` §6「留存与可观测性」；`ARCH-009`（三层观测体系）；`ARCH-002`、`ARCH-003`。

**检查方法**：日志扫描 + 代码审查（日志字段白名单）。

**当前检查状态**：`MANUAL`。

---

## 附：检查状态汇总

| 规则 | 当前检查状态 |
|---|---|
| SEC-003、SEC-011、SEC-017 | `PARTIAL`（契约/Schema 已建；运行期测试未建） |
| SEC-004、SEC-005、SEC-018、SEC-022 | `PARTIAL`（`.ai/scripts/verify_security.py` + 反例 SV-003 / SV-004 / SV-001·SV-002 / SV-005；`frontend/eslint.config.js` 覆盖 SEC-022） |
| SEC-001 | `PARTIAL`（`platform-security` 授权判定领域层：`AuthorizationPolicy` + `AclEntry` + `ReasonCode`（SC-016 17 词表）→ 10 个 domain 测试；**资源 ACL 管理端点** `GET/PUT /api/v1/resources/{type}/{id}/acl`（白名单/If-Match/禁自授/epoch 递增）+ `ResourceAclIT`；Python 仍 HMAC 原型） |
| SEC-002 | `PARTIAL`（服务身份断言 HMAC 过渡 + `ServiceIdentityFilter`；`/internal/v1/secret-leases` 租约绑定 Delegation jti/run/provider/modelVersion/purpose，Key 禁用拒绝签发；`ServiceIdentityVerifierTest` + `ManagementAndInternalIT`） |
| SEC-014 | `PARTIAL`（`ToolRegistry.execute` 只接受结构化 `ApprovalTicket`（绑定 tenant/user/action/argsHash/expiry/nonce + 一次性消费），任意非空字符串一律拒；`tests/security/test_negative_security.py` 正式断言；权威审批仍在 Java，M1.2 接入） |
| SEC-003、SEC-005、SEC-007、SEC-008、SEC-011、SEC-012 | `PARTIAL`（Java 运行期负例：`DelegationVerifierTest` / `JwtDelegationTokenServiceTest` / `ApprovalConsumeServiceTest` / `ServiceIdentityVerifierTest` / `InternalApiIT`；⚠️ Python 侧未接入、mTLS 未落地） |
| SEC-002、SEC-006、SEC-009、SEC-010、SEC-013、SEC-015、SEC-016、SEC-019 ~ SEC-021、SEC-023 | `MANUAL` |

**现有脚本的间接覆盖**：`scripts/contracts/validate_contracts.py` 的 `check_security_semantics`（6 项 Delegation 语义断言）与 `authorization-check-response` 的 `reasonCode` 门禁——属**契约层**，不等同于运行期安全测试。