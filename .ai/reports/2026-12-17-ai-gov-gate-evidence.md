# 2026-12-17 AI 工程治理门禁执行证据

| 属性 | 内容 |
|---|---|
| 日期 | 2026-12-17 |
| 执行者 | AI Agent（BoxCode）— 人工复核待做 |
| 环境 | Windows；Python 3.12.9；Node v24.14.1 |
| 仓库 | enterprise-ai-platform（main） |

> 本文件由本轮门禁命令**真实执行**输出采集写入；每行退出码为真实 exit code。
> `PASS` 仅代表该命令本次执行通过，不等于运行期验收。

## 1. 命令执行结果

| # | 命令 | 退出码 | 结果 | 末尾输出（摘要） |
|---|---|---|---|---|
| 1 | `python .ai/scripts/verify_architecture.py` | 0 | PASS |   [OK] PY-007: Python 无指向 platform_db 的连接串/配置（注释/docstring/错误文案不计） /   [NOT_APPLICABLE] 未发现 domain/ 目录（ARCH-011 暂无可评估对象） / === verify_architecture: PASS === |
| 2 | `python .ai/scripts/verify_database.py` | 0 | PASS |   [OK] DB-006: platform_db 表均含 tenant_id（sys_tenant/sys_user 例外） /   [OK] PY-010: create_all 调用均带测试环境守卫 / === verify_database: PASS === |
| 3 | `python .ai/scripts/verify_contracts.py` | 0 | PASS |   [OK] reasonCode: SC-016 17 词 ↔ SC-004 enum 一致 /   [OK] API-003: CONTRACT-001 引用 71 个 contracts/ 文件均存在 / === verify_contracts: PASS === |
| 4 | `python .ai/scripts/verify_security.py` | 0 | PASS |   [OK] FE-006: Token/Key 放入 URL — 无命中 /   [OK] 安全静态检查：0 违规 / === verify_security: PASS === |
| 5 | `python .ai/scripts/verify_dependencies.py` | 0 | PASS |   [OK] ARCH-003/JAVA-007: Java 构建文件 18 个，无模型/推理 SDK 依赖 /   [OK] JAVA-004: Java 源码/配置无 ai_engine_db 连接串 / === verify_dependencies: PASS === |
| 6 | `python .ai/scripts/verify_all.py` | 0 | PASS |  / ================ SUMMARY ================ / PASS: 5 个检查器全部通过 |
| 7 | `python .ai/fixtures/run_fixtures.py` | 0 | PASS |  / ================ FIXTURE SUMMARY ================ / PASS: 5 正例（真实仓库 5 个检查器）+ 23 反例 全部符合预期 |
| 8 | `python scripts/verify_docs.py` | 0 | PASS | PASS: 179 Markdown files; links, JSON, ER, dependencies, task IDs |
| 9 | `python scripts/contracts/validate_contracts.py` | 0 | PASS |  / ⚠️ L4 演进 diff 需 contracts/compatibility/baseline/（当前未建，已降级）； /    契约通过校验 ≠ 接口已实现（CONTRACT-001 §13.3）。 |
| 10 | `python database/scripts/check_ddl.py` | 0 | PASS | docs           docs 108 表 /  / === PASS === 结构 + 唯一约束 + C3 + C4 + M6 + migrations + rollback |
| 11 | `python scripts/testcases/validate_testcases.py` | 0 | PASS | PASS: 2 个用例集，48 条用例 |
| 12 | `frontend/node_modules/.bin/eslint .` | 0 | PASS | (无输出) |

## 2. 正例 / 反例配对（规则 ↔ 证据）

| 检查器 | 覆盖规则 | 正例（真实仓库） | 反例编号（必须 FAIL） |
|---|---|---|---|
| verify_architecture.py | ARCH-006 / ARCH-011 / ARCH-013 / PY-007 / PY-012 / FE-005 | PASS（上表 #1） | AV-001 ~ AV-006 |
| verify_database.py | DB-001 / DB-002 / DB-003·004 / DB-006 / PY-010 | PASS（上表 #2） | DV-001 ~ DV-005 |
| verify_contracts.py | API-001 / API-003 / API-011 / DATA reasonCode | PASS（上表 #3） | CV-001 ~ CV-004 |
| verify_security.py | SEC-004 / SEC-005 / SEC-018 / SEC-022 / FE-006 | PASS（上表 #4） | SV-001 ~ SV-006 |
| verify_dependencies.py | PY-001 / PY-004 / PY-005 / ARCH-003 / JAVA-004 / JAVA-007 / JAVA-010（PY-002 当前 NOT_APPLICABLE：无 domain 目录；Java 工程已建，构建文件 18 个已扫描） | PASS（上表 #5） | AV-007 → PY-001；AV-008 → PY-005 |
| frontend ESLint（eslint.config.js） | ARCH-006 / FE-005 / FE-006 / SEC-022 | PASS（上表 #12） | 临时探针反向验证（见 §3） |

## 3. ESLint 安全规则反向验证（实测）

- 探针：临时向 `frontend/src/__probe_bad.tsx` 写入 `localStorage.setItem(...)` + `fetch('/internal/v1/executions')`
- 结果：ESLint exit=1，报 `AI-RULE-FE-005` 与 `AI-RULE-ARCH-006`（已捕获）
- 删除探针后重跑：ESLint exit=0（恢复）

## 3A. Java 工程与 ArchUnit 门禁（2026-12-17 实测）

| 命令 | 退出码 | 结果 |
|---|---|---|
| `cd backend-java && mvn -o test` | 0 | PASS — 18 reactor 模块构建成功，8 tests PASS（common 3 + tenant 1 + bootstrap 4） |
| 其中 `ModuleArchTest` | 0 | 4 tests PASS（15 业务模块依赖集合 / common 边界 / domain 无框架 / api 不依赖 infrastructure） |
| 其中 `ArchRulesNegativeTest` | 0 | 3 tests PASS（违规反例被规则拦截：domain→Spring、api→infra、common→business） |
| 其中 `PlatformApplicationTest` | 0 | Spring Boot 3.5.5 上下文加载 PASS（Java 21.0.12 / Spring Boot 3.5.5 / ArchUnit 1.5.1） |
| `python .ai/scripts/verify_dependencies.py` | 0 | PASS — Java 18 个构建文件无禁用模型 SDK；无 `ai_engine_db` 连接串 |
| `python .ai/fixtures/run_fixtures.py` | 0 | PASS — 5 正例 + 25 反例（新增 AV-009 Java 禁用 SDK / AV-010 Java 连 ai_engine_db） |

> `verify_dependencies.py` 修复：`walk()` 按扩展名过滤，原 `{"pom.xml"}` 永不命中 → 改为扫描文件名 `pom.xml`（`_java_build_files`）。

## 3B. 第二轮：CI / verify.py / Import Linter / Security 配置（2026-12-17 下午实测）

| 命令 | 退出码 | 结果 |
|---|---|---|
| `python scripts/verify.py` | 0 | PASS — 9 步全绿（design docs / contracts / testcases / .ai governance / backend-java / frontend typecheck / lint / unit / build） |
| `cd python-ai && lint-imports`（PYTHONPATH=src;.） | 0 | 4 contracts kept（分层 / 禁止 Provider SDK / Agent↔Workflow 独立 / RAG 不 import langgraph） |
| Import Linter 反向探针（临时 `rag/__probe_bad.py` 写 `import langgraph`） | 1 | BROKEN（RAG 契约）；删除探针后恢复 4 kept |
| `cd python-ai && python -m ruff check .` | 0 | All checks passed（151 处生成物 E501/I001 已在 pyproject `migrations/versions/**` 豁免） |
| `cd python-ai && python -m mypy src apps` | 0 | Success: no issues found in 33 source files |
| `cd python-ai && python -m pytest` | 0 | 73 passed |
| `cd backend-java && mvn -o test` | 0 | 16 tests PASS（+SecurityConfigTest 3 / +ErrorResponseTest 1 / +details 断言） |
| `python scripts/contracts/validate_contracts.py` | 0 | PASS — 错误码 50 / 模块视图 14 / 引用 50（DEC-API-009 新增 INTERNAL） |

**本轮修复的真实缺陷**：

1. `scripts/verify.py` 原指向不存在的 `backend/`、缺工具 SKIP 后仍输出 PASS → 重写为 9 步 + `BLOCKED` 语义。
2. `GlobalExceptionHandler` 的 500 分支误用 `UPSTREAM_UNAVAILABLE`（503 语义）→ 按 `CONTRACT-015 §5.1` 应使用 `INTERNAL_UNEXPECTED_ERROR`；该码未在 `error-catalog.yaml` 登记 → 立 `DEC-API-009`：新增 `INTERNAL` 模块 + 该码（49→50 码），502/503/504 建议码映射冻结码；Java `ErrorCode` 补常量并改回。
3. `ErrorResponse` 原为普通类（仅 `error()`/`traceId()` 访问器）→ Jackson 无法序列化导致 `HttpMediaTypeNotAcceptableException`（406）被兜底处理器捕获；改为 record（+ `traceId` 字符串化），`ErrorResponseTest` 同步。
4. `SecurityConfig` 未配 `authenticationEntryPoint` → Spring Security 默认 403，契约要求未认证 401；补 `exceptionHandling` 显式 401/403。

## 3C. 第三轮：CI 真实运行 + M1.1 真实 PostgreSQL IT（2026-12-17 下午实测）

| 项 | 结果 |
|---|---|
| GitHub Actions CI（run `50007362544`，push `f1d8988`） | ✅ 4/4 job 成功：Java 30s / Python 40s / 契约+文档+.ai 14s / React 35s |
| CI 警告（非失败） | actions/checkout@v4 / setup-java@v4 等 target Node 20 deprecated（仅 annotate，不影响结果） |
| WSL PostgreSQL 16.16 新实例（15437, trust, `~/pgtest_it`） | ✅ 启动成功（旧 55436 实例是 16.15 旧进程，加载 16.16 的 `plpgsql.so` 报 `heap_datum_update_type` 未定义） |
| 空库 `platform_it_db`（0 表）→ Flyway 迁移 | ✅ `FlywayMigrationIT` PASS：82 业务表 + 7 内置角色 + 101 权限；另 1 张 `flyway_schema_history` |
| `V016__create_roles_and_grants.sql`（DEC 未立，依 `ADR-203 §5.1` + `DB-013 §5.2`） | ✅ 在真实 PG 上执行通过：3 角色 + `REVOKE CREATE FROM PUBLIC` + `REVOKE CONNECT FROM PUBLIC` + DML/只读授权 + `ALTER DEFAULT PRIVILEGES`；`R016` 回滚配对（`check_ddl.py` PASS） |
| `RoleIsolationIT`（双账号跨库拒绝） | ✅ 4 项断言全过：`platform_app_role` 连 engine 库被拒（permission denied）；无 DDL（CREATE TABLE 被拒）；`platform_readonly_role` 只读（INSERT 被拒）；`platform_app_role` 连 platform 库正常 |
| `scripts/verify.py`（11 步） | ✅ PASS（新增 `backend-java IT (Flyway/RoleIsolation)` 步骤；无可用 IT 库时 `BLOCKED`） |

**本轮发现的真实缺陷/漂移**：

1. 旧的 55436 PG 实例（16.15 进程）与磁盘 16.16 的 `plpgsql.so` 版本不一致 → 新建 16.16 实例（15437）解决；旧实例未动。
2. `V016` 初版写死库名 `platform_db` → IT 库叫 `platform_it_db` 时失败 → 改为 `current_database()` 动态取库名。
3. `PlatformApplicationTest` 的 `ErrorResponse` 序列化曾抛 `HttpMediaTypeNotAcceptableException`（已在上轮修）。
4. `DB-009 §2.2` 角色命名（`engine_app`/`platform_app`/`platform_migration`）与真源 `ADR-203 §5.1`（`*_role`）不一致 → 登记 `DEP-ADR203-004`（以 ADR-203 为准，DB-009 加差异说明）。

