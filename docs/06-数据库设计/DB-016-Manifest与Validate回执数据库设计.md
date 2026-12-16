# DB-016：Manifest 与 Validate 回执数据库设计

| 文档属性 | 内容 |
|---|---|
| 文档编号 | **DB-016** |
| 文档版本 | **V1.0-DRAFT** |
| 所属阶段 | **第三阶段：数据库详细设计** |
| 目标数据库 | PostgreSQL — **`platform_db`** |
| 所属服务 | **Java Platform** |
| 文档状态 | 待评审 |
| 上游文档 | **`ADR-205`（配置冻结与 Manifest 发布校验决策）**、**`ARCH-013`（配置版本与运行 Manifest）**、`PRD-03` §10.3/§12、`数据字典`、`DB-013`、`DB-NAMING-001` |
| 关联需求 | PRD-03（主）、PRD-15 |
| 建立日期 | 2026-12-15 |

> ### ⚠️ 本文补的是 `ADR-205` 决策 3/4 的落地缺口（必读）
>
> `ADR-205` 有两条核心决策需要持久化载体，但**当前 `platform_db` 只有 `platform_task.manifest_hash` 一个 Hash 字段**：
>
> | 决策 | 要求 | 现状 |
> |---|---|---|
> | **决策 3** | Validate 回执 6 条件全部满足才允许发布 | ⚠️ 只有 `ai_workflow_version.validation_receipt`（仅 Workflow），**Agent/Prompt/Tool/Model 无落点** |
> | **决策 4** | Run 创建时冻结 Manifest 为**权威快照** | ⚠️ 只有 `platform_task.manifest_hash`（**单个 Hash 不足以复现完整快照**） |
>
> **本文补齐 2 张表**：`ai_manifest`（权威快照）+ `ai_validation_receipt`（发布校验回执）。

> ### 两条不可违反的边界
>
> 1. **Manifest 不含秘密** —— 只存 `secret_ref` 引用，不存 Key 本体（`ADR-205` §6）。
> 2. **Manifest 不可变** —— 生成后不得 UPDATE 内容；只允许追加「作废标记」（`ADR-205` 决策 1/4）。

---

# 1. 设计目标与职责边界

## 1.1 目标

定义 Execution Manifest 的权威存储与 Validate 回执的持久化模型，使 `ADR-205` 的 5 条决策可落地验证。

## 1.2 本文负责 / 不负责

| 负责 | 不负责 |
|---|---|
| `ai_manifest` Manifest 权威快照 | Python 侧执行副本（`engine_execution.manifest_json`，DB-009） |
| `ai_validation_receipt` 发布校验回执 | 配置版本本体（DB-003/004/006） |
| Manifest 与 Run 的绑定 | Run 状态（`platform_run`，DB-007） |
| 回执与目标版本的绑定校验 | Python 实际执行（DB-009） |

## 1.3 与 `platform_task.manifest_hash` 的关系

| 字段 | 定位 | 本文是否取代 |
|---|---|---|
| `platform_task.manifest_hash` | **索引/校验用**的冗余 Hash | ❌ **保留**，作为快速查询锚点 |
| `ai_manifest.manifest_hash` | **权威 Hash**（唯一真源） | ✅ 本文新增 |
| `ai_manifest.content` | **完整快照**（可复现） | ✅ 本文新增 |

> **必须保证**：`platform_task.manifest_hash == ai_manifest.manifest_hash`（同一次 Run）。CI 应有校验。

---

# 2. ER 关系模型

```mermaid
erDiagram
  platform_run ||--|| ai_manifest : freezes
  sys_tenant ||--o{ ai_manifest : owns
  ai_manifest }o--o{ ai_agent_version : references
  ai_manifest }o--o{ ai_prompt_version : references
  ai_manifest }o--o{ ai_model_version : references
  ai_manifest }o--o{ ai_tool_version : references
  ai_manifest }o--o{ ai_workflow_version : references
  ai_validation_receipt }o--|| ai_prompt_version : validates
  ai_validation_receipt }o--|| ai_agent_version : validates
  ai_validation_receipt }o--|| ai_tool_version : validates
  ai_validation_receipt }o--|| ai_workflow_version : validates
  ai_validation_receipt }o--|| ai_model_version : validates
  sys_tenant ||--o{ ai_validation_receipt : owns
```

