# Security 契约索引

> **机器可读真源在** `contracts/security/`。本目录只放说明与索引。

## 七个安全结构（**不得合并成一个大 JSON**）

它们的生命周期、签发主体、安全用途完全不同。

| 对象 | 文件 | 签发方 | 生命周期 | 归属文档 |
|---|---|---|---|---|
| Delegation | `delegation.schema.json` | Java | 短期 | API-010 / ADR-206 |
| Manifest | `manifest.schema.json` | Java（固化为版本） | 不可变 | API-007 / ADR-205 |
| Validation Receipt | `validation-receipt.schema.json` | Python | 短期 | API-007 / ADR-205 |
| Secret Lease 请求 | `secret-lease-request.schema.json` | Java | 即时 | API-010 |
| Secret Lease 响应 | `secret-lease-response.schema.json` | Java | 短期，`no-store` | API-010 |
| Approval Ticket | `approval-ticket.schema.json` | Java | **一次性** | API-009 / ADR-207 |
| Authorization Context | `authorization-context.schema.json` | Java（查询结果） | 即时 | API-010 |

### 为什么不能合并

| 维度 | Delegation | Manifest | Approval Ticket |
|---|---|---|---|
| 签发方 | Java | Java | Java |
| 生命周期 | 短期（分钟级） | **不可变**（版本化） | **一次性**（消费即废） |
| 核心作用 | 传递用户授权上下文 | 冻结配置快照 | 授权高风险动作 |
| 失效方式 | 过期 / 撤权 | 版本被替换（旧版仍可审计） | CAS 消费 |
| 可重放 | 是（有效期内） | 是（只读） | **否** |

合并会导致：无法独立演进、无法单独审计、一个字段变更牵连全部。

## Delegation 校验链（不可跳步）

```
Java 签发 Delegation
        ↓
Python 验证签名与服务身份（mTLS）
        ↓
校验 tenant / user / run / manifestHash
        ↓
动态检查当前授权（authEpoch）
        ↓
执行受保护动作
```

**每一步都不可省略**。特别是最后一步：Delegation 有效 ≠ 当前仍有权限。

## 硬规则

| # | 规则 | 依据 |
|---|---|---|
| S1 | **Delegation 不得扩大用户权限**：`P_delegation ⊆ P_user ∩ P_resource ∩ P_operation` | `API契约.md` §5 |
| S2 | 长任务须向 Java **重新授权**，而非延长旧 Token | 同上 |
| S3 | 服务身份 **不等于** 用户授权 | 同上 |
| S4 | 消费后崩溃通过 `logicalCallId` / 外部业务键恢复，**不重新发副作用请求** | 同上 |
| S5 | Secret Lease 响应必须 `no-store`，响应体不得带明文长期密钥 | `ARCH-011` §17.3 |
| S6 | Approval Ticket 消费是 **CAS 一次性**，绑定 `manifestHash` / `payloadHash` / `action` / `nonce` | ADR-207 |

## ⚠️ Token 技术方案未冻结

`API契约.md` §5 明确：

> Token 具体格式（JWT / PASETO / 其他）与签名算法、密钥管理方案**尚未冻结**，见 `ADR-206` 与 `BLOCK-ADR206-003/005`。

因此 `delegation.schema.json` 只定义**逻辑字段与校验语义**，不绑定具体 Token 编码：

```
iss / aud / sub / tenantId / userId / runId / manifestHash
allowedActions / resourceScopes / authEpoch / iat / nbf / exp / jti
```

> 当前 HMAC 原型不满足此协议（`API契约.md` §5 原文）。

## 验证

```bash
python scripts/contracts/validate_contracts.py
```