## 3D. 第四轮：M0.1 余项（2026-12-17 下午实测）

| 项 | 结果 |
|---|---|
| Python 版本校准 | `requires-python` / ruff `target-version` / mypy `python_version` → 3.12 |
| Python 锁文件 | `python-ai/uv.lock`（uv 0.12.10 `uv lock` → 72 packages，484 KB）；CI 改 `uv sync --frozen --extra dev` + `uv run --frozen` |
| Node engines | `frontend/package.json` `engines.node >=22.12.0`（Vite 8 / Vitest 5 要求）；npm 依赖树完整 |
| 运行期安全反例 | `python-ai/tests/security/test_negative_security.py`：2 个 `xfail(strict=True)`（假审批 SEC-014 / 后置 ACL DATA-001）→ `pytest` 结果 **73 passed, 2 xfailed**；缺陷修复后会自动 XPASS 提醒转正 |
| Python 静态 | ruff `All checks passed`；mypy `33 source files` 无问题；`.venv` 由 `uv sync --frozen --extra dev` 创建（gitignore 已覆盖） |
| IT 可重复性 | `FlywayMigrationIT` 增加 `resetEmptyDatabase()`（DROP/CREATE `platform_it_db`）→ 连续两次 `mvn test -Dtest=FlywayMigrationIT,RoleIsolationIT` 均 PASS |
| `scripts/verify.py` | 11 步 PASS（含 IT） |

**本轮发现的细节**：

- `uv run --frozen` 在本机 Windows 报 `拒绝访问 (os error -2147024891)`（安装 wheel trampoline 时被杀软/权限拦截）→ 改用 `uv sync --frozen --extra dev` + `.venv\Scripts\python.exe` 验证，ruff/mypy/pytest 全过（`uv run` 仅 CI Linux 使用）
- `uv pip install` 无 `--frozen` 选项 → CI 改用 `uv sync --frozen`（项目环境标准用法）

## 3E. 第五轮：engine 侧 Alembic 全链路 + 角色隔离（2026-12-17 下午实测）

| 项 | 结果 |
|---|---|
| 新 Alembic revision `7c1d9e4a2b30_engine_roles_and_grants` | ✅ `down_revision=2810645e0bca`；创建 `engine_owner_role`/`ai_engine_app_role`/`engine_readonly_role` + 授权 + `ALTER DEFAULT PRIVILEGES` |
| `PGPORT=15437 python scripts/verify_alembic_pg.py` | ✅ PASS — `alembic upgrade head` exit 0；与 ddl 等价：列 421（embedding 跳过）/ 索引 86 / 约束 193 |
| `PGPORT=15437 python scripts/verify_engine_roles_pg.py` | ✅ PASS — `ai_engine_app_role` 连本库成功（27 表）、连 platform 探测库被拒（permission denied）、无 DDL（CREATE TABLE 被拒）、`engine_readonly_role` 只读 |
| `python scripts/verify.py` | ✅ PASS 13/13（新增：python engine Alembic、python engine 角色隔离） |

**环境限制（如实）**：WSL PostgreSQL 16.16 无 `vector` 扩展（`pg_available_extensions` 无 `vector`，无 `postgresql-16-pgvector` 包）→ Alembic 验证按 `verify_alembic_pg.py` 内置降级（`Vector` → `TEXT`，验证后恢复），**真实 pgvector 扩展未验证**。

## 3F. 第六轮：M1.1 约束负例（2026-12-17 下午实测）

| 项 | 结果 |
|---|---|
| 新增 `TenantConstraintIT`（3 tests） | ✅ 真实 PostgreSQL：复合 tenant FK 跨租户拒绝 / 私有会话隔离 / 撤权与 auth_epoch |
| `复合tenantForeignKeY拒绝跨租户引用` | ✅ 跨租户 `(tenant_id, role_id)` 命中 `fk_sys_user_role_role` 被拒；同租户正例合法；不存在角色被拒 |
| `私有会话按租户隔离且owner必填` | ✅ 同租户按 tenant 查到、其它租户查不到；owner NULL 被 NOT NULL 拒；同租户 code 重复被 `uk_ai_conversation_code` 拒 |
| `撤权会话必须带撤销时间且authEpoch递增` | ✅ `status='REVOKED'` 无 `revoked_at` 被 `ck_auth_session_revocation` 拒；合法撤权通过；`auth_epoch=-1` 被 `ck_sys_user_auth_epoch` 拒；撤权后 epoch 0→1 |
| `mvn -o test -Dtest=FlywayMigrationIT,TenantConstraintIT` | ✅ 4 tests PASS（1 + 3） |
| `scripts/verify.py` | ✅ PASS 13/13（Java IT 步骤名更新为 `Flyway/RoleIsolation/TenantConstraint`） |

**实现要点**：PostgreSQL 中一条 SQL 失败会使当前事务进入 aborted 状态 → 每个负向断言用 `SAVEPOINT` 包裹、捕获 `SQLException` 后回滚到 savepoint 再继续（否则后续语句全部报 `current transaction is aborted`）。

## 3G. 第七轮：platform-security 授权判定领域层（2026-12-17 下午实测）

| 项 | 结果 |
|---|---|
| 新增 `platform-security` domain 类 | `AuthorizationDecision` / `AuthorizationStatus` / `ReasonCode`（SC-016 17 词表）/ `ActionCode` / `SecurityPrincipal` / `ResourceRef` / `AuthorizationResult`（SC-004 跨字段约束）/ `AclEntry` / `AuthorizationPolicy` |
| `AuthorizationPolicyTest`（10 tests） | ✅ PASS：全部通过→ALLOW/AUTHORIZATION_VALID；跨租户→TENANT_MISMATCH；无权限→PERMISSION_DENIED；permissionEpoch 不一致→STALE；ACL 显式 DENY 优先；ACL ALLOW 单独授权；DISABLED/过期 ACL 不生效；ROLE 主体按 roleIds 匹配；跨租户 ACL 不生效；结果类型强制 SC-004 约束 |
| `mvn -o test`（全 reactor） | ✅ BUILD SUCCESS，26 tests PASS（common 4 / tenant 1 / security 10 / bootstrap 11） |
| `python scripts/verify.py` | ✅ PASS 13/13 |

**设计对应**：`AUTH-SPEC-001 §8.4`（默认拒绝）/ `§9.3`（判定流程）/ `§9.4`（ALLOW/DENY/INDETERMINATE 不默认转 ALLOW）；`ARCH-002 §11.1`（principal 含 userId/tenantId/authEpoch/permissionEpoch）。**范围**：仅领域层（无持久化/API/认证）；Action Registry 状态、审批、Delegation 属 M1.2。

## 3H. 第八轮：修复两个已登记安全缺陷（2026-12-18）

| 缺陷 | 修复 | 验证 |
|---|---|---|
| **DATA-001** 后置 ACL（`RagEngine` 召回后才 `visible_to`） | `InMemoryVectorStore.search(..., principal=)` 在**召回前**做 ACL 过滤；`RagEngine.retrieve` 传 `principal` 并保留输出前二次校验（DATA-004） | 后置 ACL 反例转**正式断言**（不再 xfail）；受限文档不再挤掉授权文档 |
| **SEC-014** 假审批（`ToolRegistry` 只判 `approval_token` 非空） | 新增 `modules/tool/approval.py`：`ApprovalTicket`（approval_id/tenant_id/user_id/tool_version_id/action/args_hash/nonce/expiry）+ `args_hash`（canonical JSON sha256）+ `verify_ticket`（租户/用户/动作/参数哈希/nonce/过期校验）+ `ApprovalLedger`（一次性消费防重放）；`ToolRegistry.execute` 只接受 `ApprovalTicket`，任意非空字符串/非法类型 → `ForbiddenError`；API `ToolExecuteIn.approval_ticket` 结构化 DTO | `test_fake_approval_token_is_rejected` 转**正式断言** + 新增 `test_approval_ticket_is_bound_to_args_and_expiry`（改参数/过期/跨租户/跨用户/动作不匹配全部拒 + 重放拒） |

**测试结果**：`python -m pytest` → **76 passed**（此前 73 passed + 2 xfailed；2 个反例转正式断言，新增 1 个票据绑定测试）。
**静态**：ruff `All checks passed`；mypy 34 source files 无问题。
**统一门禁**：`python scripts/verify.py` → PASS 13/13。

**范围限制（如实）**：Python 的 `ApprovalLedger` 是本地票据闸门，**不是** Java 权威审批状态机；Java 侧 `ai_approval` 原子 CAS 消费属 M1.2。RAG 真实 pgvector ANN 前过滤未验（环境无 `vector` 扩展）。

## 3I. 第九轮：M1.2 起步（Java 登录/JWT + 租户 CRUD + 前端接入 Java）（2026-12-18）

| 交付 | 实现 | 验证 |
|---|---|---|
| **Java 登录/JWT**（`platform-security`） | `AuthenticationService`（BCrypt 校验、用户/成员/租户状态、租户上下文选择、JWT claims 含 tenantId/roles/authEpoch/authorizationEpoch）；`JwtAccessTokenService`（jjwt 0.13 HS256：verifyWith + requireIssuer + requireAudience + exp，过期 → `AUTH_TOKEN_EXPIRED`）；`JwtAuthenticationFilter`（Bearer → SecurityPrincipal + 当前权限码 authorities；每次请求重载用户/成员/epoch）；`POST /api/v1/auth/login`、`GET /api/v1/auth/me` | `JwtAccessTokenServiceTest` 7（往返/篡改/异密钥/过期/畸形/弱密钥）；`AuthenticationServiceTest` 9（登录/错密码/停用/非成员/多租户/epoch 失效/权限重算）；`AuthTenantIT` 真实 PG |
| **租户 CRUD**（`platform-tenant`） | `TenantService`（创建：重复 code 409、初始 PENDING、policy `{}`、createdBy 记录、默认配置初始化、`ai_audit_log` 审计；查询/列表排除 id=0 系统租户）；`TenantController`（`@PreAuthorize('tenant:create'/'tenant:view')`，创建 201 / 查询 200 / 缺字段 422 / 重复 409）；`TenantMapper` + `TenantRepositoryAdapter`（MyBatis 参数化，23505 → 409）；`TenantProvisionerImpl`（实例化 101 权限目录 + 6 默认系统角色 + 最小权限集） | `TenantServiceTest` 5；`AuthTenantIT`（POST 201/PENDING/GET 200/列表/409/422/审计行/6 角色/101 权限/越权 403/PENDING 租户登录 403） |
| **审计**（`platform-audit`） | `AuditLogSink`（`ai_audit_log` 追加写入；id 由 Snowflake `IdGenerator` 生成；metadata JSON 序列化） | 同上 IT 断言 `ai_audit_log` 行 |
| **bootstrap 装配** | `PersistenceWiring`（条件化 `platform.persistence.enabled` + `@MapperScan(annotationClass=Mapper)`；Clock/IdGenerator/Repository/Service 装配；JWT 密钥配置 ≥32 字节或进程内随机）；`SecurityConfig` 接入 JWT 过滤器 + `/api/v1/auth/login` permitAll + `@EnableMethodSecurity`；`GlobalExceptionHandler` 支持 `PlatformException`/403/401；`TraceIdFilter` + `TraceContext`；`PlatformApplicationTest` 改 H2 上下文 | `mvn -o test` 47（common 4 / tenant 6 / security 26 / bootstrap 11） |
| **ArchUnit** | `ArchRules` 增加适配层框架包允许（api/application/infrastructure 可用 Spring/MyBatis/JWT/Jackson；**domain 仍零框架**）；新增 `applicationMustNotDependOnInfrastructure` | `ModuleArchTest` 4 + `ArchRulesNegativeTest` 3 全 PASS |
| **前端接入 Java** | `auth-store`（Zustand，accessToken 只存内存）；`LoginPage`；`TenantPage`；`API_BASE=/api/v1` + `requestData`（解包 `{data,traceId}`）+ `legacyRequest`（原型页 `/api/v1/ai`）；vite 代理分流（`/api/v1/ai`→8090，其余 `/api/v1`→8080）；路由守卫（未登录 → `/login`）；E2E 重写为登录守卫 | `npm run test` 30（api-client 8 / sse-parser 6 / chat-page 4 / auth-store 6 / login-page 3 / tenant-page 3）；typecheck/lint/build PASS |