**关系说明**：

| 关系 | 基数 | 说明 |
|---|---|---|
| Run → Manifest | **1:1** | 一个 Run 只有一个权威 Manifest |
| Manifest → 各 `*_version` | **M:N**（经 JSON） | Manifest 的 `dependencies` 引用多个版本；**不建物理外键**（依赖集合是 JSON） |
| 回执 → 目标版本 | **N:1**（多态） | 通过 `target_type` + `target_version_id` 指向 5 类版本表之一 |

> ⚠️ **Manifest 的依赖不建物理外键**：`ADR-205` 决策 2 要求依赖集合参与 Hash 计算，若建外键则"删除版本"会级联影响历史 Manifest。改用 **JSON + 应用层校验**（同 `ai_model_route` 的 `policy_json` 处理方式）。

---

# 3. 表清单与职责

| # | 表 | 职责 | 预估行数 |
|---|---|---|---|
| 1 | `ai_manifest` | Manifest 权威快照 | **与 Run 同量级**（百万级） |
| 2 | `ai_validation_receipt` | 发布校验回执 | 万级（每次发布一条） |

---

# 4. 字段级详细设计

## 4.1 ai_manifest —— Execution Manifest 权威快照

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `id` | BIGINT | 是 | 主键（`manifest_id` 语义） |
| `tenant_id` | BIGINT | 是 | 租户 |
| `run_id` | BIGINT | 是 | **关联 Run（1:1）** |
| `manifest_hash` | CHAR(64) | 是 | **权威 Hash**（`sha256`，规范化后计算） |
| `schema_version` | VARCHAR(16) | 是 | Manifest Schema 版本 |
| `content` | JSONB | 是 | **完整快照**（可复现执行） |
| `entry_type` | VARCHAR(32) | 是 | `AGENT` / `WORKFLOW` |
| `entry_version_id` | BIGINT | 是 | 入口版本 ID |
| `dependency_count` | SMALLINT | 是 | 依赖数量（快速统计） |
| `dependency_hash` | CHAR(64) | 是 | **依赖集合 Hash**（`ADR-205` 决策 2） |
| `resource_hash` | CHAR(64) | 否 | 资源绑定 Hash（含 Generation） |
| `deadline_at` | TIMESTAMPTZ | 是 | 绝对 Deadline |
| `invalidated_at` | TIMESTAMPTZ | 否 | 作废时间 |
| `invalidated_reason` | VARCHAR(200) | 否 | 作废原因 |
| `created_at` | TIMESTAMPTZ | 是 | 创建时间（**无 updated_at**） |

**为什么 `content` 存 JSONB 而不是拆表**：

1. `ADR-205` 决策 2 要求 `manifest_hash = SHA-256(canonical_manifest)` —— 必须有**完整原文**才能复算。
2. 依赖集合是**动态数组**（不同 Agent 依赖数不同），拆表会导致行数不可预测。
3. `ARCH-013` §9.2 的 Manifest 结构是嵌套的（`dependencies[]` / `resources[]` / `execution{}`），关系型拆表会严重失真。
4. **不建外键**：依赖版本可能被 `REVOKED` 但不删除，JSON 内引用足够。

**为什么 `dependency_count` / `dependency_hash` 单独存**：
- `dependency_hash` 是 `ADR-205` 决策 3 中「回执必须绑定」的字段，独立存便于比对。
- 若只在 JSON 内，无法建索引与高效校验。

**不可变约束**：

```sql
-- 禁止 UPDATE content/hash（用触发器或应用层保证）
-- 只允许 UPDATE invalidated_at/invalidated_reason
```

