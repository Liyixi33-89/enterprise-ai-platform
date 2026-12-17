# .ai/fixtures/database-violations —— 双库隔离违规反例集

| 属性 | 内容 |
|---|---|
| 用途 | 证明 `.ai/scripts/verify_database.py` 真能拦住违规 DDL/代码（正例 PASS + 反例 FAIL） |
| 规则来源 | `AI-GOV-001` §18 |
| 建立日期 | 2026-12-17 |

## 反例清单

| # | 目录 | 违规规则 | 期望结果 |
|---|---|---|---|
| DV-001 | `case-engine-table-in-platform/` | `AI-RULE-DB-001`（platform_db 出现 engine 前缀表） | `verify_database.py` FAIL `[DB-001]` |
| DV-002 | `case-engine-platform-table/` | `AI-RULE-DB-002`（ai_engine_db 出现平台前缀表） | `verify_database.py` FAIL `[DB-002]` |
| DV-003 | `case-cross-db-qualified/` | `AI-RULE-DB-003/004`（跨库限定名） | `verify_database.py` FAIL `[DB-003/004]` |
| DV-004 | `case-missing-tenant-id/` | `AI-RULE-DB-006`（业务表缺 tenant_id） | `verify_database.py` FAIL `[DB-006]` |
| DV-005 | `case-create-all-no-guard/` | `AI-RULE-PY-010`（create_all 无测试守卫） | `verify_database.py` FAIL `[PY-010]` |

## 验证

```bash
python .ai/fixtures/run_fixtures.py
```