**统一门禁**：`python scripts/verify.py` → **PASS 13/13**（含 `backend-java IT (Flyway/RoleIsolation/TenantConstraint/AuthTenant)`）。

**范围限制（如实）**：
- 仅实现 `/auth/login`、`/auth/me`、`/tenants` 三个端点组；refresh token 轮换、权限/角色管理、ACL、其余 24 组端点未实现。
- JWT 密钥未配置时生成进程内随机密钥（重启后旧令牌失效）；生产需通过 `platform.security.jwt-secret` / 环境变量注入。
- 前端五个原型页仍走 Python 8090（`/api/v1/ai` 过渡），尚未迁移到 Java。
- `TenantProvisionerImpl` 只授予保守的最小权限集，不是完整权限矩阵。

## 3J. 第十轮：M1.2 内部 API（Delegation / 授权检查 / 审批消费 / 服务身份）（2026-12-18）

| 交付 | 实现 | 验证 |
|---|---|---|
| **Delegation 签发与校验**（`platform-security`） | `DelegationClaims`（对齐 delegation.schema.json：iss/aud/sub/tenantId/userId/runId/manifestHash/allowedActions/resourceScopes/authEpoch/iat/exp/jti + 交叉约束 sub==userId、exp>iat、scope⊆actions、禁通配）；`DelegationIssuer`（TTL ≤ 3600s，jti UUID，落 `auth_delegation_issuance`）；`DelegationVerifier`（iss/aud/exp/runId/manifestHash/动作+资源范围/签发记录/撤销/authEpoch）；`JwtDelegationTokenService`（jjwt **ES256 非对称**：verifyWith 公钥、拒绝 alg:none、严格 exp）；`DelegationMapper` + `DelegationRepositoryAdapter` | `JwtDelegationTokenServiceTest` 7；`DelegationVerifierTest` 13（逐字段负例）；`InternalApiIT`（签发落库 + 真实 HTTP 校验） |
| **内部授权检查** `POST /internal/v1/authorizations/check` | `InternalAuthorizationController`：服务身份租户一致性（请求体 tenantId ≠ 服务身份租户 → 403 TENANT_CONTEXT_MISMATCH）、`X-Delegation-Token` 验签 + delegationId(jti) 一致性 → `AuthorizationCheckService`（authEpoch → STALE、用户状态、动作→权限码映射、权限+ACL 显式 DENY 优先 → `AuthorizationPolicy`） | `AuthorizationCheckServiceTest` 8；`InternalApiIT`（ALLOW / 无权限 DENY / STALE / 超范围 403 / 租户不一致 403） |
| **审批一次性 CAS 消费** `POST /internal/v1/approvals/{approvalId}/consume` | `ApprovalConsumeService`（绑定校验 tenant/requester/runId/toolVersionId/action/inputHash；状态 APPROVED 才可消费；过期 → EXPIRED；CAS `UPDATE ... WHERE status='APPROVED'` 影响行数必须为 1；同 Idempotency-Key 返回原消费结果；不同键二次消费 → 409 APPROVAL_ALREADY_CONSUMED；消费记录与状态同事务）；`ApprovalMapper` + `ApprovalRepositoryAdapter`（`SELECT ... FOR UPDATE`）；响应 `Cache-Control: no-store` | `ApprovalConsumeServiceTest` 9；`InternalApiIT`（CAS 成功 / 同键重放 / 异键 409 / PENDING 409 / 过期 409 / 不存在 404 / argsHash 不符 409 / 消费记录唯一） |
| **服务身份断言**（内部 API 入口） | `ServiceIdentityVerifier`（HMAC-SHA256 断言：base64url(json).hex，字段 serviceId/serviceType/environment/tenantId/exp；校验签名、时间窗、白名单 `python-ai-engine`、环境一致；未配置密钥 → 拒绝）；`ServiceIdentityFilter`（`/internal/v1/**` 强制，失败 403 SERVICE_IDENTITY_REJECTED）；`SecurityConfig` 注册过滤器、内部 API 不走 JWT | `ServiceIdentityVerifierTest` 9；`InternalApiIT`（缺断言/错误断言 403） |
| **bootstrap 装配** | `PersistenceWiring` 装配 `ServiceIdentityVerifier`/`ServiceIdentityFilter`/`DelegationRepository`/`DelegationTokenService`（ES256 密钥配置或进程内随机）/`DelegationVerifier`/`DelegationIssuer`/`AuthorizationCheckRepository`/`AuthorizationCheckService`/`ApprovalRepository`/`ApprovalConsumeService` | `mvn -o test` **93**（common 4 / tenant 6 / security 63 / tool 9 / bootstrap 11） |

**统一门禁**：`python scripts/verify.py` → **PASS 13/13**（含 `backend-java IT (.../InternalApi)`）。
**真实 PG IT**：5 个（Flyway / RoleIsolation / TenantConstraint / AuthTenant / InternalApi）全部 PASS。

**范围限制（如实）**：
- 服务身份是 **HMAC 断言过渡方案**（mTLS 未落地）；密钥由配置注入，未配置时拒绝全部内部请求。
- 密钥未配置时 Delegation ES256 密钥对进程内随机（重启旧令牌失效）；生产需注入 `platform.security.delegation-signing-key` / `-verify-key`。
- **动作→权限码映射只登记种子权限目录已落地的 4 项**（`rag.retrieve→retrieval:execute`、`model.invoke→model:use`、`document.process→document:reprocess`、`evaluation.execute→evaluation:create`）；`agent.execute`/`workflow.execute`/`tool.invoke`/`embedding.invoke`/`rerank.invoke`/`memory.*` 因种子权限目录缺对应权限码按 `ACTION_NOT_REGISTERED` 拒绝（种子与 AUTH-SPEC-001 §14.6 漂移，待补种子）。
- manifest 冻结/秘密租约（`/internal/v1/secret-leases`）、审批创建与决策端点、Delegation 续期/撤销 API 未实现。
- 并发双 Worker / 多进程压测未建。

## 3K. 第十一轮：审批决策端点（2026-12-18）

| 交付 | 实现 | 验证 |
|---|---|---|
| **审批决策** `POST /api/v1/approvals/{approvalId}/decision` | `ApprovalDecisionController`（`@PreAuthorize('tool:approve')`，租户/审批人取自已认证 JWT 主体）；`ApprovalDecisionService`：显式 APPROVE/REJECT（其余 400）；**禁止自审批**（审批人==发起人 → 403 APPROVAL_NOT_PERMITTED）；同一审批人重复决策 → 409 APPROVAL_DECISION_DUPLICATED；仅 PENDING 可决策（其余 409 APPROVAL_STATE_INVALID）；过期 → 409 APPROVAL_EXPIRED；CAS `UPDATE ... WHERE status='PENDING'` 影响行数必须为 1；`ai_approval_decision` append-only 同事务；`ApprovalMapper`/`ApprovalRepositoryAdapter` 新增 `casDecide`/`hasDecision`/`insertDecision` | `ApprovalDecisionServiceTest` 10；`ApprovalDecisionIT` 2（真实 PG + HTTP：APPROVE→APPROVED、REJECT→REJECTED、未认证 401、无权限 403、自审批 403、重复决策 409、已 REJECTED 再决策 409、过期 409、CANCELED 409、不存在 404、决策记录落库） |
| **顺带修复** | 审批过期标记 `markExpired` 在抛出异常后被事务回滚（持久化无效）→ 两个服务去掉该调用；过期在每次决策/消费时重新判定；对应单测/IT 断言同步（状态保持 PENDING/APPROVED） | `ApprovalDecisionServiceTest`、`ApprovalConsumeServiceTest`、`ApprovalDecisionIT`、`InternalApiIT` |

**测试**：Java 单测 93 → **103**（tool 19）；真实 PG IT 5 → **6**（新增 `ApprovalDecisionIT`）；`verify.py` 13/13 PASS。

**范围限制（如实）**：
- `tool:approve` 权限码不在种子权限目录（101 条）中 → 需在租户权限目录中显式创建后才能授权（`ApprovalDecisionIT` 以自建权限行验证）。
- 审批**创建**端点（`POST /api/v1/approvals`）、审批策略端点、`/internal/v1/secret-leases`、`/internal/v1/runs/{runId}/manifest`、`/internal/v1/runtime-events` 未实现。
- 审批过期状态不会自动标记为 EXPIRED（每次判断时拒绝，不落库）。
- nonce 未做独立防重放表（消费幂等由 Idempotency-Key 承担）。

## 3L. 第十二轮：资源 ACL 管理端点（2026-12-18）

| 交付 | 实现 | 验证 |
|---|---|---|
| **资源 ACL 管理** `GET/PUT /api/v1/resources/{type}/{id}/acl` | `ResourceAclController`（`@PreAuthorize('role:view'/'role:update')`；租户/操作者取自已认证 JWT 主体）；`ResourceAclService`：type 白名单 `prompts/agents/tools/workflows/models`（否则 400）；If-Match 缺失 428 `COMMON_PRECONDITION_REQUIRED` / 不匹配 412 `COMMON_VERSION_MISMATCH`；整体替换（按绑定键 diff 删除/更新/插入）；同租户主体存在性（USER → ACTIVE 成员；ROLE → ACTIVE 角色，否则 400）；**禁止自授 ALLOW**（403 `ACCESS_DENIED`）；ACL 变更递增 `sys_tenant.authorization_epoch` 与受影响用户 `sys_user.auth_epoch`（ARCH-006 §7.1）；响应带 ETag `"acl-<version>"`；`ResourceAclMapper`/`ResourceAclRepositoryAdapter` | `ResourceAclServiceTest` 12；`ResourceAclIT` 2（真实 PG + HTTP：GET 空视图 + ETag、缺 If-Match 428、不匹配 412、PUT 成功 + epoch 递增、GET 读回、整体替换 DENY、空 entries 422、白名单外 type 400、主体不存在 400、禁自授 403、未认证 401） |

**测试**：Java 单测 103 → **115**（security 75）；真实 PG IT 6 → **7**；`verify.py` 13/13 PASS。

**范围限制（如实）**：
- ACL 端点暂以 `role:view`/`role:update` 授权（种子权限目录无独立 ACL 权限码；`knowledge_base:manage_acl` 仅知识库场景）。
- PUT 空 entries 触发 `@NotEmpty` → 422 `COMMON_SCHEMA_INVALID`（整体替换清空 ACL 需后续放开）。
- ACL 资源存在性由资源所属业务模块校验（Security 只认 type/id 字符串，ARCH-006 §8.3 分工）。
- 直接 USER 自授被禁止；通过「给自己所在 ROLE 授权」的间接自授未拦截（需权限边界校验）。

## 3M. 第十三轮：种子补齐 + 管理/内部 API 收口（2026-12-18）