## 4.2 ai_validation_receipt —— 发布校验回执

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `id` | BIGINT | 是 | 主键（`receipt_id`） |
| `tenant_id` | BIGINT | 是 | 租户 |
| `target_type` | VARCHAR(32) | 是 | `PROMPT`/`MODEL`/`AGENT`/`TOOL`/`WORKFLOW` |
| `target_version_id` | BIGINT | 是 | 目标版本 ID |
| `content_hash` | CHAR(64) | 是 | **被校验配置的 Hash** |
| `dependency_hash` | CHAR(64) | 否 | 依赖集合 Hash |
| `schema_version` | VARCHAR(16) | 是 | 配置 Schema 版本 |
| `engine_protocol_version` | VARCHAR(32) | 是 | Python 引擎协议版本 |
| `validation_status` | VARCHAR(16) | 是 | `PASS`/`FAIL`/`INDETERMINATE` |
| `errors` | JSONB | 否 | 错误列表 |
| `warnings` | JSONB | 否 | 警告列表 |
| `receipt_hash` | CHAR(64) | 是 | **回执自身防篡改 Hash** |
| `issued_at` | TIMESTAMPTZ | 是 | 签发时间 |
| `expires_at` | TIMESTAMPTZ | 是 | **回执有效期** |
| `consumed_at` | TIMESTAMPTZ | 否 | 被用于发布的时间 |
| `consumed_by` | BIGINT | 否 | 发布人 |

> ⚠️ **`content_hash` 与 `receipt_hash` 是两个不同字段**（`ARCH-013` §7.3 映射表已澄清）：
> - `content_hash` = **被校验配置的 Hash**（"校验的是哪份配置"）
> - `receipt_hash` = **回执自身防篡改 Hash**（"回执没被改过"）
>
> **不可合并**。这是 `DEP-ARCH-050` 冻结的关键映射。

**为什么是 `target_type` + `target_version_id` 多态**：

- 5 类版本表（`ai_prompt_version`/`ai_model_version`/`ai_agent_version`/`ai_tool_version`/`ai_workflow_version`）结构不同，无法共用一张表。
- 若建 5 张回执表，会导致「发布校验」逻辑分裂成 5 份。
- **多态 + 应用层校验**是 `sys_resource_acl` 已验证的模式（`ARCH-006` §8.2 裁定）。

**`validation_status` 三态的必要性**：

| 值 | 含义 | 能否发布 |
|---|---|---|
| `PASS` | 校验通过 | ✅ |
| `FAIL` | 校验失败 | ❌ |
| `INDETERMINATE` | Python 无法判断（引擎异常/超时） | ❌ |

> ⚠️ **`INDETERMINATE` 不得折叠为 `FAIL` 或 `PASS`**（`AUTH-SPEC-001` §9.4 同原则 + `DEP-ARCH-046` 的 `INDETERMINATE` 教训）。折叠为 `FAIL` 会误导排查方向；折叠为 `PASS` 则是安全漏洞。
>
> **传输层映射**：`API契约` §3 用 `valid: boolean`，**布尔无法表达 `INDETERMINATE`**。按 `ARCH-013` §7.3 冻结的映射规则，传输层需扩展或新增字段（`DB16-DEC-002`）。

---

# 5. 完整 PostgreSQL DDL

