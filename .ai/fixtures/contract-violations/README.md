# .ai/fixtures/contract-violations —— 契约一致性违规反例集

| 属性 | 内容 |
|---|---|
| 用途 | 证明 `.ai/scripts/verify_contracts.py` 真能拦住契约边界/一致性违规 |
| 规则来源 | `AI-GOV-001` §18 |
| 建立日期 | 2026-12-17 |

## 反例清单

| # | 目录 | 违规规则 | 期望结果 |
|---|---|---|---|
| CV-001 | `case-public-internal-path/` | `AI-RULE-API-001`（Java 公网路径含 `/internal/`） | `verify_contracts.py` FAIL `[API-001]` |
| CV-002 | `case-internal-wrong-prefix/` | `AI-RULE-API-001`（内部 API servers.url 非 `/internal/`） | `verify_contracts.py` FAIL `[API-001]` |
| CV-003 | `case-unregistered-error-code/` | `AI-RULE-API-011`（模块视图引用未注册错误码） | `verify_contracts.py` FAIL `[API-011]` |
| CV-004 | `case-reason-code-drift/` | `AI-RULE-DATA-*`（SC-004 enum 与 SC-016 词表不一致） | `verify_contracts.py` FAIL `[DATA]` |

## 验证

```bash
python .ai/fixtures/run_fixtures.py
```