| 交付 | 实现 | 验证 |
|---|---|---|
| **种子权限目录补齐**（AUTH-SPEC §15） | agent 8 / tool 8 / workflow 10 共 26 条 → 101→**127 条**（资源类型 24→27）；`seeds/01_dictionary.sql` + `migrations/R__seed_dictionary.sql` 同步；`DelegationActionPermissions` 登记 agent.execute→agent:execute / workflow.execute→workflow:execute / tool.invoke→tool:execute；剩余未登记（embedding/rerank/memory.*）按 ACTION_NOT_REGISTERED 拒绝 | `FlywayMigrationIT`（127 断言）、`AuthTenantIT`（新租户实例化 127）、`AuthorizationCheckServiceTest`（tool.invoke 映射测试） |
| **角色/用户管理 API** | `/api/v1/roles`（POST 创建 / GET 列表·详情 / POST `{id}/permissions` 授予 / DELETE `{id}/permissions/{code}` 撤销，`@PreAuthorize` role:view/create/grant/revoke）；`/api/v1/users`（POST 创建 + 成员关系 + 角色绑定 / GET 列表·详情 / POST `{userId}/roles`，user:view/create + role:grant）；系统内置角色权限不可改（409）；角色码/用户名/邮箱全局唯一（409）；BCrypt 哈希 | `RoleServiceTest` 7、`UserServiceTest` 6；`ManagementAndInternalIT`（角色/用户全链路 + 重复 409 + 目录外权限 422 + 新用户可登录） |
| **Refresh Token 轮换** `POST /api/v1/auth/refresh` | `SessionTokenService`：登录建 auth_session + auth_refresh_token（仅存 SHA-256 摘要）；刷新行锁 + CAS 消费旧 token + 同事务签发新 token（同 family_key / parent_token_id）；已 CONSUMED token 重放 → **独立事务（REQUIRES_NEW）**撤销整族 + 撤销会话 → 401；过期/会话不可用 → 401 | `SessionTokenServiceTest` 7；`ManagementAndInternalIT`（登录发 refresh → 轮换 → 重放 401 → 新 refresh 也 401） |
| **审批创建 + 审批策略** | `POST /internal/v1/approvals`（服务身份；PENDING；绑定 run/toolVersion/action/inputHash/policy；策略必须 PUBLISHED）；`/api/v1/approval-policies`（创建 DRAFT 版本自增 / 列表 / 详情 / 发布 DRAFT→PUBLISHED CAS，`@PreAuthorize` tool:publish/tool:view） | `ApprovalPolicyServiceTest` 5、`ApprovalRequestServiceTest` 5；`ManagementAndInternalIT`（策略版本 1→2 + 发布 + 创建审批 PENDING + 自审批 403） |
| **冻结 Manifest** `GET /internal/v1/runs/{runId}/manifest` | `ManifestQueryService`：按 (tenant, run) 唯一行读取 ai_manifest（冻结快照，不提供「最新」替换）；content JSON 顶层带入 + manifestHash/schemaVersion/entryType/dependencyCount/deadlineAt；响应 no-store；不存在 404 | `ManifestQueryServiceTest` 3；`ManagementAndInternalIT`（manifest 200 + 404） |
| **运行期事件** `POST /internal/v1/runtime-events` | `RuntimeEventService`：eventId(UUID) 为幂等键登记 platform_inbox（RECEIVED）；payload_hash = SHA-256(canonical JSON)；重复登记幂等（created=false）；202 Accepted | `RuntimeEventServiceTest` 3；`ManagementAndInternalIT`（202 + created=true/false + platform_inbox 1 行） |
| **短期秘密租约** `POST /internal/v1/secret-leases` | `SecretLeaseService` + `AesGcmSecretDecryptor`（AES-256-GCM 信封：KEK 解包 DEK → 解密 ciphertext，AAD 绑定 tenant/provider/apiKeyId/purpose）；Delegation jti 有效校验（同租户/同 run/ACTIVE/未过期）；Provider ACTIVE + Model Version 归属校验 + Key ACTIVE（禁用拒签）；TTL 默认 300s 上限 600s；响应 no-store | `SecretLeaseServiceTest` 9；`ManagementAndInternalIT`（200 + secretValue 解密 + no-store + 无效 jti 403 + tenant 不符 403 + Key 禁用 403 + 审计无明文） |

**测试**：Java 单测 115 → **161**（common 4 / tenant 6 / security 96 / model 9 / tool 29 / task 6 / bootstrap 11）；真实 PG IT 7 → **8**（新增 `ManagementAndInternalIT` 5 用例）；`verify.py` 13/13 PASS。

**范围限制（如实）**：
- Refresh 重放检测依赖 REQUIRES_NEW 独立事务（已修复：原先撤销随 401 回滚导致不生效）；`SessionTokenService` 同时保留无 Spring 事务的构造（单测）。
- 审计/投影/usage 消费未实现：runtime-events 仅登记 platform_inbox（RECEIVED），不投递。
- Manifest 创建/冻结（写入 ai_manifest）未实现——只有读取端；入口由后续任务卡（M2/M6）写入。
- 秘密租约的 KEK 线格式为自约定（wrapped_dek = kekNonce(12)||DEK ciphertext）；`ai_api_key` 加密写入侧未实现（仅测试工具 encryptForTest）。KEK 由配置 `platform.security.kek` 注入，未配置时拒绝解密（403）。
- `/api/v1/approval-policies` 为补充端点（public-v1.yaml 未登记）；`tool:approve` 等 §15 动作已入种子。
- 审批创建走内部 API（CONTRACT-010 §14.2）；没有公共 `POST /api/v1/approvals`（契约未定义）。

## 4. 尚未验证（如实）

- 运行期测试：真实 PostgreSQL（已部分验证：Flyway 空库迁移 + 双库角色隔离 + engine Alembic 链 + 复合 tenant FK/私有会话/撤权约束 + **AuthTenantIT 登录/租户 CRUD 全链路** + **InternalApiIT 内部 API（Delegation/授权检查/审批消费/服务身份）**）；pgvector 真实扩展未验；MQ / Provider / E2E → `NOT_RUN`
- 审批权威状态机在 Java：**决策 + 消费侧已落地**（`ApprovalDecisionService` / `ApprovalConsumeService`，真实 PG 验证）；**创建端点未实现**；Python 侧仍有本地结构化票据闸门（不是 Java 权威消费）
- 服务身份为 HMAC 断言过渡（mTLS 未落地）
- 授权判定领域层**只是领域逻辑**（无 JDBC 持久化、无 HTTP 授权 API）；**登录/JWT 已有持久化 + HTTP API**；ACL 持久化与授权判定 API 未接入
- ArchUnit 业务模块实现期检查 → 首批 tenant/security/audit 已覆盖；其余模块仍分层空包
- CI：`f1d8988` 首次真实运行通过；后续提交的 CI 结果待确认
- Secret Scanner 完整引擎（本仓库仅有正则静态扫描 `verify_security.py`）→ 部分

> 按 `AI-GOV-001` §2.3：`APPROVED` ≠ `VERIFIED`；以上 PASS 仅覆盖静态门禁，不得宣称整个治理体系已验收。

---

## M1.3 第十四轮（2026-12-21）：事件消费者 / 状态投影 / Usage 账本

### 数据模型修复（V017）
- `platform_run.fk_platform_run_task` 原先自指 `platform_run` → 改指 `platform_task`；`platform_run_projection` FK 原先自指 → 改指 `platform_run`（真实缺陷，投影表此前无法引用 Run）。
- `platform_run_projection.status`（10 态）与 `platform_task.status`（12 态）对齐 `contracts/state/*.schema.json`（DEC-API-003）；旧草案值迁移映射（UNKNOWN → WAITING + reconciliation_required，不折叠 FAILED）。
- `ai_usage_record` 增 `call_id` / `attempt_no` + `uk_ai_usage_call_attempt(tenant_id, call_id, attempt_no)` + `ck_ai_usage_call_pair`；`quantity` 可空（UNKNOWN 不记零）。
- DDL / DB-007 / DB-008 文档同步；`check_ddl.py` PASS（C3 文档一致性）。

### Java 实现
- `platform-task`：`ExecutionStatus`(11)/`RunStatus`(10)/`TaskStatus`(12)/`ProjectionMapping`（对齐 state-projection.yaml）、`ProjectionApplyDecision`（seq 单调/缺口/终态保护纯函数）、`RunProjectionRepository`(+Mapper/Adapter)、`RunStatusProjectionService`、`RuntimeEventService`（幂等登记+分发+消费状态）、`RunBindingQuery`。
- `platform-billing`：`UsageNormalization`、`UsageLedgerEntry`/`UsageLedgerRepository`(+Mapper/Adapter)、`UsageLedgerService`。
- `platform-integration`：`UsageMeasuredEventAdapter`（manifestHash/taskId 绑定校验 + 账本入账）。
- `bootstrap`：`PersistenceWiring` 装配投影/账本/适配器/分发器。

### 验证
- Java 单测（含新增）：task 38（+32）、billing 11（新增）、integration 6（新增）；`mvn test` BUILD SUCCESS（`Tests run` 162、`BUILD SUCCESS`；`-q` 下 exit code 1 为 PowerShell stderr 包装，非构建失败）。
- 新增 `RuntimeProjectionUsageIT`（真实 PG + 真实 HTTP）：3/3 PASS。
- `python scripts/verify.py` → RESULT: PASS（13 步）。
- ⚠️ 教训：处理器方法不得自开独立事务后抛异常再被外层捕获（rollback-only → UnexpectedRollbackException 500）；统一由 `RuntimeEventService.register` 事务边界。

### 遗留
- 投影缺口自动补偿查询（`/internal/v1/reconciliation`）、多 Run Task 聚合、Usage 计价/成本/查询 API、MQ 消费入口未实现。
- `platform_inbox` 由 task 模块直接读写（table ownership 文档未列该表归属，待后续整理）。

---

## M1.3 第十五轮（2026-12-21）：遗留补齐 —— 对账 / 多 Run 聚合 / Usage 计价与查询 / Inbox 组件化

### 1. 投影缺口对账（CONTRACT-008 §18）
- Python：`GET /internal/v1/reconciliation`（只读：execution 快照 + event 序列 + nextCursor）；
  服务身份 `X-Service-Assertion`（HMAC 过渡方案，fail-closed 403 SERVICE_IDENTITY_REJECTED）；
  租户隔离来自服务身份；`modules/reconciliation` 仅依赖 core 端口（分层契约不破）。
- Java：`ProjectionReconciliationService`（对 `reconciliation_required=TRUE` 的投影拉取权威事实，
  缺失事件按 eventSeq 重放同一 `RunStatusProjectionService` 判定路径；补齐后清核验标记；
  Python 无事实保持核验；UPSTREAM_* fail-closed）；
  `ReconciliationApiClient`（HttpClient + 服务身份断言；Java 不直连 Python 库）。
- Python 契约测试 6 项 PASS。

### 2. 多 Run Task 聚合（DB-007 §17 / aggregateRules）
- `TaskStatusAggregation`：需核验→WAITING、取消意图→CANCEL_REQUESTED、活跃→RUNNING、
  全成功→SUCCEEDED、任一失败→FAILED、全取消/全超时/全拒绝、排队/接受兜底；单 Run 退化为同名映射。
- 测试 8 项 PASS。

### 3. Usage 计价 + 查询 API（PRD-16 FR-16-004/005；CONTRACT-009 §14/§19）
- `PriceVersion` / `PriceVersionRepository`(+Mapper/Adapter) / `PriceVersionService`
  （版本 = maxVersion+1；DRAFT→PUBLISHED CAS；已发布不可原地改）。
- `PriceCalculator`（纯 JDK；BigDecimal；1M/1K 单位换算；HALF_UP；金额 10 位；快照含价格版本/舍入/最终金额）。
- `UsagePricingService`（按 `occurredAt` 选价；缺价/UNKNOWN 不计价不记零；同账本行幂等）。
- `UsageMeasured` 入账后自动计价；`UsageQueryService` + `UsageController`（summary/records/runs）；
  `PriceVersionController`（prices CRUD/publish）。
- 权限：AUTH-SPEC §14.9 补 `usage:view` / `price:view` / `price:manage`（种子 127→130）。
- 测试：计价 7 + 计价服务 7 单测；真实 PG IT 3 项（价格发布→入账计价→新价不影响历史→UNKNOWN 不计价→缺价不计价；
  查询权限/币种汇总；缺口核验→对账清空）。