```sql
-- ============================================================
-- DB-016：Manifest 与 Validate 回执
-- 目标库：platform_db     归属：Java Platform
-- 依赖：DB-001 (sys_tenant/sys_user)、DB-007 (platform_run)
-- 依据：ADR-205 决策 3/4、ARCH-013 §7.3/§9.5
-- ============================================================

-- 4.1 Execution Manifest 权威快照
CREATE TABLE IF NOT EXISTS ai_manifest (
    id               BIGSERIAL     PRIMARY KEY,
    tenant_id        BIGINT        NOT NULL,
    run_id           BIGINT        NOT NULL,
    manifest_hash    CHAR(64)      NOT NULL,
    schema_version   VARCHAR(16)   NOT NULL,
    content          JSONB         NOT NULL,
    entry_type       VARCHAR(32)   NOT NULL,
    entry_version_id BIGINT        NOT NULL,
    dependency_count SMALLINT      NOT NULL DEFAULT 0,
    dependency_hash  CHAR(64)      NOT NULL,
    resource_hash    CHAR(64),
    deadline_at      TIMESTAMPTZ   NOT NULL,
    invalidated_at   TIMESTAMPTZ,
    invalidated_reason VARCHAR(200),
    created_at       TIMESTAMPTZ   NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_ai_manifest_tenant_id  UNIQUE (tenant_id, id),
    CONSTRAINT uk_ai_manifest_run        UNIQUE (tenant_id, run_id),
    CONSTRAINT fk_ai_manifest_tenant     FOREIGN KEY (tenant_id) REFERENCES sys_tenant (id),
    CONSTRAINT fk_ai_manifest_run        FOREIGN KEY (tenant_id, run_id)
        REFERENCES platform_run (tenant_id, id),
    CONSTRAINT ck_ai_manifest_entry_type CHECK (entry_type IN ('AGENT','WORKFLOW')),
    CONSTRAINT ck_ai_manifest_hash_len   CHECK (length(manifest_hash) = 64),
    CONSTRAINT ck_ai_manifest_dep_hash   CHECK (length(dependency_hash) = 64),
    CONSTRAINT ck_ai_manifest_dep_count  CHECK (dependency_count >= 0),
    CONSTRAINT ck_ai_manifest_invalid    CHECK (
        invalidated_at IS NULL OR invalidated_reason IS NOT NULL),

    CONSTRAINT ck_ai_manifest_manifest_hex
        CHECK (manifest_hash ~ '^[0-9a-f]{64}$'),

    CONSTRAINT ck_ai_manifest_dependency_hex
        CHECK (dependency_hash ~ '^[0-9a-f]{64}$'),

    CONSTRAINT ck_ai_manifest_resource_hex
        CHECK (resource_hash ~ '^[0-9a-f]{64}$')
);

-- 按 Hash 反查（对账/排障）
CREATE INDEX ix_ai_manifest_hash ON ai_manifest (tenant_id, manifest_hash);
-- 按入口版本查询（"哪些 Run 用了这个 Agent 版本"）
CREATE INDEX ix_ai_manifest_entry ON ai_manifest (tenant_id, entry_type, entry_version_id);
-- 未作废的 Manifest（大部分查询只关心有效快照）
CREATE INDEX ix_ai_manifest_valid ON ai_manifest (tenant_id, created_at DESC)
    WHERE invalidated_at IS NULL;

-- 4.2 发布校验回执
CREATE TABLE IF NOT EXISTS ai_validation_receipt (
    id                      BIGSERIAL     PRIMARY KEY,
    tenant_id               BIGINT        NOT NULL,
    target_type             VARCHAR(32)   NOT NULL,
    target_version_id       BIGINT        NOT NULL,
    content_hash            CHAR(64)      NOT NULL,
    dependency_hash         CHAR(64),
    schema_version          VARCHAR(16)   NOT NULL,
    engine_protocol_version VARCHAR(32)   NOT NULL,
    validation_status       VARCHAR(16)   NOT NULL,
    errors                  JSONB,
    warnings                JSONB,
    receipt_hash            CHAR(64)      NOT NULL,
    issued_at               TIMESTAMPTZ   NOT NULL DEFAULT NOW(),
    expires_at              TIMESTAMPTZ   NOT NULL,
    consumed_at             TIMESTAMPTZ,
    consumed_by             BIGINT,

    CONSTRAINT uk_ai_validation_receipt_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT fk_ai_validation_receipt_tenant    FOREIGN KEY (tenant_id) REFERENCES sys_tenant (id),
    CONSTRAINT fk_ai_validation_receipt_consumer  FOREIGN KEY (tenant_id, consumed_by)
        REFERENCES sys_tenant_member (tenant_id, user_id),
    CONSTRAINT ck_ai_validation_receipt_type      CHECK (target_type IN
        ('PROMPT','MODEL','AGENT','TOOL','WORKFLOW')),
    CONSTRAINT ck_ai_validation_receipt_status    CHECK (validation_status IN
        ('PASS','FAIL','INDETERMINATE')),
    CONSTRAINT ck_ai_validation_receipt_hash_len  CHECK (length(content_hash) = 64),
    CONSTRAINT ck_ai_validation_receipt_rhash_len CHECK (length(receipt_hash) = 64),
    CONSTRAINT ck_ai_validation_receipt_expiry    CHECK (expires_at > issued_at),
    CONSTRAINT ck_ai_validation_receipt_consumed  CHECK (
        consumed_at IS NULL OR consumed_by IS NOT NULL),

    CONSTRAINT ck_ai_validation_receipt_content_hex
        CHECK (content_hash ~ '^[0-9a-f]{64}$'),

    CONSTRAINT ck_ai_validation_receipt_receipt_hex
        CHECK (receipt_hash ~ '^[0-9a-f]{64}$'),

    CONSTRAINT ck_ai_validation_receipt_dependency_hex
        CHECK (dependency_hash ~ '^[0-9a-f]{64}$')
);

-- 发布时查最新有效回执（ADR-205 决策 3 的 6 条件校验入口）
CREATE INDEX ix_ai_validation_receipt_lookup
    ON ai_validation_receipt (tenant_id, target_type, target_version_id, content_hash, issued_at DESC);

-- 过期回执清理扫描
CREATE INDEX ix_ai_validation_receipt_expiry
    ON ai_validation_receipt (expires_at)
    WHERE consumed_at IS NULL;

-- 按状态排查失败原因
CREATE INDEX ix_ai_validation_receipt_status
    ON ai_validation_receipt (tenant_id, validation_status, issued_at DESC)
    WHERE validation_status <> 'PASS';
```

