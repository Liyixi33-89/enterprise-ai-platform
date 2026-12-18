# 04-frontend —— React 前端规则（FE）

| 属性 | 内容 |
|---|---|
| 规则域 | `FE`（React 前端） |
| 规则数量 | **10 条**（`AI-RULE-FE-001` ~ `AI-RULE-FE-010`） |
| 注册表 | `.ai/governance/AI-GOV-001-开发约束规则清单.md` |
| 版本 | V1.0-DRAFT |
| 建立日期 | 2026-12-17 |
| 技术基线 | React / TypeScript Strict / Vite（版本以 `版本基线.md` 记录为准） |

> ⚠️ **当前事实（2026-12-18 更新）**：`frontend/` 已接入 Java 网关——`auth-store`（Zustand，accessToken 只存内存）+ 登录页 + 租户页（`/api/v1/auth/login`、`/api/v1/auth/me`、`/api/v1/tenants`）；`API_BASE=/api/v1`；五个原型页过渡仍走 `/api/v1/ai`（`legacyRequest`）。ESLint 安全规则已建；Playwright 冒烟 3 条已重写（登录守卫）；CSP 浏览器验证未建。

---

## 0. 权威基线（只读引用）

| 主题 | 唯一真源 |
|---|---|
| 前端架构 | `docs/03-前端架构/ARCH-004-React前端应用架构.md`（§4 工程结构、§6 身份认证和授权、§7 API 通信、§8 状态、§9 SSE、§14 安全架构、§15 错误处理） |
| 公网/内部 API 边界 | `docs/07-接口与事件契约/API契约.md` §1；`ARCH-004`；根 `AGENTS.md` §3 |
| 契约类型生成 | `docs/07-接口与事件契约/CONTRACT-002`；`API契约.md` §8「生成与兼容」 |
| 安全 | `docs/09-安全设计/安全设计.md` §5「浏览器与 Prompt Injection」 |

---

### AI-RULE-FE-001（MUST / ERROR）— TypeScript 必须启用 Strict 模式

**设计依据**：`ARCH-004` §3 技术选型；根 `AGENTS.md` §5「前端：strict typecheck、lint、build、Vitest、Playwright」；`AI-Agent开发规范.md` §4「React/TS strict」。

**检查方法**：TypeScript Compiler（`tsconfig.json` `"strict": true`；`tsc --noEmit` 需通过）。

**当前检查状态**：`PARTIAL`（`frontend` 有 typecheck 脚本；`scripts/verify.py` 调用 `pnpm run typecheck`，但当前 `verify.py` 仍指向旧 backend/Maven，需 M0.1 修复——见 `版本基线.md` §4）。

---

### AI-RULE-FE-002（MUST / WARNING）— 页面和业务功能采用 Feature-based 模块组织

**设计依据**：`ARCH-004` §4 前端工程结构；`AGENTS.md` §5；`AI-Agent开发规范.md` §4。

**检查方法**：ESLint、自定义检查（feature 目录约定）；代码审查。

**当前检查状态**：`MANUAL`（ESLint 基础配置已建（`frontend/eslint.config.js`），但 Feature-based 目录规约规则未建，仍为人工审查）。

---

### AI-RULE-FE-003（MUST / WARNING）— 服务端状态通过统一 Query 层管理

**设计依据**：`ARCH-004` §8 服务端状态与本地状态；根 `AGENTS.md` §4「Query 服务端缓存 / Zustand 编辑」。

**检查方法**：代码审查（服务端数据走 Query 层，不散落多处 fetch）。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-FE-004（MUST / WARNING）— 编辑器本地状态与服务端状态明确分离

**设计依据**：`ARCH-004` §8；根 `AGENTS.md` §4。

**检查方法**：代码审查。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-FE-005（MUST NOT / BLOCKER）— 不得将 Bearer Token 或 Provider Key 存入 localStorage

**设计依据**：根 `AGENTS.md` §3「浏览器只访问 Java 公网 API」、§4「Key … 不进浏览器、Prompt、消息、检查点或日志」；`ARCH-004` §14 安全架构；`API契约.md` §1「浏览器 Bearer 只内存」；`安全设计.md` §4。

