# Compatibility 契约索引

> **机器可读真源在** `contracts/compatibility/`。本目录只放说明与索引。

## 文件规划

| 文件 | 内容 | 状态 |
|---|---|---|
| `contracts/compatibility/version-policy.yaml` | HTTP 主版本 / MQ Schema 版本策略 | ⏳ 待建 |
| `contracts/compatibility/breaking-change-policy.md` | 破坏性变更规则 | ⏳ 待建 |
| `contracts/compatibility/deprecated-contracts.yaml` | 已废弃字段与事件清单 | ⏳ 待建 |
| `contracts/compatibility/compatibility-matrix.yaml` | 每个契约的兼容规则与消费者清单 | ⏳ 待建 |
| `contracts/compatibility/fixtures/positive/` | 正向样例（契约测试共用） | 📁 空 |
| `contracts/compatibility/fixtures/negative/` | 负向样例 | 📁 空 |

## 为什么不能只存一份「版本说明」

一份版本说明文档回答不了这些问题：

| 问题 | 需要的机制 |
|---|---|
| 「这个字段能删吗？」 | 逐契约的 `allowFieldRemoval` 规则 |
| 「新增枚举值算兼容吗？」 | 逐契约的 `allowEnumAddition` 规则 |
| 「谁在消费这个契约？」 | `consumers` 清单 |
| 「改坏了 CI 会拦吗？」 | 新旧 Schema 对照的 fixtures |
| 「哪些已经废弃？」 | `deprecated-contracts.yaml` |

## 兼容规则样例

```yaml
contract:
  name: RunStatusChanged
  currentVersion: "1.0"
  compatibility:
    allowOptionalFieldAddition: true
    allowFieldRemoval: false
    allowTypeChange: false
    allowEnumRemoval: false
    allowEnumAddition: false      # 见下方说明
  consumers:
    - java-platform
```

### ⚠️ 新增枚举值**不一定**兼容

这是最容易被误判为「无破坏」的变更。

| 场景 | 是否兼容 | 原因 |
|---|---|---|
| 消费者用 `switch` 全覆盖枚举，无 `default` | ❌ 不兼容 | 新值导致未处理分支 |
| 消费者有 `default: 忽略` 分支 | ✅ 兼容 | 安全降级 |
| 状态机消费者，未知状态无法映射 | ❌ 不兼容 | 可能误判为终态 |

因此默认 `allowEnumAddition: false`，需**逐个契约显式放开**并说明消费者已具备处理能力。

## 四级验收（`API-000` §12）

| 等级 | 内容 | 通过条件 | 当前 |
|---|---|---|---|
| L1 结构完整 | 文件与目录存在 | 约定文件已建立 | 🚧 目录已建 |
| **L2 语法有效** | YAML / JSON | 解析器正常读取 | ✅ 已实现 |
| **L3 语义有效** | Schema / 引用 | 引用完整、约束正确、样例通过 | ✅ 已实现 |
| **L4 兼容有效** | 版本与消费者 | 新旧版本兼容检查通过 | ❌ **未实现** |

L4 需要：新旧 Schema 同时存在 + 消费者清单 + 自动 diff 规则。当前只有 L2/L3。

## 与其他层的关系

```
contracts/compatibility/
    ├── 消费 API-000 的映射表（哪些契约存在）
    ├── 消费 contracts/openapi/ 与 contracts/events/（被检查对象）
    └── 被 scripts/contracts/check_compatibility.py 读取（待建）
```

## 验证

```bash
python scripts/contracts/validate_contracts.py   # L2 + L3
# python scripts/contracts/check_compatibility.py  # L4（待建）
```