---

# 6. 索引与约束设计说明

| 索引/约束 | 用途 | 关键性 |
|---|---|---|
| `uk_ai_manifest_run` | **一个 Run 只有一个 Manifest** | **核心**（`ADR-205` 决策 4） |
| `ix_ai_manifest_hash` | 按 Hash 反查（对账） | 高 |
| `ix_ai_manifest_entry` | "哪些 Run 用了这个版本" | 高 |
| `ix_ai_manifest_valid`（部分） | 只查有效 Manifest | 高 |
| `ix_ai_validation_receipt_lookup` | **发布时 6 条件校验** | **核心**（`ADR-205` 决策 3） |
| `ix_ai_validation_receipt_expiry`（部分） | 过期回执清理 | 中 |
| `ck_ai_manifest_hash_len` | 强制 64 位（sha256 hex） | 数据质量 |
| `ck_ai_validation_receipt_expiry` | 有效期必须晚于签发 | 数据质量 |
| `ck_ai_validation_receipt_consumed` | 消费必须有人 | 数据质量 |
| `ck_ai_validation_receipt_status` | **强制三态**（含 INDETERMINATE） | **安全** |

---

# 7. 租户隔离策略

| 表 | 隔离 |
|---|---|
| `ai_manifest` | `tenant_id` + 复合外键（`platform_run` 同租户） |
| `ai_validation_receipt` | `tenant_id` + 复合外键 |

**跨租户禁止**：
- Manifest 不能引用其他租户的 Run。
- 回执不能指向其他租户的版本。

---

# 8. 软删除与数据生命周期

| 表 | 删除方式 | 保留 |
|---|---|---|
| `ai_manifest` | **不删除**（`invalidated_at` 标记） | 与 Run 同期（建议 ≥ 2 年） |
| `ai_validation_receipt` | 可清理过期未消费 | 建议 1 年（消费记录保留更久） |

**`ai_manifest` 为什么不能删除**：
- `ADR-205` 决策 4 要求「恢复必须使用原 Manifest」—— 删除后无法恢复。
- 审计追溯要求「Run 能回答使用了哪些配置版本」。