**检查方法**：安全扫描（搜索 `localStorage` / `sessionStorage` 与 token/key 组合）+ 反例样本必须 FAIL。

**当前检查状态**：`PARTIAL`（`verify_architecture.py` + `frontend/eslint.config.js` 检查 localStorage/sessionStorage + 反例 AV-002）。

---

### AI-RULE-FE-006（MUST NOT / BLOCKER）— 不得将 Token、Key 或敏感参数放入 URL

**设计依据**：`API契约.md` §1「不在 URL 放 Prompt/message/Key/token」；`ARCH-004` §7；`安全设计.md` §5；`ADR-212`（消息/Token 不放 URL，见 `架构决策记录.md` §2）。

**检查方法**：安全扫描（URL 拼接敏感参数）+ 反例样本必须 FAIL。

**当前检查状态**：`PARTIAL`（`verify_security.py` + `frontend/eslint.config.js` 拦截 URL 中的 token/key + 反例 SV-006）。

---

### AI-RULE-FE-007（MUST / ERROR）— 用户身份切换时清理相关 Query、Store、Editor、SSE 状态

**设计依据**：根 `AGENTS.md` §4「身份变化清请求 / SSE / cache / editor」；`ARCH-004` §6、§8、§9。

**检查方法**：E2E（Playwright 身份切换场景）+ 代码审查。

**当前检查状态**：`MANUAL`（Playwright E2E 未建立）。

---

### AI-RULE-FE-008（MUST NOT / BLOCKER）— 不得通过隐藏按钮代替服务端授权

**设计依据**：根 `AGENTS.md` §4「前端不能通过隐藏按钮授予安全权限」；`ARCH-004` §6；`安全设计.md` §1；`AI-GOV-001` §10 `AI-RULE-SEC-001`。

**检查方法**：安全集成测试（隐藏按钮后仍直接调用 API 应被服务端拒绝）+ 代码审查。

**当前检查状态**：`MANUAL`。

---

### AI-RULE-FE-009（MUST / ERROR）— 共享 API 类型从正式契约生成或同步

**设计依据**：根 `AGENTS.md` §4「OpenAPI 双服务契约生成 TS」、§5「前端：…OpenAPI 双服务契约生成 TS」；`API契约.md` §8「生成与兼容」；`ARCH-004` §7。

**检查方法**：OpenAPI Diff（生成物与 `contracts/openapi/**` 一致）+ 代码审查。

**当前检查状态**：`MANUAL`（无生成管线；`contracts/openapi` 已有 3 个 OpenAPI 文件）。

---

### AI-RULE-FE-010（MUST NOT / ERROR）— 不得将生成的 TypeScript 类型当作运行时输入校验

**设计依据**：根 `AGENTS.md` §4「生成类型不等于运行时校验」；`API契约.md` §8；`CONTRACT-002`。

**检查方法**：Schema 测试（运行时必须另有 JSON Schema / 校验逻辑）；代码审查。

**当前检查状态**：`MANUAL`。

---

## 前端质量门禁（对应 `AI-GOV-001` §7）

| 门禁 | 当前现状（`版本基线.md` §1、§4） |
|---|---|
| Typecheck | 有脚本（`npm run typecheck`）；历史日志仅证原型 |
| ESLint | 有脚本（`npm run lint`）；安全自定义规则未建 |
| Vitest | 有脚本（`npm run test`）；历史 16 项只证原型部分行为 |
| Build | 有脚本（`npm run build`） |
| Playwright | 有脚本（`npm run test:e2e`）；本轮未跑 |
| CSP 实际浏览器验证 | **未建立** |

---

## 附：检查状态汇总

| 规则 | 当前检查状态 |
|---|---|
| FE-001 | `PARTIAL`（typecheck 脚本存在；`verify.py` 需 M0.1 修复） |
| FE-005、FE-006 | `PARTIAL`（`verify_architecture.py` / `verify_security.py` + `frontend/eslint.config.js` + 反例 AV-002 / SV-006） |
| FE-002 ~ FE-004、FE-007 ~ FE-010 | `MANUAL`（FE-007 部分：登出清空 auth store/令牌；E2E 身份切换场景未建） |

> 不得把历史 16 项前端测试日志写成「FE 规则已 VERIFIED」。