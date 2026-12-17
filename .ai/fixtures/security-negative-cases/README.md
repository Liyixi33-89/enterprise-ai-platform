# .ai/fixtures/security-negative-cases —— 安全负例集

| 属性 | 内容 |
|---|---|
| 用途 | 证明 `.ai/scripts/verify_security.py` 能拦住安全违规（正例 PASS + 反例 FAIL） |
| 规则来源 | `AI-GOV-001` §18「正例 / 反例」 |
| 规则 | `AI-RULE-SEC-004 / SEC-005 / SEC-018 / SEC-022 / FE-006` / `SEC-023` |
| 建立日期 | 2026-12-17 |

> ⚠️ 反例是**故意违规**的样本，只放在 `.ai/fixtures/` 下隔离，不得进入生产模块。
> 验证方式：由 `.ai/fixtures/run_fixtures.py` 复制到临时目录，运行 `verify_security.py` 必须 FAIL。

## 反例清单

| # | 目录 | 违规规则 | 期望结果（`verify_security.py`） |
|---|---|---|---|
| SV-001 | `case-secret-literal/` | `AI-RULE-SEC-018`（代码含 `sk-…` 密钥形态字面量） | FAIL `[SEC-018]` |
| SV-002 | `case-hardcoded-credential/` | `AI-RULE-SEC-018`（硬编码 api_key 字面量） | FAIL `[SEC-018]` |
| SV-003 | `case-bare-trust-header/` | `AI-RULE-SEC-004`（裸 Header 当授权依据） | FAIL `[SEC-004]` |
| SV-004 | `case-jwt-no-verify/` | `AI-RULE-SEC-005`（JWT 解码未验签） | FAIL `[SEC-005]` |
| SV-005 | `case-dangerous-html/` | `AI-RULE-SEC-022`（`dangerouslySetInnerHTML`） | FAIL `[SEC-022]` |
| SV-006 | `case-secret-in-url/` | `AI-RULE-FE-006`（Token/Key 放入 URL query） | FAIL `[FE-006]` |

## 验证

```bash
python .ai/fixtures/run_fixtures.py
```