**作废而非删除**：
```sql
UPDATE ai_manifest
   SET invalidated_at = NOW(), invalidated_reason = 'CONFIG_REVOKED'
 WHERE tenant_id = ? AND run_id = ?;
```
> `ADR-205` §8.4：配置 `REVOKED` 后，已创建未执行的 Run 需检查 Manifest 是否仍允许执行。

---

# 9. 事务边界与并发控制

## 9.1 Run 创建时的原子性（核心）

```sql
BEGIN
  -- 1. 创建 Run
  INSERT INTO platform_run (...) RETURNING id INTO v_run_id;

  -- 2. 生成并写入 Manifest（同事务）
  INSERT INTO ai_manifest (tenant_id, run_id, manifest_hash, content, ...)
    VALUES (...);

  -- 3. 写入 platform_task（若需要）
  INSERT INTO platform_task (..., manifest_hash) VALUES (..., v_manifest_hash);

  -- 4. 写 Outbox（ADR-208）
  INSERT INTO platform_outbox (...) VALUES (...);
COMMIT
```

**必须同事务**：若 Manifest 写入失败但 Run 已创建，会出现"有 Run 无 Manifest"的不可恢复状态。

## 9.2 发布时的回执校验

```sql
BEGIN
  -- ADR-205 决策 3 的 6 条件
  SELECT * FROM ai_validation_receipt
   WHERE tenant_id = :tenant
     AND target_type = :type
     AND target_version_id = :version_id
     AND content_hash = :content_hash          -- 条件 2
     AND dependency_hash = :dep_hash           -- 条件 3
     AND schema_version = :schema_ver          -- 条件 5
     AND validation_status = 'PASS'            -- 条件 4
     AND expires_at > NOW()                    -- 条件 6
     AND consumed_at IS NULL
   ORDER BY issued_at DESC LIMIT 1
   FOR UPDATE;                                  -- 防并发重复消费

  -- 校验通过后标记消费
  UPDATE ai_validation_receipt SET consumed_at = NOW(), consumed_by = :user WHERE id = :receipt_id;

  -- CAS 更新发布指针
  UPDATE ai_agent_config SET published_version_id = :version_id, row_version = row_version + 1
   WHERE tenant_id = :tenant AND id = :config_id AND row_version = :expected;
COMMIT
```

> **`FOR UPDATE` 的必要性**：两个管理员同时发布同一版本时，回执必须只能被消费一次（`SPEC-CONC-001` C1 + C2）。

## 9.3 并发场景矩阵

| 场景 | 机制 | 依据 |
|---|---|---|
| 同 Run 重复创建 Manifest | `uk_ai_manifest_run` 唯一约束 | `SPEC-CONC-001` C3 |
| 并发发布同一版本 | 回执 `FOR UPDATE` + 发布指针 CAS | C1 + C2 |
| 回执重复消费 | `consumed_at IS NULL` 条件 + 行锁 | C1 |
| Manifest 作废并发 | CAS（`WHERE invalidated_at IS NULL`） | C1 |

---

# 10. 初始化数据设计

| 数据 | 是否 seed |
|---|---|
| 所有枚举值 | ❌（由 CHECK 表达） |
| **Schema 版本基线** | ⚠️ 可选（`schema_version='1.0'` 作为默认） |

---

# 11. Migration 升级与回滚策略

## 11.1 迁移顺序

```
1. ai_manifest          （依赖 sys_tenant, platform_run）
2. ai_validation_receipt （依赖 sys_tenant, sys_user）
```

> ⚠️ **必须晚于 DB-007（`platform_run`）**，否则外键失败。

## 11.2 回滚（`DB-013` §7）

| 表 | 档位 | 说明 |
|---|---|---|
| `ai_manifest` | **R-不可逆** | 含历史 Run 的权威快照，删除后无法恢复执行能力 |
| `ai_validation_receipt` | **R-不可逆** | 含发布校验历史，是审计证据 |

**逆向顺序**：`2 → 1`