### 4. Inbox 归属（ARCH-002 §7.2 / ARCH-005 §3.1）
- 新增 common 端口 `InboxPort` + 基础设施组件 `platform-inbox`（`PlatformInboxMapper`/`PlatformInboxAdapter`）。
- task 模块删除 `RuntimeEventRepository`/`RuntimeEventMapper`/`RuntimeEventRepositoryAdapter`，改用 `InboxPort`。
- `ModuleDependencyTable` 增加 `inbox` 模块；`ArchRules.BUSINESS_MODULES` 加入 `inbox`。

### 5. 数据模型
- `V018__fix_billing_charge_fks.sql`：`ai_billing_charge.fk_ai_billing_charge_usage` 自指 `ai_billing_charge`
  → 指 `ai_usage_record`；`billing_plan_id` 可空；`ai_billing_adjustment` FK 指 `ai_billing_charge`。DDL/DB-008 同步。

### 验证
- Java 单测：196 → 229（+33）；`mvn test` BUILD SUCCESS。
- 真实 PG IT：26 项全 PASS（新增 `PricingAndReconciliationIT` 3 项，纳入 verify.py）。
- Python：pytest 76 → 82（+6）；ruff/mypy PASS。
- `python scripts/verify.py` → RESULT: PASS（13 步）。
- 契约：public-v1 补登记 usage/价格端点；python internal-v1 补 reconciliation 响应边界。

### 遗留（如实）
- 对账定时调度未接入（仅服务/接口可手动或测试触发）；预算/账单导入/账本更正未实现；
  MQ 消费入口未实现（仅受控补报 API）。

---

## M1.3 第十六轮（2026-12-21）：V019 —— 预算 / 账单导入核对 / 账本更正 / MQ 入口 / 定时巡检

### 1. 数据模型（V019，82→89 表）
- `ai_budget_account` / `ai_budget_reservation` / `ai_budget_settlement`（预留幂等键 + 原子占用条件更新 + 结算差异可为负）
- `ai_bill_import` / `ai_bill_record` / `ai_bill_reconciliation`（sourceHash 唯一、providerRecordId 唯一、核对结果枚举含 DUPLICATE）
- `ai_usage_correction`（append-only，显式关联原账本与更正后账本行）
- DDL 权威源 / DB-008 §53 / 数据字典 / ER 图 / 回滚 R019 同步；`check_ddl.py` PASS（89 表）。

### 2. 预算域（PRD-16 FR-16-008/009）
- `BudgetService`：账户创建（编码冲突 409）、预留（同 reservationKey 幂等；额度不足 429 `RUN_BUDGET_EXCEEDED`；
  单条条件 UPDATE 防并发超额）、结算（保留差异、重复结算幂等）、释放（不计实际消费）。
- `BudgetController` `/api/v1/budgets`：`budget:view` / `budget:manage`。

### 3. 账单导入与核对（PRD-16 FR-16-012）
- `BillMatcher` 纯领域匹配（同 provider + 币种 + 周期；MATCHED / AMOUNT_MISMATCH / USAGE_MISMATCH / PROVIDER_ONLY / PLATFORM_ONLY）。
- `BillReconciliationService`：导入批次 sourceHash 幂等、重复供应商记录跳过、差异处理 OPEN→RESOLVED/IGNORED/ESCALATED，**不改账本**。
- `BillController` `/api/v1/bills`：`bill:view` / `bill:import` / `bill:reconcile`。

### 4. 账本更正（PRD-16 FR-16-013）
- `UsageCorrectionService`：只 INSERT 更正记录（不改写 ai_usage_record）；原因必填；同 correctionCode 幂等；
  每笔写 `ai_audit_log`（`USAGE_CORRECTION` / `usage:correct` / `source=MANUAL_CORRECTION`）。
- `UsageCorrectionController` `/api/v1/usage/corrections`：`usage:correct`（CRITICAL）。

### 5. MQ 消费入口 + 定时维护巡检
- `RuntimeEventMqHandler`（integration，纯逻辑）：信封必填校验（event-envelope.schema.json）、幂等登记、
  毒消息 ACK、可恢复 RETRY；`RocketMqRuntimeEventConsumer`（bootstrap，`SmartLifecycle`，`platform.mq.enabled` 默认 false，
  订阅 `engine.platform.events`，启动失败不阻断应用，补报 API 兜底）。
- `RuntimeEventService.retryPending` + `InboxPort.listPending`：待重试事件重投。
- `SchedulingWiring`（`@EnableScheduling`，`platform.scheduling.enabled` 默认 true，测试显式关闭）→
  `PlatformMaintenanceSweep`（Inbox 重试 → 投影缺口对账 → 待计价补价；单租户异常隔离）。

### 6. 权限与契约
- AUTH-SPEC §14.9 补 6 条：`budget:view` / `budget:manage` / `bill:view` / `bill:import` / `bill:reconcile` / `usage:correct`；
  种子 130→136，资源类型 29→31。
- `public-v1.yaml` 登记 budgets / bills / usage corrections 端点。

### 验证
- Java 单测：新增 BudgetServiceTest 5、BillMatcherTest 6、UsageCorrectionServiceTest 3、RuntimeEventMqHandlerTest 3、
  PlatformMaintenanceSweepTest 2（+19）；`mvn test` 全绿。
- 真实 PG IT：新增 `BillingBudgetBillIT` 4 项（预算预留/结算/释放/429、账单导入核对/幂等/差异处理、账本更正/审计、巡检重试/补价），纳入 verify.py IT 步骤；全部 IT PASS。
- DDL：`python database/scripts/check_ddl.py` PASS（platform_db 89 表）。

---

## M2.1 第一轮（2026-12-21）：可靠任务 / Outbox / Python 执行租约与恢复

### 1. Java Outbox 基础设施（ARCH-002 §7.2 / ARCH-005 §3.1）
- 新模块 `platform-outbox`：`PlatformOutboxMapper` + `PlatformOutboxAdapter`（`OutboxPort` 唯一写方）、
  `OutboxRelay`（抢占=原子条件 UPDATE：PENDING / RETRY_WAIT 到期 / CLAIMED 租约过期；fencing_token+1、
  attempt_count+1；投递成功 CAS 标记 PUBLISHED；失败退避 RETRY_WAIT 或 max_attempts DEAD；
  Broker 不可用不抢占）。
- `platform-common`：`OutboxPort` / `MessagePublisher` 端口；`platform-integration`：`CommandApiClient`
  受控 HTTP 投递（按信封 type 路由 Python internal API）；`PersistenceWiring` 装配；`SchedulingWiring`
  增加 `OutboxRelayScheduler`（`platform.scheduling.outbox-relay-interval-ms`）。

### 2. Java Run+Task 创建与控制（CONTRACT-008 §3.5/§7.6/§16；API契约 §2）
- `RunCreateService`：Idempotency-Key 绑定（`requestId = idem-sha256(tenant:user:run:create:key)`），
  请求指纹写入 Manifest 内容（同键同内容返回既有 Run / 不同内容 409）；同事务写 `platform_task(CREATED)` +
  `platform_run` + `ai_manifest`（冻结规范化内容 SHA-256）+ `platform_run_projection(ACCEPTED)` +
  `platform_outbox(ExecuteRun)`。
- `RunControlService`：取消=CANCEL_REQUESTED 投影意图（非终态）+ `cancel_requested_at` + CancelRun 命令，
  重复取消幂等；UNKNOWN（WAITING + reconciliationRequired）拒绝取消/恢复；终态拒绝；恢复携带原 manifestHash。
- `RunController` `/api/v1/ai/runs`（`run:create` / `run:cancel` / `run:resume`）。

### 3. Python 执行命令入口 + Worker 租约 + Outbox Relay
- `core/execution.py` / `core/outbox_relay.py` 端口；`infrastructure/db/execution_repository.py` /
  `outbox_repository.py` SQLAlchemy 实现；`infrastructure/http/outbox_transport.py` 受控补报。
- `modules/execution/service.py`：`ExecutionCommandService`（ExecuteRun/CancelRun/ResumeRun：
  commandId 幂等去重、同 ID 不同内容 409、Resume 校验原 manifestHash 与 UNKNOWN 拒绝）、
  `ExecutionWorker`（claim 递增 fencing_token、renew、带 fencing 原子提交、租约过期扫描、
  终态唯一、UNKNOWN→WAITING 不折叠 FAILED）。
- `modules/execution/outbox_relay.py`：engine_outbox → Java `/internal/v1/runtime-events`（失败退避 / DEAD）。
- `apps/api/main.py`：`POST /internal/v1/executions`、`/executions/{runId}`、`/{runId}/cancel`、`/{runId}/resume`
  （服务身份断言 + 租户来自断言）。
- `models.py`：SQLite 测试适配补 UUID 绑定/读回与 BIGINT 主键自增（仅内存测试库）。

### 4. 测试
- Java 单测：`OutboxRelayTest` 4、`RunCreateServiceTest` 5、`RunControlServiceTest` 5（+14）。
- 真实 PG IT：`RunCreateControlIT` 3（创建同事务落库 + 幂等重放 + 409/400 + 取消/恢复意图与命令）。
- Python 单测：`tests/unit/test_execution_service.py` 11（命令去重/冲突、租约/续租/进度、过期抢占 +
  旧 fencing 拒绝、取消意图、恢复原哈希、UNKNOWN、Outbox Relay 补报/重试/DEAD）。

---

## M2.2（2026-12-21）：真实执行器 / 安全停止与 UNKNOWN / 事件续传 SSE / RocketMQ 真实端到端

### 1. Python 真实执行器（modules/execution）
- `runner.ExecutionRunner`：按 execution_type 选择 `AgentRuntime` / `WorkflowEngine`；
  claim 租约后带 `ExecutionHooks` 执行：`on_progress` 写 ExecutionProgressed + checkpoint（fencing），
  `should_stop` 在安全停止点检查取消意图 / 租约丢失 / deadline；
  终态映射（SUCCEEDED→SUCCESS、CANCELED→CANCELED、TIMEOUT→TIMED_OUT、UNKNOWN→UNKNOWN 不折叠 FAILED）；
  `ExecutionAborted(LEASE_LOST)` 不写终态（新 owner 接手）。
- `driver.ExecutionDriver.drain`：扫描 ACCEPTED/QUEUED/CANCEL_REQUESTED 并执行（异常隔离）。
- 安全停止与 UNKNOWN：Agent 的 WRITE/APPROVAL_REQUIRED 工具超时/连接中断 → UNKNOWN；
  Workflow TOOL 节点超时/连接中断 → 节点 UNKNOWN + 实例 UNKNOWN；CANCEL_REQUESTED 可被 claim 后在
  安全停止点收敛 CANCELED；ResumeRun 将非终态执行置回 QUEUED 供重新 claim。

### 2. 持久事件续传 + Java SSE 代理
- Python `modules/execution/events.py` + `GET /internal/v1/executions/{runId}/events`：
  Last-Event-ID 游标（未来/非法 → 422、过期超出保留窗口 → 410、断线不取消只读、eventSeq 升序、
  `replayOnly=true` 返回结构化事件 JSON）。
- Java `domain/projection/ExecutionEventSource` + `integration/.../ExecutionEventApiClient`
  （状态码映射 404/410/422/403/503）+ `application/projection/RunEventProxyService`
  （透传 eventId/eventSeq/eventType/payload；撤权或跨租户 404；Last-Event-ID 解析 422）
  + `RunController GET /api/v1/ai/runs/{runId}/events`（`run:view`，每次请求按当前 authority 校验）。

### 3. RocketMQ 真实端到端
- Python `infrastructure/mq/rocketmq_grpc.py`（`RocketMqGrpcProducer/Consumer`，gRPC v2 协议：
  `x-mq-client-id/language=PYTHON/version/protocol` metadata；Telemetry 双向流 + Settings(subscription) 握手；
  topic 物理化 `.`→`_`）+ `proto/apache/rocketmq/v2/*`（由 rocketmq-proto 2.0.3 生成，导入路径已对齐包名）。
- `modules/execution/worker.py`：`ExecutionCommandConsumer`（信封→CommandEnvelope；commandId 去重；
  毒消息 ACK 跳过；处理失败不 ACK 等待重投）+ `OutboxMqPublisher`（事实 topic）。
