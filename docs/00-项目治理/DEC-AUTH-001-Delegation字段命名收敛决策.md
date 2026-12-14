# DEC-AUTH-001 Delegation 字段命名收敛决策

| 属性 | 内容 |
|---|---|
| 决策编号 | DEC-AUTH-001 |
| 决策主题 | Delegation 字段命名冲突收敛；补两 epoch；单资源改资源数组 |
| 文档状态 | `CONFIRMED` |
| 决策日期 | 2026-12-14 |
| 关联文件 | ADR-206 §8.1、`权限矩阵-PRD-FIX-002.md` §5、`AUTH-SPEC-001` §12.2、`DEC-PRD-002` §6 |
| 冲突来源 | `DEC-PRD-002` §6「未解决的一致性问题」 |

---

## 1. 冲突原貌

同一份 Delegation，三份文档三种写法：

| 来源 | 字段集 | 风格 |
|---|---|---|
| 权限矩阵 §5.3 | `delegation_id` / `issuer` / `subject_id` / `tenant_id` / `audience` / `actions` / `resource_scope` / `issued_at` / `expires_at` / `jti` / `manifest_hash` | 业务命名 |
| ADR-206 §8.1 | `iss` / `sub` / `aud` / `jti` / `iat` / `nbf` / `exp` / `tenant_id` / `actor_service` / `resource_type` / `resource_id` / `actions` / `run_id` / `platform_task_id` / `manifest_hash` / `approval_ref` / `scope` / `trace_id` | JWT 风格 |
| AUTH-SPEC-001 §12.2 | `iss` / `aud` / `sub` / `tenant_id` / `run_id` / `manifest_hash` / `actions` / `resources` / `auth_epoch` / `permission_epoch` / `iat` / `exp` / `jti` | JWT 风格 + 两 epoch |

---

## 2. 裁定

### 2.1 唯一真源：ADR-206 §8.1

**裁定**：Delegation 字段定义**唯一真源为 ADR-206 §8.1**。

理由：

1. ADR-206 是**已建档的正式 ADR**，且已被 158 处引用，改动成本最高。
2. ADR 是架构决策载体，字段契约属架构层，不属于产品 PRD。
3. 采用 JWT 标准声明（`iss`/`sub`/`aud`/`exp`）可直接映射到主流 Token 库，减少自研解析。

**处置**：

- 权限矩阵 §5 改为**语义映射表**，明确标注「不得作为字段定义使用」。
- AUTH-SPEC-001 §12.2 保留为「产品视角最小必填集」，命名与 ADR-206 一致。

### 2.2 但 ADR-206 本身有两处实质缺口，必须补

> **这不是命名风格问题，是安全问题。** 收敛过程中发现 ADR-206 缺失两个关键字段。

#### 缺口①：缺 `auth_epoch` / `permission_epoch`

| 场景 | 若缺 epoch 的后果 |
|---|---|
| 用户被移出角色 | 旧 Delegation 在 `exp` 前继续放行该用户操作 |
| 文档 ACL 被撤销 | 旧 Delegation 继续召回已撤权文档的检索结果 |
| 租户策略收紧 | 收紧对在途任务不生效 |

**裁定**：两者标为**「必须」**，补入 ADR-206 §8.1。

**校验规则**：Python 在**每个受保护动作前**比对 epoch 与 Java 当前值；不一致即拒绝并要求重新签发。**不能只依赖 `exp` 过期。**

#### 缺口②：`resource_type` + `resource_id` 单资源模型表达力不足

RAG 检索需要同时授权：Knowledge Base + Generation + 可达文档集合。**三个资源，单值字段表达不了。**

**裁定**：扩展为 `resources[]` 数组：

```json
{
  "resources": [
    { "resource_type": "knowledge_base", "resource_id": "kb-001" },
    { "resource_type": "generation", "resource_id": "gen-007" }
  ]
}
```

原单资源字段保留为**兼容说明**（等义于数组长度 1），新实现必须用数组。