> ⚠️ 两表都是 R-不可逆：**初始迁移可 DROP，但一旦有数据就只能备份恢复**。

## 11.3 前向兼容

- 新增 Manifest Schema 版本：`schema_version` 直接存新值，**不影响旧 Manifest**。
- 新增 `target_type`：需先扩 CHECK。

---

# 12. 验收标准

| 编号 | 验收项 | 通过条件 |
|---|---|---|
| DB016-001 | Manifest 与 Run 1:1 | `uk_ai_manifest_run` 生效 |
| DB016-002 | Manifest 不可变 | `content`/`manifest_hash` 无法 UPDATE |
| DB016-003 | Hash 长度强制 | `manifest_hash`/`dependency_hash` 必须 64 位 |
| DB016-004 | 完整快照 | `content` 含可复现执行的完整 JSON |
| DB016-005 | 依赖 Hash 独立 | `dependency_hash` 独立存储可查询 |
| DB016-006 | Deadline 必填 | `deadline_at NOT NULL` |
| DB016-007 | 无秘密 | `content` 中不含 Key 明文（应用层校验） |
| DB016-008 | 作废留痕 | `invalidated_at` 时 `invalidated_reason` 非空 |
| DB016-009 | 与 platform_run 一致 | `platform_task.manifest_hash == ai_manifest.manifest_hash` |
| DB016-010 | 回执 6 条件可查 | `ix_ai_validation_receipt_lookup` 支持全部 6 条件 |
| DB016-011 | 回执三态 | 只能是 `PASS`/`FAIL`/`INDETERMINATE` |
| DB016-012 | **INDETERMINATE 不被折叠** | 可插入且不视为 FAIL |
| DB016-013 | content_hash ≠ receipt_hash | 两列独立存在 |
| DB016-014 | 有效期强制 | `expires_at > issued_at` |
| DB016-015 | 消费留痕 | `consumed_at` 时 `consumed_by` 非空 |
| DB016-016 | 回执不可重复消费 | `FOR UPDATE` + `consumed_at IS NULL` |
| DB016-017 | 多态目标完整 | 5 类 `target_type` 均支持 |
| DB016-018 | 租户隔离 | Manifest 不能引用其他租户 Run |
| DB016-019 | 跨库红线 | `platform_db` 中无 `engine_*` 引用 |
| DB016-020 | 恢复用原 Manifest | 作废的 Manifest 不参与新执行 |

---

# 13. 待确认决策

| 编号 | 事项 | 状态 | 阻塞 |
|---|---|---|---|
| `DB16-DEC-001` | Manifest Schema 版本策略（`CONFIG-DEC-003`） | ⏳ 待定 | `schema_version` 取值 |
| `DB16-DEC-002` | **`INDETERMINATE` 在传输层的表达** | ✅ **已裁定**：契约新增 `validationStatus` 三态 + `valid` 降为派生布尔（`DEC-DB-001` 裁定三） | 需同步 `API契约` §3 |
| `DB16-DEC-003` | 回执有效期数值（`CONFIG-DEC-004`） | ⏳ 待定 | `expires_at` 默认值 |
| `DB16-DEC-004` | Manifest 保留期限 | ⏳ 待定 | 归档策略 |
| `DB16-DEC-005` | `content` 是否需压缩存储 | ⏳ 待定 | 大 JSONB 性能 |
| `DB16-DEC-006` | Manifest 是否需按时间分区 | ⏳ 待定 | 大表设计 |
| `DB16-DEC-007` | `ai_manifest` 是否纳入 `database/ddl/12_sys_manifest.sql` | ⏳ 待定 | DDL 文件划分 |

## 13.1 `INDETERMINATE` 传输层裁定摘要（`DEC-DB-001` 裁定三）

**问题**：DB 层三态（`PASS`/`FAIL`/`INDETERMINATE`）vs 契约层二值（`valid: boolean`）。

**裁定**：**扩展契约保留三态**，不改 DB。