- Java `bootstrap/mq/RocketMqMessagePublisher`（`platform.mq.enabled=true` 时替代 HTTP 发布器，
  逻辑 topic 物理化；启动失败不阻断，`available()=false` 时 Outbox 保留 PENDING）。
- 真实 broker 实测（本地 RocketMQ 5.3.1 NameServer 9876 / Broker 11911 / Proxy gRPC 18082）：
  命令 topic `platform_ai_commands` 与事实 topic `engine_platform_events` 收发 + ACK 全通过；
  `python-ai/scripts/verify_mq_e2e.py` 纳入 `scripts/verify.py`（不可连 → BLOCKED）。

### 4. 依赖与门禁
- `python-ai/pyproject.toml` + `uv.lock` 增加 `grpcio==1.86.1`、`protobuf==7.35.1`；
  ruff/mypy 忽略 proto 生成物与 rocketmq_grpc 类型桩。
- 测试：Python +20（执行器 7、MQ 5、事件续传契约 8）→ 113 passed；Java +5（RunEventProxyServiceTest）。

---

## M3.1 起步（2026-12-25）：Provider/Model 配置管理 + 真实协议 Adapter

### 1. Java platform-model 配置管理
- 领域：`ProviderConfig`（provider_type/api_protocol/auth_type 枚举 + SSRF 出口 URL 校验，禁私网/回环/链路本地）、
  `ModelConfig`（model_type 枚举）、`ModelVersion`（capabilities 浅校验 + definition_hash）。
- 应用：`ProviderService`（创建 DRAFT、code 唯一 409、If-Match 更新 412/428、状态机 DRAFT→ACTIVE→DISABLED）、
  `ModelService`（Model 须同租户 Provider、版本自增 DRAFT、publish 后 Model 置 ACTIVE + published_version_id）、
  `ApiKeyService`（提交即 AES-256-GCM 信封加密，KEK 未配置拒绝写入；响应仅 maskedValue/fingerprint/hasKey；吊销）。
- Controller：`GET/POST /api/v1/providers`、`GET/PUT /api/v1/providers/{id}`、`POST /api/v1/providers/{id}/activate|disable`、
  `POST/GET /api/v1/providers/{id}/api-keys`、`POST /api/v1/providers/{id}/api-keys/{keyId}/revoke`、
  `GET/POST /api/v1/models`、`GET /api/v1/models/{id}`、`POST/GET /api/v1/models/{id}/versions`、
  `POST /api/v1/models/{id}/versions/{versionId}/publish`。权限：provider:view/create/update/disable/manage_secret、
  model:view/create/update。
- `SecretLease` 响应增加 `baseUrl`/`apiProtocol`（Provider 非秘密出口元数据；schema 同步）。

### 2. Python 真实协议 Adapter
- `modules/model/openai_adapter.py`：`/chat/completions`，tool_calls → `{"tool","arguments"}` 归一化，错误脱敏。
- `modules/model/anthropic_adapter.py`：`/messages`，system 顶置、tool_use 归一化。
- `ModelGateway`：`register_adapter(api_protocol, adapter)` + `on_credentials` 回调；每次调用经
  `SecretLeaseCredentialResolver` 申请短期租约；未注入凭据解析器 → `MODEL_NOT_CONFIGURED`（不静默回退）。
- `ProviderTestService` + `POST /internal/v1/providers/test`（modelVersionId；拒绝自报 baseUrl）。
- 分层：Adapter 与凭据解析器位于 modules（infrastructure 不得反向依赖 modules；Import Linter 4 契约 KEPT）。

### 3. 契约与门禁
- `error-catalog.yaml` 新增 `MODEL_*` 13 码（50→63 码，14 模块视图对齐），`modules/model.yaml` 补全视图。
- `public-v1.yaml` 补全 Provider/Model/API Key 端点；`secret-lease.schema.json` 增加可选 baseUrl/apiProtocol。
- 测试：Java +12（ProviderServiceTest 7、ApiKeyServiceTest 5）+ `ProviderModelConfigIT`（真实 PG，2 用例）；
  Python +15（test_provider_adapters 8、test_provider_test_service 7）→ 128 passed。

---

## M3.2（2026-12-28）：Prompt 配置管理 + Python 渲染/模型测试/预算

### 1. Java platform-prompt
- 领域：`PromptConfig`（prompt_type 枚举）、`PromptVersion`（template_format 仅 CHAT_MESSAGES_JSON）、
  `PromptRepository` 端口、`PromptRenderGateway` 端口；`PromptTemplateValidator` 放 application 层
  （domain 禁依赖 Jackson——ArchUnit 规则）。
- 应用：`PromptService`（创建 DRAFT、code 唯一 409、版本自增不可变、definitionHash 去重 409、
  发布门禁 DRAFT/VALIDATED→PUBLISHED + Prompt 置 ACTIVE + published_version_id、回滚发布指针、
  撤销 PUBLISHED→REVOKED、停用 ACTIVE/DRAFT→DISABLED）。
- API：`/api/v1/prompts`（CRUD、/versions、/publish、/revoke、/rollback、/disable、/versions/{id}/render）；
  权限 prompt:view/create/update/publish/rollback/disable/test。
- 内部：`GET /internal/v1/prompt-versions/{versionId}`（仅 PUBLISHED，no-store）。

### 2. Python 渲染引擎
- `modules/prompt/engine.py`：CHAT_MESSAGES_JSON 解析校验、变量 Schema 校验（type/minLength/maxLength/
  enum/minimum/maximum/default/required）、未知/缺失变量 422、renderedHash、Token 估算与预算裁剪
  （保留 system/developer 与最后一条，超预算 422 MODEL_CONTEXT_EXCEEDED）。
- `modules/prompt/service.py`：RenderService（definitionHash 一致性校验 412、可选模型测试 render_and_test）。
- 内部端点：`POST /internal/v1/prompt-versions/{id}/render` 与 `/test`。
- Java 侧 `PromptRenderGateway` 端口 + `PromptRenderApiClient`（bootstrap `PromptRenderWiring` 装配，
  避免 module 层跨模块依赖）。

### 3. 契约与测试
- error-catalog 新增 PROMPT 模块 + 8 码（63→71 码，15 模块视图对齐）；`validate_contracts.py` 前缀表登记 PROMPT。
- public-v1.yaml 补 `/prompts*` 端点；python internal-v1 补 prompt-versions render/test；
  java internal-v1 补 prompt-versions 读取。
- 测试：Java +9（PromptServiceTest 9）→ 全量单测 PASS；`PromptConfigIT` 真实 PG（2 用例）；
  Python +24（test_prompt_engine 16 / test_prompt_render_api 8）→ 152 passed。


---

## M4.1（2026-12-28）：知识库与文档管理（Java）+ 文档处理与 Generation（Python）

### 1. Java platform-knowledge
- 领域：`KnowledgeBase`（状态机 + profile_version/profile_hash + active_generation_id 弱引用 +
  generation_revision CAS）、`DocumentRecord`（deleted_at 约束）、`DocumentVersion`
  （mime 白名单 + 20 MiB 上限 + sha256）；`KnowledgeRepository` 端口。
- 基础设施：`KnowledgeMapper`（三表参数化 SQL，全部带 tenant_id）+ `KnowledgeRepositoryAdapter`。
- 应用：`KnowledgeBaseService`（code 唯一 409 KB_CODE_CONFLICT、停用 KB_STATE_CONFLICT、
  激活 Generation revision CAS KB_GENERATION_REVISION_MISMATCH）；`DocumentService`
  （文档/版本创建、scan-pending、READY/FAILED 回写并置文档 ACTIVE、删除 DELETING→DELETED ACK）。
- API：`/api/v1/knowledge-bases*`、`/api/v1/documents*`（权限 knowledge_base:*/document:*）；
  全部管理端点 If-Match 428/412。

### 2. Python modules/knowledge
- `parsers.py`：TXT/Markdown/HTML/CSV、PDF 文本层提取（页号 locator）、DOCX 解压提取；
  扫描版 PDF → 422 KB_DOCUMENT_OCR_REQUIRED；加密 PDF/损坏 → 422 KB_DOCUMENT_PARSE_FAILED；
  `scan_document` 规则式扫描（script/macro/PDF JavaScript）fail-closed。
- `chunker.py`：段落+重叠切片，chunk_uid 稳定、content_hash、token 估算、locator 保真。
- `pipeline.py`：SECURITY_SCAN→FILE_PARSE→CHUNK_SPLIT→EMBEDDING 阶段耗时，
  扫描失败 fail-closed，向量维度不一致 422 KB_EMBEDDING_DIMENSION_MISMATCH。
- `generation.py`：代次状态机 + 投影五态（DEC-RAG-019）+ 可检索双条件 + epoch 幂等/乱序丢弃 +
  确认超时 fail-closed（不回退旧代次）。

### 3. 契约与测试
- error-catalog 新增 KB 模块 15 码（79→86 码，15 模块视图对齐）。
- public-v1.yaml 补知识库/文档端点（含 active-generation、scan-pending、processed、delete/delete-ack）。
- 测试：Java +10 KnowledgeServiceTest → 全量单测 PASS（含 ArchUnit）；
  `KnowledgeConfigIT` 真实 PG（2 用例：全生命周期 + 403）；
  Python +24（test_knowledge_pipeline）→ 176 passed。


---

## M4.2（2026-12-29）：Python RAG 检索链路 + Java 检索代理

### 1. Python modules/rag（新增检索链路）
- `mandatory_filter.py`：`MandatoryFilter` 服务端生成（tenant / kb / generation / 授权文档集合 /
  授权版本集合 / authorization_epoch / document_status=READY）；空授权集合 → 403
  `KB_RETRIEVAL_EMPTY_AUTHORIZATION`；`MetadataFilter` 白名单（字段 / 操作符 EQ/IN/RANGE/EXISTS /
  条款数 ≤10 / 值 ≤50 / 字符串 ≤200 / 拒绝 sql & expression & 越权字段）。
- `pipeline.py`：`RetrievalPipeline.retrieve` —— ACL 召回前过滤（空 ACL 不可见）→ 打分 →
  阈值/去重（content_hash）/TopK → Evidence Map（`evidence_001..N` 指针：chunkId/chunkUid/
  documentId/documentVersionId/knowledgeBaseId/generationId/locator/contentHash，**不含正文副本**）→
  Context 组装（Token 预算；记录 selected/truncated evidence 与 truncationReason；预算无法容纳
  任何证据 → 422 `KB_RETRIEVAL_CONTEXT_BUDGET_EXCEEDED`）→ 引用校验（未知 evidenceId →
  `INVALID_REFERENCE`）→ `recheck_authorization`（epoch 变化或 ACL 撤销 → 403
  `KB_RETRIEVAL_AUTHORIZATION_STALE`）。
- `retrieval_service.py`：`RetrievalService`（execute/get/verify_citations_from_record；
  独立检索 executionId NULL，DEC-RAG-016）；记录落库 `retrieval_record`（DEC-RAG-017/018：
  只存 evidenceIds 指针 + contextRef=hash 引用，不存 Context 全文）。
- `core/rag.py`：`RetrievalRecordData`（core 契约，modules 与 infrastructure 共用）。
- `infrastructure/db/retrieval_repository.py`：SQLAlchemy 实现，retrievalRunId = 表主键。
- 内部端点：`POST /internal/v1/retrievals`、`GET /internal/v1/retrievals/{id}`、
  `POST /internal/v1/retrievals/{id}/verify`（服务身份断言）。

### 2. Java 检索代理（platform-knowledge）
- `RetrievalController`：`POST /api/v1/knowledge-bases/{kbId}/search`（mode=execute → retrieval:execute；
  mode=test → retrieval:test；JWT 主体取角色与 userId，**不接受客户端自报 tenant/acl/generation**）、
  `GET /api/v1/retrievals/{id}`（retrieval:view_trace）、`GET /api/v1/retrievals/{id}/trace`
  （服务端分层裁剪，DEC-RAG-020）。