### 2.3 顺带补入两个防委托滥用字段

| 字段 | 必要性 | 作用 |
|---|---|---|
| `delegation_depth` | 按场景 | 防无限链式委托（A→B→C→…） |
| `parent_jti` | 按场景 | 建立委托链，可追溯来源 |

---

## 3. 最终字段表（ADR-206 §8.1 修订后）

| 字段 | 必要性 | 说明 |
|---|---|---|
| `iss` / `sub` / `aud` / `jti` / `iat` / `exp` | 必须 | JWT 标准声明 |
| `nbf` | 建议 | 生效时间 |
| `tenant_id` | 必须 | 租户边界 |
| `actor_service` | 必须 | 代表用户执行的服务 |
| **`resources[]`** | **必须** | 资源授权数组（取代单资源） |
| `actions` | 必须 | 全局允许操作集 |
| **`auth_epoch`** | **必须** | 授权版本（ACL 变更递增） |
| **`permission_epoch`** | **必须** | 权限版本（主体权限变更递增） |
| `run_id` / `platform_task_id` | 按场景 | 执行关联 |
| `manifest_hash` / `approval_ref` / `scope` | 按场景 | 配置/审批/细化范围 |
| `trace_id` | 建议 | 链路追踪 |
| `delegation_depth` / `parent_jti` | 按场景 | 委托链控制 |

**总计 20 个字段**（原 18，+3 新增，-1 单资源合并）。

---

## 4. 已落地位置

| 文件 | 落地内容 | 状态 |
|---|---|---|
| `02-系统架构/ADR/ADR-206-...md` §8.1 | 补两 epoch、`resources[]`、`delegation_depth`、`parent_jti`；新增 §8.1.1 双 epoch 必要性说明；示例同步（含 RAG 多资源示例） | ✅ |
| `01-产品需求/权限矩阵-PRD-FIX-002.md` §5.2/§5.3 | 改为语义映射表；流程图校验字段改正式名；补两处实质缺口说明 | ✅ |
| `01-产品需求/AUTH-SPEC-001-...md` §12.2 | 标注真源；`resources[]` 与两 epoch 标为必填；补缺失后果表 | ✅ |
| `00-项目治理/DEC-PRD-002-权限模型决策.md` §6 | 冲突标记为已解决 | ✅ |

---

## 5. 一个仍未解决的边界

**`sub` 能否为服务身份？**

ADR-206 §8.1 定义 `sub` = 「用户主体」，同时有 `actor_service` 表示「代表用户执行的服务」。若场景是**纯服务调用（无最终用户）**，`sub` 应填什么？

| 方案 | 说明 | 风险 |
|---|---|---|
| A. `sub` 填服务 ID | 简单 | 与「用户主体」语义冲突，且 AUTH-SPEC-001 §11.2 明确禁止「服务身份替代用户授权」 |
| B. `sub` 必填用户，服务调用也必须有用户上下文 | 安全 | 定时任务/系统作业无用户时无法表达 |
| C. 增加 `sub_type` 区分 | 表达力强 | 增加校验分支 |

**本决策不裁定此项**（超出 Delegation 命名收敛范围），登记为 `DEC-AUTH-002` 待定。

---

## 6. 本轮未做

- ❌ 未裁定 `sub` 可否为服务身份（见 §5）
- ❌ 未确定 `auth_epoch` / `permission_epoch` 的递增粒度（租户级 / 用户级 / 资源级）
- ❌ 未修改 Java/Python 实现代码
- ❌ 未定义 Token 具体格式（JWT/PASETO，ADR-206 已声明待技术选型）

---

## 7. 变更记录

| 版本 | 日期 | 变更 |
|---|---|---|
| V1.0 | 2026-12-14 | 建立；裁定 ADR-206 为唯一真源；补 `auth_epoch`/`permission_epoch`/`resources[]`/`delegation_depth`/`parent_jti`；权限矩阵改语义映射；登记 `DEC-AUTH-002` 待定 |