```text
{
  "validationStatus": "PASS" | "FAIL" | "INDETERMINATE",
  "valid": true,                    // = (validationStatus == "PASS")，派生字段
  "errors": [], "warnings": [],
  "engineProtocolVersion": "1.0",
  "contentHash": "<64-hex>",      // 新增：被校验配置的 Hash
  "receiptHash": "<64-hex>",      // 回执自身防篡改
  "expiry": "2026-12-15T11:30:00Z"
}
```

| 状态 | 能否发布 | 错误码 | HTTP |
|---|---|---|---|
| `PASS` | ✅ | — | — |
| `FAIL` | ❌ | `CONFIG_VALIDATION_FAILED` | 422 |
| `INDETERMINATE` | ❌ | `CONFIG_VALIDATION_INDETERMINATE` | **503** |

> ⚠️ **`INDETERMINATE` 用 503 而非 422**：422 表示「你的请求有问题」，503 表示「我暂时无法判断」——**责任方不同**，直接影响运维排查方向。

> ⚠️ **`contentHash` 为新增字段**：`ADR-205` 决策 3 六条件中「`receipt.content_hash == target.content_hash`」需要该字段，而 `API契约` 原只有 `receiptHash`。

---

# 14. 与其他 DB 文档的依赖关系

| 方向 | 文档 | 关系 |
|---|---|---|
| **上游** | DB-001 | `sys_tenant` / `sys_user` |
| **上游** | DB-007 | `platform_run`（1:1 绑定） |
| **上游** | DB-003/004/006 | 5 类 `*_version`（回执目标 + Manifest 依赖） |
| **下游** | DB-009 | Python 侧 `engine_execution.manifest_json` 是**副本**，需与本文 Hash 一致 |
| **下游** | DB-013 | 迁移顺序必须在 DB-007 之后 |

## 14.1 Python 侧的关系

| Java（本文） | Python（DB-009） | 一致性要求 |
|---|---|---|
| `ai_manifest`, `manifest_hash`, `content` | `engine_execution.manifest_json`, `hash` | **Hash 必须相同** |
| `ai_validation_receipt` | 无对应（回执是 Java 侧治理数据） | — |

> ⚠️ **Python 不存回执**：回执是发布校验的治理证据，只归 Java。

---

# 15. 最终设计结论

| 结论 | 说明 |
|---|---|
| **2 表闭合 `ADR-205` 决策 3/4** | Manifest 权威快照 + 发布校验回执 |
| **Manifest 不可变** | 只能作废，不能修改或删除 |
| **`content` JSONB 而非拆表** | 依赖集合是动态数组，拆表失真 |
| **回执多态指向 5 类版本** | 复用 `sys_resource_acl` 已验证的多态模式 |
| **`content_hash` ≠ `receipt_hash`** | 前者是配置 Hash，后者是回执防篡改 |
| **`INDETERMINATE` 三态不可折叠** | 折叠为 FAIL 误导排查，折叠为 PASS 是漏洞 |
| **`platform_task.manifest_hash` 保留** | 作为快速查询锚点，与本文 Hash 必须一致 |

---

# 16. 修订历史

| 版本 | 日期 | 内容 | 状态 |
|---|---|---|---|
| **V1.0-DRAFT** | 2026-12-15 | 建立 Manifest 与 Validate 回执数据库设计：2 表（`ai_manifest` 权威快照含完整 JSONB content + 双 Hash + 作废标记 / `ai_validation_receipt` 多态指向 5 类版本 + 三态 + 双 Hash + 消费留痕）；完整 DDL；4 个部分索引（有效 Manifest 查询、回执 6 条件查找、过期清理、非 PASS 排查）；Run 创建原子性 + 发布 6 条件校验 `FOR UPDATE`；20 项验收；7 项待决（含 `INDETERMINATE` 传输层表达） | **DRAFT** |

---

**文档状态：V1.0-DRAFT。本文定义目标数据库设计，不代表 2 表已创建。`DB16-DEC-002`（`INDETERMINATE` 传输层表达）需与 `API契约` 同步变更后才能冻结。**