- `KnowledgeSearchService`：服务端生成 Mandatory Filter 输入 —— 授权文档 = 该 KB 下 ACTIVE 且有
  activeVersionId 的文档；授权版本 = activeVersionId；代次 = KB.active_generation_id；
  epoch = generationRevision；无激活代次 → 409 `KB_RETRIEVAL_GENERATION_UNAVAILABLE`；
  空授权集合 → 403 `KB_RETRIEVAL_EMPTY_AUTHORIZATION`；停用 KB → 409。
- `RetrievalGateway` 端口 + bootstrap `RetrievalWiring` + integration `RetrievalApiClient`
  （403/409/422 错误码透传）。

### 3. 契约与治理
- error-catalog KB 追加 8 个检索错误码（KB_RETRIEVAL_* + KB_CITATION_INVALID_REFERENCE），
  86→94 码 / 15 模块视图对齐；kb.yaml 视图同步。
- public-v1.yaml 补 `/knowledge-bases/{kbId}/search`、`/retrievals/{retrievalRunId}`、
  `/retrievals/{retrievalRunId}/trace`。
- ⚠️ 修正 `.ai/scripts/verify_contracts.py` API-001 路径重合检查：改为比较「完整路径」
  （servers.url + path）——此前裸 path 比较会把 `/api/v1/retrievals/{id}` 与
  `/internal/v1/retrievals/{id}` 误判为重合（25 反例仍全 PASS）。

### 4. 测试
- Python +25（test_rag_pipeline 18 + test_retrieval_api 7）→ 201 passed。
- Java +6 KnowledgeSearchServiceTest；`RetrievalSearchIT` 真实 PG（3 用例：无激活代次 409 /
  空授权集合 403 / 无权限 403）。


---

## M5.1（2026-12-29）：Tool / Agent 配置管理（Java）+ Tool Schema 校验/绑定白名单/Token 预算（Python）

### 1. Java platform-tool（Tool 配置）
- 领域：`ToolConfig`（tool_type HTTP_API/MCP/INTERNAL_SERVICE/DATABASE_QUERY/KNOWLEDGE_SEARCH/
  FILE_OPERATION；ownership_type PLATFORM/TENANT；状态机）、`ToolVersion`（input_schema /
  output_schema / execution_config / security_policy / risk_level / definition_hash /
  schema_version；状态机）、`ToolRepository` 端口。
- 基础设施：`ToolMapper`（ai_tool_config / ai_tool_version 两表，JSONB CAST，全参数化）+ Adapter。
- 校验：`ToolSchemaValidator`（application 层）——schema 顶层 type=object、关键字白名单、
  required 必须声明于 properties、items 递归校验；execution_config 拒绝 url/shellCommand/sql
  自由字段（必须 endpointRef）；全部字段禁止密钥形态（DB-006 §9.5）。
- 服务/API：`ToolService`（code 唯一 409、版本自增不可变、definitionHash 去重 409、发布门禁
  DRAFT/VALIDATED→PUBLISHED + Tool 置 PUBLISHED、撤销、停用）；`/api/v1/tools*` 全套端点。

### 2. Java platform-agent（Agent 配置 + 工具绑定）
- 领域：`AgentConfig`（agent_type GENERAL/RAG/WORKFLOW/ASSISTANT/SPECIALIZED）、`AgentVersion`
  （definition_json / definition_hash / dependency_hash / schema_version）、`AgentToolBinding`
  （必须明确 AgentVersion + ToolVersion；bindingCode 同版本唯一）、`AgentRepository` 端口。
- 校验：`AgentDefinitionValidator` —— 引用必须明确版本（禁止 latest）、knowledgeBaseIds 必须为
  id 字符串、runtimePolicy 正数、禁止密钥形态与 eval/import/shell/sql 字段。
- 服务/API：`AgentService`（创建/版本/发布/撤销/停用 + bindTool（ToolVersion 必须 PUBLISHED）
  + setBindingEnabled）；`/api/v1/agents*` 全套端点。

### 3. Python 执行侧
- `modules/tool/schema.py`：运行时入参 JSON Schema 子集校验（type/properties/required/
  additionalProperties/enum/minimum/maximum/minLength/maxLength/items/minItems/maxItems/pattern），
  不支持的关键字拒绝（fail-closed），失败 422 TOOL_SCHEMA_INVALID；`ToolRegistry.execute` 先校验
  再执行（DB-006 §9.3）。
- `ToolRegistry.model_catalog(allowed=...)` 按 AgentVersion 绑定集合暴露工具；`AgentRuntime.run`
  新增 `bound_tools`（未绑定工具拒绝执行并回填错误给模型），`AgentPolicy.token_budget` 累计 token
  超限终止（RUN_BUDGET_EXCEEDED）。
- 原生 tool call 归一化：OpenAI `tool_calls[]` / Anthropic `tool_use` 已归一化为
  `{"tool": ..., "arguments": ...}`（M3.1 既有）。

### 4. 契约与测试
- error-catalog AGENT 模块追加 11 码（AGENT_NOT_FOUND / AGENT_CODE_CONFLICT / AGENT_STATE_CONFLICT /
  AGENT_VERSION_NOT_FOUND / AGENT_DEFINITION_INVALID / AGENT_TOOL_BINDING_INVALID / AGENT_TOOL_NOT_FOUND /
  AGENT_TOOL_CODE_CONFLICT / AGENT_TOOL_STATE_CONFLICT / AGENT_TOOL_VERSION_NOT_FOUND /
  AGENT_TOOL_CONFIG_INVALID）→ 94→105 码 / 15 视图。
- public-v1.yaml 补 agents/tools 全套端点。
- 测试：Java +14（ToolServiceTest 7 + AgentServiceTest 7）；`ToolAgentConfigIT` 真实 PG（3 用例）；
  Python +13（test_tool_schema_and_agent_binding）→ 214 passed。


---

## M5.2（2026-12-29）：Tool 执行台账/幂等/UNKNOWN + 持久 checkpoint 恢复

### 1. Tool 执行台账（Python）
- `core/execution.py`：新增 `ToolExecutionRecord`（tool_execution 视图）+ `ToolExecutionLedger` 端口。
- `infrastructure/db/tool_execution_repository.py`：`SqlAlchemyToolExecutionLedger` ——
  `begin_intent`（幂等：tenant+execution+logical_call 唯一约束，已存在返回既有记录）、
  `mark_running` / `mark_success` / `mark_failed` / `mark_unknown`（verification_status=UNKNOWN）、
  `reconcile`（CONFIRMED_SUCCESS → SUCCESS；CONFIRMED_NOT_EXECUTED → FAILED）、
  `find_by_logical_call` / `list_by_execution`。
- `modules/tool/execution.py`：`ToolExecutionGateway`（先登记 intent 再发请求；已 SUCCESS →
  复用原结果不重复执行副作用；已 UNKNOWN → 拒绝重放；已 FAILED / 进行中 → 拒绝；
  WRITE/APPROVAL_REQUIRED 超时/连接中断 → UNKNOWN 不折叠 FAILED）；`ToolReconciler`
  （UNKNOWN 外部核验 fail-closed：无核验能力 → 保持 UNKNOWN）。
- 装配：`main.py` / `apps_worker.py` 为 AgentRuntime 注入 `ToolExecutionGateway`；
  `ExecutionRunner` 传 `execution_id`。

### 2. 持久 checkpoint 恢复
- `WorkflowEngine.run(resume=...)`：读 checkpoint 的 `completed` / `outputs` / `nextNode`，
  **复用已完成节点输出（不重跑 TOOL 副作用）**；checkpoint 写入 `outputs`（JSON 安全，
  `_json_safe` 收敛）。
- `ExecutionRunner._run_workflow`：从 `find_latest_checkpoint` 读取并传入 resume。
- `mark_cancel_requested`：**UNKNOWN 不因取消请求被抹掉**（CONTRACT-007 §15.2：只记录取消意图，
  状态保持 UNKNOWN）。

### 3. 契约与测试
- RUN 模块新增 `TOOL_EXECUTION_FAILED` / `TOOL_EXECUTION_IN_PROGRESS`（105→107 码 / 15 视图）；
  `validate_contracts.py` FROZEN_CODES 登记；run.yaml 视图同步。
- 测试：Python +11（test_tool_execution_idempotency：hash 稳定/logicalCallId/台账幂等/
  UNKNOWN/复用不重复执行/拒绝重放/取消不抹 UNKNOWN/checkpoint resume 不重跑/checkpoint outputs）
  → 225 passed。


---

## M6.1（2026-12-29）：Workflow 配置管理（Java）+ 完整图校验/三态回执/六型 handler（Python）

### 1. Java platform-workflow
- 领域：`WorkflowConfig`（workflow_type GENERAL/RAG/TOOL/APPROVAL/DATA_PIPELINE；状态机）、
  `WorkflowVersion`（definition_json / definition_hash / schema_version / dependency_hash）、
  `WorkflowRepository` 端口。
- 基础设施：`WorkflowMapper`（ai_workflow_config + ai_workflow_version）+ Adapter。
- 校验：`WorkflowDefinitionValidator`（结构预校验：顶层对象 / schemaVersion / nodes / edges /
  uiMetadata 对象 / 禁止密钥与禁用字段）；`canonicalWithoutUiMetadata` 与 Python `definition_hash`
  同一口径（sha256(去 uiMetadata 的规范化 JSON)，已用基准值比对一致）。
- 服务/API：`WorkflowService`（code 唯一 409、版本自增不可变、definitionHash 去重、**发布门禁：
  DRAFT/VALIDATING → 409 AGENT_WORKFLOW_VALIDATION_REQUIRED，须先 markValidated**、撤销、停用）；
  `/api/v1/workflows*` 全套端点（含 `/versions/{id}/validated`）。

### 2. Python 完整校验与回执
- `modules/workflow/validator.py`：完整图校验 —— 恰好单 START / 至少一 END / 节点边 ID 重复 /
  边引用存在 / 自环 / 无环 DAG（Kahn）/ 孤立节点 / 可达性 / 终止性（反图可达 END）/
  CONDITION 必须 cases+default 且分支与出边一致 / 节点类型必须六型之一 / LLM 必须明确
  modelVersionId+promptVersionId（禁 latest）/ RAG 需 knowledgeBaseId / TOOL 需 toolName /
  runtimePolicy 预算上限 / 变量引用必须存在且被支配 / 禁止密钥与禁用字段。
- `modules/workflow/validation_service.py`：三态回执（PASS / FAIL / INDETERMINATE）+ valid +
  contentHash + receiptHash + engineProtocolVersion + validatorVersion + expiry；无副作用。
- 内部端点：`POST /internal/v1/definitions/validate`（服务身份断言）。

### 3. 六型节点执行器
- `modules/workflow/nodes.py`：`build_node_executors`（START/END 透传、LLM 调 ModelGateway、
  RAG 调检索器、TOOL 调 ToolExecutionGateway、CONDITION 受控比较语法 `var op literal`（禁 eval）
  按 cases 顺序求值否则 default）；`main.py` `_build_workflow_engine(app)` 装配六型；
  两条件路径实际执行（CONDITION 选分支后只走对应路径）有单测覆盖。

### 4. 契约与测试
- AGENT 模块新增 7 码（AGENT_WORKFLOW_NOT_FOUND / AGENT_WORKFLOW_CODE_CONFLICT /
  AGENT_WORKFLOW_STATE_CONFLICT / AGENT_WORKFLOW_VERSION_NOT_FOUND /
  AGENT_WORKFLOW_DEFINITION_INVALID / AGENT_WORKFLOW_VALIDATION_REQUIRED /
  AGENT_WORKFLOW_VALIDATION_FAILED）→ 107→114 码 / 15 视图。
