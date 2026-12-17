# .ai/fixtures/architecture-violations —— 架构违规反例集

| 属性 | 内容 |
|---|---|
| 用途 | 证明 `.ai/scripts/verify_architecture.py` 真能拦住违规代码（正例 PASS + 反例 FAIL） |
| 规则来源 | `AI-GOV-001` §18「每个自动化规则必须具备两种验证：正例 / 反例」 |
| 建立日期 | 2026-12-17 |

> ⚠️ 反例是**故意违规**的样本，只放在 `.ai/fixtures/` 下隔离，不得进入生产模块。
> 验证方式：用 `--root <临时目录>` 构造最小仓库，运行检查器应 FAIL。

## 反例清单

| # | 目录/文件 | 违规规则 | 期望结果 |
|---|---|---|---|
| AV-001 | `case-frontend-internal-api/frontend/src/bad.ts` | `AI-RULE-ARCH-006`（React 访问 `/internal/v1`） | `verify_architecture.py` FAIL |
| AV-002 | `case-frontend-localstorage/frontend/src/bad.ts` | `AI-RULE-FE-005`（localStorage 存 token） | `verify_architecture.py` FAIL |
| AV-003 | `case-python-domain-framework/python-ai/src/ai_platform/modules/rag/domain/bad.py` | `AI-RULE-ARCH-011`（domain 依赖框架） | `verify_architecture.py` FAIL |
| AV-004 | `case-rag-langgraph/python-ai/src/ai_platform/modules/rag/engine.py` | `AI-RULE-PY-012`（RAG 绑定 langgraph） | `verify_architecture.py` FAIL |
| AV-005 | `case-python-platform-db/python-ai/src/ai_platform/core/bad.py` | `AI-RULE-PY-007`（连接串指向 platform_db） | `verify_architecture.py` FAIL |
| AV-006 | `case-agent-workflow-cycle/python-ai/src/ai_platform/modules/{agent,workflow}/*.py` | `AI-RULE-ARCH-013`（双向依赖） | `verify_architecture.py` FAIL |
| AV-007 | `case-python-reverse-dependency/python-ai/src/ai_platform/modules/rag/engine.py` | `AI-RULE-PY-001` / `PY-003`（modules 反向依赖 infrastructure） | `verify_dependencies.py` FAIL `[PY-001]` |
| AV-008 | `case-provider-sdk-in-business/python-ai/src/ai_platform/modules/agent/runtime.py` | `AI-RULE-PY-004` / `PY-005`（业务模块直接 import openai） | `verify_dependencies.py` FAIL `[PY-005]` |
| AV-009 | `case-java-forbidden-sdk/backend-java/pom.xml` | `AI-RULE-ARCH-003` / `JAVA-007`（Java 引入 Spring AI） | `verify_dependencies.py` FAIL `[ARCH-003/JAVA-007]` |
| AV-010 | `case-java-engine-db/backend-java/platform-bootstrap/src/main/resources/application.yml` | `AI-RULE-JAVA-004`（Java 连接 ai_engine_db） | `verify_dependencies.py` FAIL `[JAVA-004]` |

## 验证命令（由 `run_fixtures.py` 自动执行）

```bash
python .ai/fixtures/run_fixtures.py
```

`run_fixtures.py` 会将每个 case 复制到临时目录（仅含最小文件），运行对应检查器，
**期望 FAIL**；若检查器没拦住（PASS）→ 该反例验证失败。