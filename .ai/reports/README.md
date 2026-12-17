# `.ai/reports/` —— 执行证据归档

| 属性 | 内容 |
|---|---|
| 用途 | 存放**真实执行证据**：命令 + 退出码 + 结果；正例 PASS / 违规反例 FAIL 的配对记录 |
| 规则来源 | `AI-GOV-001` §2.3（`VERIFIED` 需正例 + 反例验证）、§19.2、§22「`.ai/reports/` 保存真实执行证据」 |
| 建立日期 | 2026-12-17 |

> ⚠️ **证据纪律**：报告里只能写**真实执行**过的命令与退出码。
> `NOT_RUN` / `BLOCKED` / `SKIP` 不得写成 `PASS`（`AI-RULE-CORE-008`）；缺环境标 `BLOCKED`。

---

## 1. 文件名约定

```
.ai/reports/<YYYY-MM-DD>-<topic>.md
```

例：`2026-12-17-ai-gov-gate-evidence.md`

## 2. 报告必填项

| 项 | 说明 |
|---|---|
| 日期 / 执行者 | 谁在什么时间跑的 |
| 环境 | OS / Python 版本 / Node 版本 / commit |
| 命令 | 原样命令 |
| 退出码 | 真实 exit code（0 / 非 0） |
| 结论 | `PASS` / `FAIL` / `BLOCKED` / `NOT_RUN` |
| 覆盖规则 | 对应 `AI-RULE-*` 与 fixture 编号（如 AV-001） |

## 3. 当前已归档

| 文件 | 内容 | 状态 |
|---|---|---|
| `2026-12-17-ai-gov-gate-evidence.md` | 5 个 `.ai/scripts` 检查器 + 23 反例 + ESLint 安全规则反向验证的实测记录 | `PASS`（见该文件） |

## 4. 尚未归档（如实）

- 运行期（真实 PostgreSQL / MQ / Provider）测试证据——对应实现尚未建立。
- CI/CD 流水线执行证据——未接入 CI。
- 各规则 `VERIFIED` 的逐条归档——当前仅覆盖 `.ai/scripts` 能测的 15 条规则（见 `AI-GOV-001` §19.1）。