- public-v1.yaml 补 workflows 全套端点（含 /validated）。
- 测试：Python +25（test_workflow_validation 21 + test_workflow_validate_api 4）→ 250 passed；
  Java +8 WorkflowServiceTest；`WorkflowConfigIT` 真实 PG（2 用例）。


---

## M6.2（2026-12-29）：文件保留/删除政策（Java）+ 审批状态查询 + Python interrupt/resume 与 Memory 持久化

### 1. Java 文件保留与删除政策（新建 platform-file 模块）
- 领域：`StoragePolicy`（retentionDays、legalHoldAllowed；`retentionUntil` 计算）、
  `FileRecord`（8 态、legalHold/retentionUntil/deletedAt）、`FileDeletionJob`（9 态状态机 +
  engine/storage 双清理状态）。
- 基础设施：`FileMapper`（platform_storage_policy / platform_file / platform_file_deletion_job）
  + `FileRepositoryAdapter`。
- 服务/API：`FileLifecycleService`：
  - 法律保留或保留期未到 → 409 `FILE_RETENTION_BLOCKED`（留痕 BLOCKED 任务，文件不撤权）；
  - 删除 → `DELETING`（`deleted_at` 置位立即撤权）+ `WAITING_ENGINE` 任务；
  - Python 清理 ACK（engine_cleanup_status）与对象存储清理（storage_cleanup_status）；
  - **两侧都 COMPLETED 才允许 DELETING → DELETED**，否则 409 `FILE_DELETION_NOT_ACKNOWLEDGED`；
  - 清理失败 → `RETRY_WAIT` 且文件保持 DELETING（不恢复访问权限，CONTRACT-011 §12.7）。
- `FileLifecycleController`：`/api/v1/storage-policies`、`/api/v1/files`、legal-hold、delete、
  deletion-jobs、engine-ack/storage-ack/complete、retention-expired；权限 `retention:view` /
  `retention:manage`（AUTH-SPEC-001 §14.7）。

### 2. Java 审批权威状态查询
- `InternalApprovalQueryController`：`GET /internal/v1/approvals/{approvalId}` 与
  `/by-run/{runId}`（CONTRACT-010 §8.3：Python 恢复执行前必须查 Java 权威状态，不能只读本地 checkpoint）。
- `ApprovalRepository.listByRun` + `ApprovalMapper.listByRun` SQL + `ApprovalRequestService.listByRun`。

### 3. Python interrupt/resume（CONTRACT-007 §12.3/§12.4）
- `WorkflowEngine`：`NodeStatus.WAITING_APPROVAL` + `ApprovalInterrupt`（TOOL 节点
  APPROVAL_REQUIRED 且无票据 → 中断等待，工具不执行、不写终态，checkpoint 记录 waitingApproval）；
  `resume` 注入 `approvalTicket` 到执行上下文（成功后移除，不进入 checkpoint——`_json_safe` 排除票据键）。
- `ExecutionWorker.waiting_approval`：提交 WAITING_APPROVAL 状态 + `ExecutionWaitingApproval`
  事件 + RunStatusChanged outbox。
- `requeue_for_resume` 支持 `approvalTicket`（写入新 checkpoint）；WAITING_APPROVAL 无票据恢复 →
  409 `APPROVAL_STATE_INVALID`。
- 票据校验：tenant/user/action/argsHash/expiry/nonce + 一次性消费（重放/改参数/过期均拒绝）。
- 修复：`_passthrough` 返回上下文浅拷贝（避免自引用导致 `_json_safe` 递归）；ExecuteRun
  manifest_json 保存 `userId`（执行身份与票据 user_id 绑定一致）。

### 4. Python Memory 持久化（PRD-09）
- `infrastructure/db/memory_repository.py`（`SqlAlchemyMemoryStore`）：SQLAlchemy
  `memory_record` 实现，按 (tenant, user) 分区隔离（SQL 条件强制）；真实删除（状态 DELETED +
  content 清空，删除后不再返回）；覆盖同 memory_id、配额上限、purge_user。
- `main.py` 装配持久化 Memory（替换内存版 LongTermMemory）。

### 5. 契约与测试
- FILE 模块新增 5 码（FILE_NOT_FOUND / FILE_STATE_CONFLICT / FILE_RETENTION_BLOCKED /
  FILE_DELETION_NOT_ACKNOWLEDGED / FILE_STORAGE_POLICY_CONFLICT）→ 114→119 码 / 15 视图。
- internal-v1.yaml 补审批状态查询端点（/approvals/{approvalId}、/approvals/by-run/{runId}）。
- 测试：Python +20（test_workflow_interrupt_resume 12 + test_memory_persistence 8）→ 270 passed；
  Java +11 FileLifecycleServiceTest；`FileLifecycleIT` 真实 PG（2 用例）。
- 模块注册：platform-file 加入父 pom modules + dependencyManagement + bootstrap pom +
  ModuleDependencyTable + ArchRules.BUSINESS_MODULES。


---

## M7.1（2026-12-31）：P1 禁入口 + Python usage 事实/评测执行 + Java 评测治理

### 1. P1 禁入口（MCP / 只读 SQL 模板）
- Java：`ToolConfig.P1_PENDING_TOOL_TYPES = {MCP, DATABASE_QUERY}`；
  `ToolService.create` 命中 → 422 `AGENT_TOOL_TYPE_NOT_AVAILABLE`（不得静默降级为普通工具）。
- Python：`ToolSpec.tool_type` 字段 + `ToolRegistry.register` 同集合拒绝。
- 依据：P0范围边界-PRD-FIX-004 N-08/N-09「未交付 P1 前入口必须禁用」。

### 2. Python Raw Usage 事实（CONTRACT-009）
- `infrastructure/db/usage_event_repository.py`：`engine_usage_event` 幂等写入
  （`(tenant, call_id, attempt_no)` 唯一，**逐 attempt** 记录，不按 run 汇总）；
  `usage_source` ∈ PROVIDER_REPORTED / ESTIMATED / UNKNOWN。
- `ModelGateway.chat` 增加 `call_id` / `attempt_no` / `execution_id`；`UsageRecord` 扩展
  `usage_source`；`main.py` 装配 `on_usage` → 落库回调（无 execution 关联时不写事实表）。

### 3. Python 评测执行（CONTRACT-014 §6/§7/§8）
- `modules/evaluation/service.py`：`CaseSample` / `MetricResult` / `evaluate_case` /
  `evaluate_batch` / `summarize`；RAG_RETRIEVAL/RAG_QA → recall/precision/mrr/citation_accuracy；
  AGENT_TASK → success_rate/average_iterations；未知样本类型 → 422 EVAL_SAMPLE_INVALID。
- `infrastructure/db/evaluation_repository.py`：`evaluation_result` 幂等写入 + 按 job 聚合 summary。
- 内部端点：`POST /internal/v1/evaluations/run`、`GET /internal/v1/evaluations/{jobId}/results`。

### 4. Java 评测治理（platform-evaluation）
- 领域：`EvaluationDataset`（code+version 唯一、hash 64hex、DRAFT→ACTIVE→ARCHIVED）、
  `EvaluationJob`（13 态投影、终态唯一）、`EvaluationRepository` 端口。
- 基础设施：`EvaluationMapper`（ai_evaluation_dataset / ai_evaluation_job）+ Adapter。
- 服务/API：`EvaluationDatasetService`（版本自增、发布/归档 CAS）、`EvaluationJobService`
  （数据集须 ACTIVE 否则 409、target 必填 422、executionMode 白名单、状态迁移终态唯一）、
  `EvaluationController`（`/api/v1/evaluations*` 全套 + `/status`）。

### 5. 契约与测试
- AGENT 模块新增 1 码（AGENT_TOOL_TYPE_NOT_AVAILABLE）→ 119→120 码 / 15 视图。
- public-v1.yaml 补 `/evaluations/datasets*` 与 `/evaluations*`；python internal-v1.yaml 补
  `/evaluations/run` 与 `/evaluations/{jobId}/results`。
- 测试：Python +14 → 291 passed（usage/P1 7 + 评测服务 10 + 评测端点 4 中部分计入）；
  Java +11 EvaluationServiceTest；`EvaluationIT` 真实 PG（2 用例）。


### M7.1 尾口收口（2026-12-31）
- **EVAL 错误码正式注册**：8 码进 `error-catalog.yaml`（EVAL 模块 0→8 码，catalog 120→128 码），
  `eval.yaml` 视图与 catalog 对齐并清理过期 pendingSuggestions 注释。
- **Java → Python 评测执行链路**：`EvaluationGateway` 端口（evaluation 模块）+ `EvaluationApiClient`
  （integration，POST `/internal/v1/evaluations/run`、GET `/internal/v1/evaluations/{jobId}/results`；
  错误码透传 422/409/404、403 → SERVICE_IDENTITY_REJECTED、5xx/不可达 → UPSTREAM_UNAVAILABLE）+
  `EvaluationWiring`（bootstrap 组合根装配）。
- **服务/API**：`EvaluationJobService.run/results`（终态任务不可再触发 409 EVAL_JOB_STATE_CONFLICT；
  网关未装配 → 500 明确失败）；`POST /api/v1/evaluations/{jobId}/run`、
  `GET /api/v1/evaluations/{jobId}/results`。
- **测试**：Java +8（EvaluationServiceTest 3 网关用例 + EvaluationApiClientTest 5 HTTP 桩用例）。


### F0.1 前端基础工程（2026-12-31）
- **API transport**：`identityGeneration` 代次校验丢弃旧身份迟到响应（登出/切租户/权限变更后响应不落缓存）；
  `If-Match`（rowVersion ETag）；412/428 → `versionConflict` + `asDraftConflict`（keepLocalDraft + RELOAD_AND_MERGE）；
  `401 → sessionExpired`；`requestPage` 分页信封。
- **身份缓存隔离**：`purgeIdentityContext`（作废在途响应 → 清 TanStack Query 缓存 → 清会话临时状态 → 清令牌）；
  `fetchMe` 在 authEpoch/authorizationEpoch/tenantId 变化时清缓存；`session-cleanup` 清理登记处。
- **双工作区布局**：`AdminLayout`（管理工作台）+ `WorkspaceLayout`（AI 应用工作区 + Playground 入口）；
  旧路径重定向兼容；`PlaceholderPage` 占位不展示静态假数据。
- **深链接与键盘**：`?redirect=` 登录回跳 + `safeRedirect` 防开放重定向；`useHotkeys`（Ctrl+K）。
- **契约生成链路**：`generate_frontend_types.py` 生成 `contracts.ts`（ERROR_CODES 128 码 / 状态枚举 / Schema 类型）
  与 `schema-vectors.json`（共享正负 fixtures）；`--check` 已接入 verify.py 与 CI 契约 job；
  前端 `schema-validator.ts` 与共享 fixtures 同判（21 项契约测试）。
- **测试**：前端 30 → 72（transport 8 / 缓存隔离 6 / 路由 7 / 契约向量 21）。


### F1.1 Provider / Prompt / 知识库与 RAG 调试（2026-12-31）
- **Provider/Model 页**（`features/provider/ProviderPage.tsx` + `api/providers.ts`）：列表、创建、激活/停用（`If-Match`）、
  模型创建；412 版本冲突显式展示错误码不静默覆盖。
- **知识库/文档/RAG 调试页**（`features/knowledge/KnowledgePage.tsx` + `api/knowledge.ts`）：知识库列表与创建、
  文档列表与创建、文档版本登记（objectKey/sha256/mime/size）、检索调试（只传 query/topK/mode；
  展示 Evidence 表、实际 Context、filterSummary、timings）；403/409 服务端错误码显式展示。
- **Prompt 页重写**（`features/prompt/PromptPage.tsx` + `api/prompts.ts`）：列表、创建、版本列表、发布（`If-Match`）、
  渲染调试（Java 转发 Python 校验变量）。
- **测试**：`tests/unit/f11-pages.test.tsx` 6 项（全部 URL 断言以 `/api/v1/` 起始）；前端 72 → 78。
