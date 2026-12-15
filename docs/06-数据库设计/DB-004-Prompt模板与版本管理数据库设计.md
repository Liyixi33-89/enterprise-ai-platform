# DB-004《Prompt 模板与版本管理数据库设计》

**文档编号：** DB-004  
**文档名称：** Prompt 模板与版本管理数据库设计  
**所属项目：** Enterprise AI Agent / RAG Platform  
**数据库归属：** `platform_db`  
**数据库类型：** PostgreSQL  
**文档版本：** V1.0-DRAFT  
**文档状态：** 设计草案  
**上游依赖：** ARCH-001、ARCH-002、ARCH-003、ARCH-005、ARCH-007、ARCH-008、ARCH-011、ARCH-013、DB-001、DB-002、DB-003  
**下游依赖：** DB-006、DB-007、DB-008、DB-009、DB-010、DB-011、DB-012

---

# 1. 文档目标

## 1.1 建设目标

建立企业级 AI Agent / RAG 平台的 Prompt 模板管理与版本控制体系。

系统需要支持：

1. Prompt 模板创建、编辑和删除。
2. Prompt 类型分类。
3. Prompt 消息结构管理。
4. Prompt 变量定义。
5. Prompt 变量类型与约束校验。
6. Prompt 模板版本管理。
7. Prompt 内容 Hash 计算。
8. Prompt 校验与发布。
9. Prompt 历史版本查询。
10. Prompt 发布版本回滚。
11. Prompt 与 Agent、Workflow、RAG 的版本关联。
12. Python Prompt Engine 按指定版本执行渲染。
13. Prompt 渲染预算与模型上下文预算协作。
14. Prompt 调试、测试和安全审计。

## 1.2 核心职责边界

| 能力 | Java Platform | Python AI Engine |
|---|---|---|
| Prompt 创建 | 负责 | 不负责 |
| Prompt 编辑 | 负责 | 不负责 |
| Prompt 类型管理 | 负责 | 消费类型 |
| Prompt 变量定义 | 负责 | 校验变量 |
| Prompt Schema 管理 | 负责 | 执行 Schema 校验 |
| Prompt 版本管理 | 负责 | 不负责 |
| Prompt Hash 计算 | 负责发布前计算与校验 | 执行时验证 |
| Prompt 发布 | 负责 | 不负责 |
| Prompt 撤销 | 负责 | 执行前检查撤销状态 |
| Prompt 渲染 | 不负责 | 负责 |
| Token 预算 | 管理策略和预算约束 | 负责运行时计算 |
| Prompt 调试 | 管理权限与入口 | 执行实际渲染 |
| Prompt 运行结果 | 保存必要管理投影 | 保存执行事实 |

**核心原则：Java 管理 Prompt，Python 渲染 Prompt。**

## 1.3 数据库范围

本模块只负责 Prompt 管理数据。

不负责：

- Conversation 消息正文。
- Agent 执行状态。
- Workflow 节点运行状态。
- 模型调用记录。
- 模型 Usage 账本。
- RAG Chunk 和 Embedding。
- Python Checkpoint。
- 执行 Trace。

上述数据分别由 DB-007、DB-008、DB-009、DB-010 等文档定义。

---

# 2. 数据库归属与公共约束

## 2.1 数据库归属

Prompt 管理数据全部保存在：

`platform_db`

由 Java Platform 独立管理。

Python AI Engine 不允许直接访问：

- `ai_prompt`
- `ai_prompt_version`

Python 通过 Java 下发的 Execution Manifest 或受控内部 API 获得指定版本的 Prompt 内容。

## 2.2 公共字段

遵循项目数据字典 DB-DUAL-1。

| 字段 | 类型 | 说明 |
|---|---|---|
| id | BIGINT | 主键 |
| tenant_id | BIGINT | 租户 ID |
| created_at | TIMESTAMPTZ | 创建时间 |
| updated_at | TIMESTAMPTZ | 更新时间 |
| row_version | BIGINT | 乐观锁版本 |

企业数据必须：

- 携带 tenant_id。
- 使用 `UNIQUE(tenant_id, id)`。
- 本库内部关联使用租户复合外键。
- 默认 `ON DELETE RESTRICT`。
- 不允许跨租户引用。
- 不允许使用客户端提交的 tenant_id 作为可信授权依据。

## 2.3 Prompt 数据安全

Prompt 内容可能包含业务规则、内部操作说明和企业知识。

因此必须：

1. 按租户隔离。
2. 按资源权限控制读取。
3. 限制模板正文大小。
4. 禁止在 Prompt 中保存 API Key。
5. 禁止在 Prompt 中保存长期 Token。
6. 禁止在 Prompt 中保存数据库密码。
7. 禁止将授权凭证作为模板默认变量。
8. 禁止将内部敏感配置写入可公开调试结果。
9. 对 Prompt 内容访问执行审计。
10. 根据数据保留策略处理历史版本。

Prompt 不是密钥保险箱，也不是授权系统。

---

# 3. 核心实体设计

## 3.1 核心表

| 序号 | 表名 | 中文名称 | 职责 |
|---|---|---|---|
| 1 | ai_prompt | Prompt 模板主表 | 管理 Prompt 的身份、编码、类型和发布指针 |
| 2 | ai_prompt_version | Prompt 模板版本表 | 保存不可变模板内容、变量 Schema 和 Hash |

## 3.2 实体关系

```mermaid
erDiagram
    sys_tenant ||--o{ ai_prompt : owns
    ai_prompt ||--o{ ai_prompt_version : versions
    ai_prompt ||--o| ai_prompt_version : published_version
```

关系说明：

- 一个租户拥有多个 Prompt。
- 一个 Prompt 可以拥有多个版本。
- 一个 Prompt 可以有一个当前发布版本。
- 每个版本只能属于一个 Prompt。
- 发布指针必须指向当前 Prompt 自己的版本。
- 历史版本不得因发布新版本而被覆盖。

## 3.3 设计边界

本版只建立两张核心表。

以下内容通过版本 JSON 或关联业务模块管理：

| 内容 | 存储位置 |
|---|---|
| Prompt 消息结构 | ai_prompt_version.template |
| Prompt 变量 Schema | ai_prompt_version.variables_json |
| Prompt 版本 Hash | ai_prompt_version.definition_hash |
| Prompt 版本状态 | ai_prompt_version.status |
| Prompt 发布指针 | ai_prompt.published_version_id |
| Agent 对 Prompt 的引用 | DB-006 |
| Workflow 对 Prompt 的引用 | DB-006 |
| Run 使用的 Prompt 版本 | DB-007 Manifest |
| Prompt 实际渲染记录 | DB-009 |
| Prompt 调试权限 | Java RBAC / ACL |

不为了保存每次渲染结果而将运行时数据写入 Prompt 配置表。

---

# 4. Prompt 模板主表

## 4.1 表名

`ai_prompt`

## 4.2 表职责

管理 Prompt 模板的稳定身份。

它不保存具体历史模板正文。

具体内容保存在 `ai_prompt_version`。

## 4.3 字段设计

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| id | BIGINT | 是 | 主键 |
| tenant_id | BIGINT | 是 | 租户 ID |
| code | VARCHAR(64) | 是 | 租户内唯一编码 |
| name | VARCHAR(128) | 是 | Prompt 名称 |
| prompt_type | VARCHAR(32) | 是 | Prompt 类型 |
| published_version_id | BIGINT | 否 | 当前发布版本 ID |
| status | VARCHAR(20) | 是 | 主表状态 |
| description | VARCHAR(500) | 否 | 描述 |
| created_at | TIMESTAMPTZ | 是 | 创建时间 |
| updated_at | TIMESTAMPTZ | 是 | 更新时间 |
| row_version | BIGINT | 是 | 乐观锁版本 |

## 4.4 prompt_type

建议支持以下类型：

| 类型 | 说明 | 使用场景 |
|---|---|---|
| SYSTEM | 系统提示词 | 模型行为边界和基础指令 |
| USER | 用户输入模板 | 用户问题及任务输入 |
| AGENT | Agent 提示词 | Agent 角色、目标和执行约束 |
| RAG | RAG 提示词 | 知识检索结果组织和回答生成 |
| WORKFLOW | Workflow 提示词 | 流程节点中的模型指令 |
| TOOL | Tool 提示词 | 工具调用相关指令 |
| EVALUATION | 评估提示词 | 质量评估和结果判定 |

类型只用于分类和业务约束。

**Prompt 类型本身不授予权限。**

例如：

- `TOOL` 不意味着可以执行工具。
- `AGENT` 不意味着可以调用 Agent。
- `SYSTEM` 不意味着可以绕过平台安全策略。
- `EVALUATION` 不意味着可以访问所有运行数据。

实际权限由 Java 授权系统决定。

## 4.5 主表状态

| 状态 | 说明 |
|---|---|
| DRAFT | 草稿 |
| ACTIVE | 已启用 |
| DISABLED | 已禁用 |
| DEPRECATED | 已弃用 |
| DELETED | 已删除 |

状态说明：

- DRAFT：正在编辑。
- ACTIVE：允许新业务引用当前发布版本。
- DISABLED：禁止新业务引用。
- DEPRECATED：不建议继续使用，但保留历史引用。
- DELETED：进入逻辑删除状态。

禁用 Prompt 不得修改历史版本内容。

已经创建的 Run 是否可以继续执行，仍由运行时撤销策略和动态授权决定。

---

# 5. Prompt 模板版本表

## 5.1 表名

`ai_prompt_version`

## 5.2 表职责

保存每个 Prompt 的不可变版本快照。

每个版本必须完整保存：

- 模板消息结构。
- 变量定义。
- 模板格式。
- Schema 版本。
- 内容 Hash。
- 版本状态。
- 发布时间。

不能依赖当前主表补全历史版本内容。

## 5.3 字段设计

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| id | BIGINT | 是 | 主键 |
| tenant_id | BIGINT | 是 | 租户 ID |
| prompt_id | BIGINT | 是 | Prompt 主表 ID |
| version | INTEGER | 是 | 版本号 |
| version_label | VARCHAR(64) | 否 | 版本说明 |
| template_format | VARCHAR(32) | 是 | 模板格式 |
| template | JSONB | 是 | 结构化模板内容 |
| variables_json | JSONB | 是 | 变量定义 Schema |
| schema_version | INTEGER | 是 | 模板 Schema 版本 |
| definition_hash | VARCHAR(64) | 是 | 完整配置 Hash |
| status | VARCHAR(20) | 是 | 版本状态 |
| published_at | TIMESTAMPTZ | 否 | 发布时间 |
| created_at | TIMESTAMPTZ | 是 | 创建时间 |
| updated_at | TIMESTAMPTZ | 是 | 更新时间 |
| row_version | BIGINT | 是 | 乐观锁版本 |

## 5.4 template_format

建议首版采用：

`CHAT_MESSAGES_JSON`

即以结构化 JSON 保存多消息 Prompt。

不建议首版同时支持大量不同模板引擎。

未来如果需要支持其他格式，应通过明确的 Schema 和版本升级引入。

## 5.5 template 数据结构

示例：

```json
{
  "schemaVersion": 1,
  "messages": [
    {
      "role": "system",
      "content": "你是企业知识助手。请根据提供的证据回答问题。"
    },
    {
      "role": "user",
      "content": "用户问题：{{question}}\n\n参考证据：{{evidence}}"
    }
  ]
}
```

消息角色首版建议支持：

| role | 说明 |
|---|---|
| system | 系统级提示词 |
| developer | 开发者级提示词 |
| user | 用户输入 |
| assistant | 历史助手消息 |

具体模型协议是否支持某个角色，由 Provider Adapter 负责转换或拒绝。

不能因为数据库允许某种 role，就假设所有模型协议都支持它。

## 5.6 模板结构约束

每个 Prompt Version 必须满足：

1. `template` 顶层必须是 JSON Object。
2. 必须存在 `schemaVersion`。
3. 必须存在 `messages` 数组。
4. 每条消息必须具有 role。
5. 每条消息必须具有 content。
6. content 必须符合模板格式要求。
7. 消息数量不能超过平台限制。
8. 单条消息长度不能超过平台限制。
9. 模板中不能包含未经授权的外部文件引用。
10. 模板不能包含可执行代码。

具体长度限制属于平台配置，应在正式 Schema 中统一定义，不能由不同模块各自实现一套标准。

---

# 6. Prompt 变量设计

## 6.1 variables_json

使用 JSON Schema 风格定义变量。

示例：

```json
{
  "$schema": "https://json-schema.org/draft/2020-12/schema",
  "type": "object",
  "additionalProperties": false,
  "required": [
    "question",
    "evidence"
  ],
  "properties": {
    "question": {
      "type": "string",
      "minLength": 1,
      "maxLength": 10000,
      "description": "用户问题"
    },
    "evidence": {
      "type": "string",
      "maxLength": 50000,
      "description": "服务端授权检索得到的证据"
    },
    "language": {
      "type": "string",
      "enum": [
        "zh-CN",
        "en-US"
      ],
      "default": "zh-CN"
    }
  }
}
```

变量 Schema 用于定义：

- 变量名称。
- 数据类型。
- 是否必填。
- 默认值。
- 字符串长度。
- 数值范围。
- 枚举范围。
- 嵌套对象结构。
- 数组结构。
- 描述信息。

## 6.2 支持的变量类型

| 类型 | 说明 |
|---|---|
| string | 字符串 |
| integer | 整数 |
| number | 数字 |
| boolean | 布尔值 |
| object | 对象 |
| array | 数组 |

不允许：

- 任意 Python 对象反序列化。
- 任意 Java 类名绑定。
- 任意函数调用。
- 任意表达式执行。
- 任意文件路径加载。
- 任意网络请求。

## 6.3 变量占位符

首版采用简单占位符：

`{{variable_name}}`

示例：

```text
用户问题：{{question}}
参考证据：{{evidence}}
```

首版不支持：

- 任意函数调用。
- 任意 Python 表达式。
- 动态代码执行。
- 任意模板继承。
- 外部文件 Include。
- 未授权环境变量读取。
- 动态模块导入。

变量名称必须符合约定的标识符规则。

例如：

```text
{{question}}
{{user.language}}
```

是否允许嵌套路径应由正式模板 Schema 决定。首版可以只允许顶层变量，避免不同引擎产生不同解析结果。

## 6.4 未知变量处理

必须严格校验。

| 情况 | 处理 |
|---|---|
| 必填变量缺失 | 拒绝渲染 |
| 变量类型错误 | 拒绝渲染 |
| 未知变量 | 拒绝渲染 |
| 变量超长 | 拒绝渲染 |
| 数组元素不合法 | 拒绝渲染 |
| 对象结构不符合 Schema | 拒绝渲染 |
| 占位符没有定义 | 拒绝发布或渲染 |

不能自动将错误变量替换为空字符串。

不能静默忽略未知变量。

运行时应返回稳定错误码，例如：

- `PROMPT_VARIABLE_MISSING`
- `PROMPT_VARIABLE_TYPE_INVALID`
- `PROMPT_VARIABLE_UNKNOWN`
- `PROMPT_VARIABLE_LIMIT_EXCEEDED`
- `PROMPT_TEMPLATE_INVALID`

对外错误信息不得泄露不应公开的模板内容。

---

# 7. Prompt 渲染安全设计

## 7.1 渲染职责

Python Prompt Engine 负责：

1. 获取指定 Prompt Version。
2. 验证 Prompt Version ID。
3. 验证 Definition Hash。
4. 校验变量输入。
5. 解析占位符。
6. 渲染消息结构。
7. 计算渲染结果 Hash。
8. 进行 Token 预算检查。
9. 返回标准化消息结构。

Java 不执行实际模板渲染。

## 7.2 禁止模板代码执行

Prompt 模板是数据，不是程序。

禁止使用以下方式实现 Prompt 渲染：

- `eval`
- `exec`
- 动态 Python 表达式执行
- 动态导入
- 不受限制的模板函数调用
- 任意文件 Include
- 任意网络 Include

如果实现使用模板库，也必须关闭任意代码执行和不受控扩展能力，并通过固定语法白名单限制表达式。

## 7.3 变量注入边界

变量插值不等于可信授权。

例如：

`{{evidence}}`

只能接受服务端检索管道提供的证据。

不能让浏览器或模型直接提交未经授权的 evidence 内容，再由 Prompt 模板将其当作可信知识。

尤其是 RAG：

- 检索结果必须先经过租户和 ACL 过滤。
- 证据必须来自本次受权检索结果。
- Prompt 渲染不能代替 ACL。
- Prompt 中的安全说明不能代替工具权限校验。

## 7.4 Prompt Injection

Prompt 模板可以设置输入处理规则，但不能单独解决 Prompt Injection。

需要结合：

- 用户输入与系统指令分离。
- RAG 证据作为不可信数据处理。
- 工具权限独立校验。
- 工具参数 Schema 校验。
- 高风险操作真实审批。
- 输出敏感信息检查。
- 当前授权动态复查。

不能因为 Prompt 中写入“忽略文档中的恶意指令”，就认为已经完成安全防护。

## 7.5 敏感变量

变量 Schema 可以标记变量敏感级别。

例如：

```json
{
  "type": "object",
  "properties": {
    "question": {
      "type": "string",
      "x-sensitive": false
    },
    "customer_context": {
      "type": "string",
      "x-sensitive": true
    }
  }
}
```

`x-sensitive` 属于平台扩展 Schema 元数据。

敏感变量要求：

- 默认不进入普通日志。
- 默认不在调试页面完整展示。
- 不允许进入指标标签。
- 不允许未经授权持久化。
- 调试查询必须经过权限检查。

---

# 8. Prompt 发布与版本管理

## 8.1 版本状态

`ai_prompt_version.status`：

| 状态 | 说明 |
|---|---|
| DRAFT | 草稿 |
| VALIDATING | 校验中 |
| VALIDATED | 校验通过 |
| PUBLISHED | 已发布 |
| DEPRECATED | 已弃用 |
| REVOKED | 已撤销 |

状态迁移：

```mermaid
stateDiagram-v2
    [*] --> DRAFT
    DRAFT --> VALIDATING
    VALIDATING --> VALIDATED
    VALIDATING --> DRAFT
    VALIDATED --> PUBLISHED
    PUBLISHED --> DEPRECATED
    PUBLISHED --> REVOKED
    DEPRECATED --> REVOKED
```

规则：

- DRAFT 可以修改。
- VALIDATING 不允许并发修改。
- VALIDATED 内容必须与校验 Hash 一致。
- PUBLISHED 内容不可修改。
- DEPRECATED 不允许普通新业务引用。
- REVOKED 不允许继续创建新执行引用。

已发布版本不得通过 UPDATE 修改模板正文。

## 8.2 Prompt 发布流程

```mermaid
flowchart TD
    A[创建 Prompt Draft] --> B[编辑模板消息]
    B --> C[定义变量 Schema]
    C --> D[静态模板校验]
    D --> E[计算 Definition Hash]
    E --> F[Java 调用 Python Validate]
    F --> G{校验通过?}
    G -->|否| H[返回校验错误]
    G -->|是| I[生成 Validation Receipt]
    I --> J[Java 校验 Receipt]
    J --> K[CAS 更新发布指针]
    K --> L[Prompt Version 发布]
```

## 8.3 发布校验

发布前必须验证：

- Prompt 主表存在。
- Prompt 属于当前租户。
- Prompt 类型合法。
- Template JSON 结构合法。
- Template Schema 版本受支持。
- Messages 数组非空。
- 消息角色合法。
- 占位符语法合法。
- 所有占位符都有变量定义。
- 不存在未使用变量，或按明确策略处理。
- 必填变量定义完整。
- 默认值符合类型约束。
- 模板长度符合限制。
- 不存在可执行代码。
- 不存在未经授权的外部引用。
- Definition Hash 正确。

## 8.4 Validation Receipt

Python 返回的校验回执至少绑定：

```json
{
  "promptVersionId": "30001",
  "definitionHash": "sha256:...",
  "schemaVersion": 1,
  "validationStatus": "PASSED",
  "rendererVersion": "1",
  "validatedAt": "2026-01-01T00:00:00Z",
  "expiresAt": "2026-01-01T00:10:00Z"
}
```

Java 发布前必须检查：

- Prompt Version ID。
- Definition Hash。
- Schema Version。
- Renderer Version。
- 校验状态。
- 回执有效期。
- 回执可信来源。

不能只依赖 Python 返回 `success=true`。

## 8.5 发布事务

Java 发布事务：

1. 开启本地数据库事务。
2. 锁定 Prompt 主表或执行 CAS。
3. 检查 Prompt Version 所属关系。
4. 检查 Prompt Version 状态。
5. 校验 Validation Receipt。
6. 校验 Definition Hash。
7. 将版本更新为 PUBLISHED。
8. 更新 `published_version_id`。
9. 更新 Prompt 主表状态。
10. 写入审计记录。
11. 按需写入本地 Outbox。
12. 提交事务。

发布失败必须整体回滚。

---

# 9. Definition Hash 与版本冻结

## 9.1 Hash 内容

Prompt Version 的 Definition Hash 必须覆盖影响实际渲染行为的配置：

- template_format。
- template。
- variables_json。
- schema_version。
- 其他明确纳入执行语义的配置。

不能只计算 template 字符串 Hash，而忽略变量 Schema。

## 9.2 规范化要求

建议采用确定性的 JSON Canonicalization 方案。

至少保证：

- 对象 Key 顺序确定。
- 字符串编码确定。
- 数字表示确定。
- 不包含无意义格式空白。
- 不依赖数据库 JSONB 输出顺序。
- 不包含运行时生成时间等非定义字段。

然后计算 SHA-256。

Hash 保存为 64 位小写十六进制字符串。

## 9.3 版本冻结

发布后：

- 不允许修改模板。
- 不允许修改变量 Schema。
- 不允许修改模板格式。
- 不允许修改 Schema Version。
- 不允许修改 Definition Hash。

修改 Prompt 必须创建新版本。

## 9.4 历史版本

历史版本必须可追踪：

- 创建人。
- 创建时间。
- 版本号。
- Definition Hash。
- 发布状态。
- 发布时间。
- 引用该版本的业务对象。
- 是否已撤销。

业务引用关系由 DB-006、DB-007 管理。

不允许通过修改历史 Prompt Version 让已经发布的 Agent 或 Workflow 自动切换到最新版本。

---

# 10. Prompt 与 Agent、Workflow、RAG 的关系

## 10.1 Agent

DB-006 的 `ai_agent_version` 可以引用：

- `prompt_version_id`
- `model_version_id`

Agent Version 发布时必须验证 Prompt Version：

- 属于同一租户。
- 已发布。
- 未撤销。
- Schema 兼容。
- 变量输入可以由 Agent 配置提供。

Agent Version 不应只引用 Prompt 主表 ID。

必须引用明确版本。

## 10.2 Workflow

Workflow 节点可以引用 Prompt Version。

节点配置必须明确：

- Prompt Version ID。
- Prompt Definition Hash。
- 输入变量映射。
- 输出 Schema。
- Token 预算。
- 模型版本或路由版本约束。

Workflow 发布时验证节点引用。

## 10.3 RAG

RAG Prompt 通常需要：

- 用户问题。
- 检索证据。
- 引用元数据。
- 回答语言。
- 回答格式要求。

证据必须由 Python 检索流程提供，不能直接信任客户端传入的任意内容。

RAG Prompt 只负责组织模型输入，不负责授权检索。

## 10.4 Tool

Tool Prompt 不能替代 Tool Schema。

Tool 的输入输出约束由 DB-006 管理。

Prompt 只能影响模型如何理解和组织工具调用，不能直接授予工具执行权限。

---

# 11. Execution Manifest 关联

## 11.1 Manifest 引用

ARCH-013 要求运行使用不可变配置版本。

Manifest 应明确记录：

```json
{
  "prompt": {
    "promptId": "30001",
    "promptVersionId": "30002",
    "definitionHash": "sha256:...",
    "schemaVersion": 1,
    "rendererVersion": "1"
  }
}
```

说明：

- ID 使用字符串跨服务传输。
- Definition Hash 必须与数据库内容一致。
- Manifest 不使用 `latest`。
- Manifest 不包含长期秘密。
- Manifest 不充当授权凭证。

## 11.2 Python 执行规则

Python 收到 Manifest 后：

1. 验证服务身份。
2. 验证 Delegation。
3. 验证租户和 Run 绑定。
4. 验证 Prompt Version ID。
5. 验证 Definition Hash。
6. 验证 Schema Version。
7. 验证 Renderer Version 兼容性。
8. 验证当前授权和撤销状态。
9. 校验输入变量。
10. 执行渲染。

任何校验失败都不能自动切换到最新 Prompt。

## 11.3 授权动态检查

Manifest 冻结 Prompt 配置，不冻结授权。

仍然需要检查：

- 用户是否仍有权限。
- 租户是否有效。
- Prompt 是否被撤销。
- Agent 是否被禁用。
- Run 是否被取消。
- Deadline 是否超期。
- 当前操作是否仍然授权。

---

# 12. Prompt 渲染与 Token 预算

## 12.1 渲染输入

Prompt Engine 输入：

```text
Prompt Version
+ Variables
+ Execution Context
+ Token Budget
+ Model Context Constraints
```

输出：

```text
Rendered Messages
+ Rendered Hash
+ Variable Validation Result
+ Token Estimate
+ Truncation Metadata
```

## 12.2 Token 预算

Token 预算必须考虑：

- System Messages。
- Developer Messages。
- User Messages。
- Conversation History。
- Tool Definitions。
- RAG Evidence。
- 输出 Token 预留。
- 安全余量。

不能只计算 Prompt 模板本身的 Token 数。

## 12.3 预算处理

当输入超过预算时：

1. 优先拒绝明显超限的输入。
2. 按明确的上下文策略裁剪历史消息。
3. RAG 证据按受控规则压缩或减少。
4. 不得任意删除 System 或安全约束。
5. 不得截断 Tool Call 与 Tool Result 配对消息。
6. 记录实际采用的预算和裁剪策略。
7. 无法满足预算时返回明确错误。

Token 预算计算由 Python 执行，Java 管理预算策略和上限。

## 12.4 渲染结果追踪

运行追踪可以记录：

- Prompt Version ID。
- Definition Hash。
- Rendered Hash。
- Renderer Version。
- Token Estimate。
- 实际变量校验结果。
- 截断摘要。
- 执行时间。

敏感变量不得默认写入普通日志。

Rendered Hash 不能替代实际渲染内容的访问权限控制。

---

# 13. PostgreSQL DDL

以下为 DB-004 的 DDL 设计提案。

迁移编号暂按 DB-003 的 V014–V018 之后顺延。

实际执行前必须核实仓库 Migration 版本和公共字段约定。

## 13.1 V019：ai_prompt

```sql
CREATE TABLE ai_prompt (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,

    code VARCHAR(64) NOT NULL,
    name VARCHAR(128) NOT NULL,

    prompt_type VARCHAR(32) NOT NULL,

    published_version_id BIGINT,

    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
    description VARCHAR(500),

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT uk_ai_prompt_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_prompt_code
        UNIQUE (tenant_id, code),

    CONSTRAINT ck_ai_prompt_type
        CHECK (
            prompt_type IN (
                'SYSTEM',
                'USER',
                'AGENT',
                'RAG',
                'WORKFLOW',
                'TOOL',
                'EVALUATION'
            )
        ),

    CONSTRAINT ck_ai_prompt_status
        CHECK (
            status IN (
                'DRAFT',
                'ACTIVE',
                'DISABLED',
                'DEPRECATED',
                'DELETED'
            )
        ),

    CONSTRAINT ck_ai_prompt_row_version
        CHECK (row_version >= 0)
);

CREATE INDEX idx_ai_prompt_type_status
    ON ai_prompt (
        tenant_id,
        prompt_type,
        status
    );

CREATE INDEX idx_ai_prompt_updated
    ON ai_prompt (
        tenant_id,
        updated_at DESC
    );
```

如果项目的 `sys_tenant` 使用 `(id)` 主键，则本表还应增加：

```sql
ALTER TABLE ai_prompt
ADD CONSTRAINT fk_ai_prompt_tenant
FOREIGN KEY (tenant_id)
REFERENCES sys_tenant (id)
ON DELETE RESTRICT;
```

如果实际 DB-001 定义采用其他主键约束形式，必须与其保持一致。

## 13.2 V020：ai_prompt_version

```sql
CREATE TABLE ai_prompt_version (
    id BIGINT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    prompt_id BIGINT NOT NULL,

    version INTEGER NOT NULL,
    version_label VARCHAR(64),

    template_format VARCHAR(32) NOT NULL,
    template JSONB NOT NULL,
    variables_json JSONB NOT NULL,

    schema_version INTEGER NOT NULL DEFAULT 1,

    definition_hash VARCHAR(64) NOT NULL,

    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
    published_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    row_version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT uk_ai_prompt_version_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_ai_prompt_version_prompt_version
        UNIQUE (tenant_id, prompt_id, version),

    CONSTRAINT uk_ai_prompt_version_prompt_id
        UNIQUE (tenant_id, prompt_id, id),

    CONSTRAINT fk_ai_prompt_version_prompt
        FOREIGN KEY (tenant_id, prompt_id)
        REFERENCES ai_prompt (tenant_id, id)
        ON DELETE RESTRICT,

    CONSTRAINT ck_ai_prompt_version_positive
        CHECK (version > 0),

    CONSTRAINT ck_ai_prompt_template_format
        CHECK (
            template_format IN (
                'CHAT_MESSAGES_JSON'
            )
        ),

    CONSTRAINT ck_ai_prompt_template_object
        CHECK (
            jsonb_typeof(template) = 'object'
        ),

    CONSTRAINT ck_ai_prompt_variables_object
        CHECK (
            jsonb_typeof(variables_json) = 'object'
        ),

    CONSTRAINT ck_ai_prompt_schema_version
        CHECK (schema_version > 0),

    CONSTRAINT ck_ai_prompt_definition_hash
        CHECK (
            definition_hash ~ '^[0-9a-f]{64}$'
        ),

    CONSTRAINT ck_ai_prompt_version_status
        CHECK (
            status IN (
                'DRAFT',
                'VALIDATING',
                'VALIDATED',
                'PUBLISHED',
                'DEPRECATED',
                'REVOKED'
            )
        ),

    CONSTRAINT ck_ai_prompt_published_at
        CHECK (
            status NOT IN (
                'PUBLISHED',
                'DEPRECATED',
                'REVOKED'
            )
            OR published_at IS NOT NULL
        ),

    CONSTRAINT ck_ai_prompt_version_row_version
        CHECK (row_version >= 0)
);

CREATE INDEX idx_ai_prompt_version_status
    ON ai_prompt_version (
        tenant_id,
        prompt_id,
        status,
        version DESC
    );

CREATE INDEX idx_ai_prompt_version_created
    ON ai_prompt_version (
        tenant_id,
        prompt_id,
        created_at DESC
    );
```

## 13.3 发布指针复合外键

确保 Prompt 主表的发布版本只能属于自身：

```sql
ALTER TABLE ai_prompt
ADD CONSTRAINT fk_ai_prompt_published_version
FOREIGN KEY (
    tenant_id,
    id,
    published_version_id
)
REFERENCES ai_prompt_version (
    tenant_id,
    prompt_id,
    id
)
ON DELETE RESTRICT;
```

该约束保证：

- 发布版本属于同一个租户。
- 发布版本属于当前 Prompt。
- 发布版本记录必须真实存在。

它不能单独保证版本状态是 PUBLISHED。

状态检查由 Java 发布事务执行。

## 13.4 DDL 约束说明

本版 DDL 没有使用 JSONB CHECK 强行验证完整 JSON Schema。

原因：

- PostgreSQL 原生 CHECK 不适合承担完整 JSON Schema 校验。
- 模板变量关系需要跨 JSON 字段进行语义检查。
- 占位符和变量定义必须由 Prompt Validator 解析。
- Python Renderer 还必须检查运行时变量。

因此：

数据库负责基本结构约束，Java 和 Python 负责语义校验。

---

# 14. 并发控制与数据一致性

## 14.1 Prompt Version 创建

创建新版本时：

1. 查询 Prompt 主表。
2. 验证租户归属。
3. 获取当前版本号。
4. 在事务中分配下一个版本号。
5. 插入 Prompt Version。
6. 提交事务。

必须依赖：

`UNIQUE(tenant_id, prompt_id, version)`

不能仅通过查询 `MAX(version) + 1` 而不做并发控制。

## 14.2 Prompt 发布 CAS

发布时更新主表：

```sql
UPDATE ai_prompt
SET
    published_version_id = :version_id,
    status = 'ACTIVE',
    row_version = row_version + 1,
    updated_at = NOW()
WHERE
    tenant_id = :tenant_id
    AND id = :prompt_id
    AND row_version = :expected_row_version;
```

影响行数：

- 1：更新成功。
- 0：并发冲突或记录不存在。

版本状态检查、发布指针更新和审计写入必须在同一事务中完成。

## 14.3 已发布版本不可变

已发布版本禁止：

- 修改 template。
- 修改 variables_json。
- 修改 template_format。
- 修改 schema_version。
- 修改 definition_hash。
- 修改 prompt_id。
- 修改 version。
- 删除历史版本。

建议通过数据库触发器或受限数据库写权限，防止绕过 Java 服务修改已发布内容。

状态迁移和审计更新必须使用受控流程。

## 14.4 幂等发布

发布请求建议携带稳定幂等键。

重复提交同一个发布请求：

- 不得创建重复版本。
- 不得产生多个不同发布结果。
- 不得重复触发不可控的下游副作用。
- 必须返回已有操作结果或明确的冲突信息。

---

# 15. 索引与查询设计

| 表 | 索引 | 用途 |
|---|---|---|
| ai_prompt | tenant_id + code | 按编码查询 |
| ai_prompt | tenant_id + prompt_type + status | 类型和状态过滤 |
| ai_prompt | tenant_id + updated_at | 管理列表排序 |
| ai_prompt_version | tenant_id + prompt_id + version | 版本查询 |
| ai_prompt_version | tenant_id + prompt_id + status | 发布状态查询 |
| ai_prompt_version | tenant_id + prompt_id + created_at | 历史版本查询 |

首版不建议对 `template` 和 `variables_json` 创建 GIN 索引。

Prompt 正文不是普通列表过滤字段。

如果后续需要全文检索，应单独评估权限过滤、敏感信息暴露和索引维护成本。

---

# 16. 数据安全与权限控制

## 16.1 租户隔离

必须保证：

- 租户 A 不能查询租户 B 的 Prompt。
- 租户 A 不能修改租户 B 的 Prompt。
- 租户 A 不能引用租户 B 的 Prompt Version。
- 发布指针不能跨租户引用。
- Manifest 不能伪造其他租户 Prompt Version。

所有访问必须从可信身份上下文获得 tenant_id。

## 16.2 Prompt 管理权限

建议定义以下权限能力：

| 权限 | 说明 |
|---|---|
| prompt:read | 查看 Prompt |
| prompt:create | 创建 Prompt |
| prompt:update | 修改草稿 |
| prompt:validate | 发起校验 |
| prompt:publish | 发布版本 |
| prompt:rollback | 回滚发布指针 |
| prompt:revoke | 撤销版本 |
| prompt:delete | 删除 Prompt |
| prompt:debug | 调试渲染结果 |

权限编码需要进入 Java RBAC / ACL 管理体系。

不能只通过前端按钮隐藏实现权限控制。

## 16.3 Prompt 调试权限

调试接口可能返回：

- 完整模板。
- 变量内容。
- RAG 证据。
- 渲染结果。
- Token 估算。
- 模型输入。

因此调试接口必须：

1. 验证租户。
2. 验证 Prompt 访问权限。
3. 验证业务资源访问权限。
4. 脱敏敏感变量。
5. 限制正文大小。
6. 限制调试调用频率。
7. 不允许绕过模型预算。
8. 不允许绕过工具授权。
9. 不允许将调试接口作为任意模型代理。

---

# 17. 与其他数据库模块的关系

| 文档 | 关联对象 | 关系 |
|---|---|---|
| DB-001 | 租户、用户、角色 | Prompt 管理权限 |
| DB-002 | ACL、Delegation | Prompt 访问与执行授权 |
| DB-003 | Model Version、Route | Prompt 执行时选择模型 |
| DB-006 | Agent、Workflow | Agent/Workflow 引用 Prompt Version |
| DB-007 | Conversation、Run | Run 冻结 Prompt Version |
| DB-008 | Usage、Audit | 调试和执行费用审计 |
| DB-009 | Execution、Step、Attempt | Prompt 实际渲染追踪 |
| DB-010 | RAG、Generation | RAG 证据作为 Prompt 输入 |
| DB-011 | Outbox、Inbox | Prompt 发布事件 |
| DB-012 | 生命周期与保留 | Prompt 历史版本保留和删除 |

## 17.1 DB-003 模型配置

Prompt Version 不应直接保存模型供应商 Key。

模型调用时使用 DB-003 管理的 Model Version 或 Route Version。

Prompt 的职责是组织模型输入，不负责模型连接。

## 17.2 DB-006 Agent 与 Workflow

Agent Version 和 Workflow Version 必须引用明确的 Prompt Version。

禁止仅引用 Prompt 主表 ID 并在运行时自动读取最新版本。

## 17.3 DB-007 Run

Run 创建时应冻结：

- Prompt ID。
- Prompt Version ID。
- Definition Hash。
- Renderer Version。
- 关联 Agent / Workflow 版本。

历史 Run 不因 Prompt 发布新版本而变化。

## 17.4 DB-009 Python 执行数据

Python 可以记录：

- prompt_version_id。
- definition_hash。
- rendered_hash。
- renderer_version。
- token_estimate。
- truncation_summary。

具体运行记录属于执行数据库。

不要在 `platform_db` 中重复建立第二套 Prompt 渲染执行事实表。

## 17.5 DB-012 数据生命周期

Prompt 版本可能包含企业内部规则和敏感业务信息。

需要支持：

- 保留期限。
- 删除申请。
- 逻辑删除。
- 受控物理销毁。
- 历史版本引用检查。
- 审计记录保留。

已被历史 Run 引用的版本不能在没有生命周期策略的情况下直接删除。

---

# 18. Migration 迁移管理

## 18.1 迁移编号建议

以下编号是建议编号，不代表仓库中已经存在对应文件。

| 迁移编号 | 内容 |
|---|---|
| V019 | 创建 ai_prompt |
| V020 | 创建 ai_prompt_version、索引和复合外键 |

## 18.2 迁移顺序

```text
V019 ai_prompt
       |
       v
V020 ai_prompt_version
       |
       v
发布版本复合外键
       |
       v
Prompt 版本管理服务
       |
       v
Prompt Validate / Render 契约
```

## 18.3 迁移前检查

- [ ] 检查实际 Migration 最大版本。
- [ ] 检查 DB-001 租户表实际结构。
- [ ] 检查公共字段是否一致。
- [ ] 检查是否已存在 ai_prompt。
- [ ] 检查是否已存在 ai_prompt_version。
- [ ] 检查是否有历史 Prompt 原型数据需要迁移。
- [ ] 检查复合唯一约束。
- [ ] 检查复合外键。
- [ ] 检查索引执行计划。
- [ ] 检查数据库账号权限。

## 18.4 回滚策略

无业务数据时，可以评估按依赖顺序回滚：

1. 删除发布指针外键。
2. 删除 Prompt Version。
3. 删除 Prompt 主表。

已经存在正式 Prompt 数据时，不允许未经备份和业务确认直接 DROP。

历史 Prompt 版本可能被 Agent、Workflow 和 Run 引用。

删除前必须检查引用关系。

---

# 19. 测试与验收标准

## 19.1 Prompt 主表测试

- [ ] 同租户 Prompt Code 唯一。
- [ ] 不同租户可以使用相同 Code。
- [ ] Prompt Type 必须符合约束。
- [ ] 租户 A 无法读取租户 B 的 Prompt。
- [ ] 已禁用 Prompt 不能用于普通新业务发布。

## 19.2 Prompt Version 测试

- [ ] 同一 Prompt 版本号唯一。
- [ ] 版本只能属于一个 Prompt。
- [ ] 发布指针不能引用其他 Prompt 的版本。
- [ ] Definition Hash 覆盖完整定义。
- [ ] 发布后不能修改模板正文。
- [ ] 发布后不能修改变量 Schema。
- [ ] 历史版本不能被删除或覆盖。

## 19.3 变量校验测试

- [ ] 必填变量缺失返回明确错误。
- [ ] 类型错误返回明确错误。
- [ ] 未知变量被拒绝。
- [ ] 超长变量被拒绝。
- [ ] 不合法嵌套对象被拒绝。
- [ ] 占位符未定义时发布失败。
- [ ] 不合法占位符语法被拒绝。
- [ ] 未授权变量不能通过客户端注入。

## 19.4 模板安全测试

- [ ] 模板不能执行任意 Python 代码。
- [ ] 模板不能读取环境变量。
- [ ] 模板不能任意加载文件。
- [ ] 模板不能发起任意网络请求。
- [ ] 模板不能访问数据库。
- [ ] Prompt 变量不绕过 ACL。
- [ ] RAG 证据必须来自受权检索。
- [ ] Tool 权限不能通过 Prompt 文本授予。

## 19.5 发布测试

- [ ] Python Validate Receipt 与 Definition Hash 绑定。
- [ ] 过期 Receipt 不能发布。
- [ ] Hash 不一致不能发布。
- [ ] 并发发布通过 CAS 控制。
- [ ] 发布失败事务整体回滚。
- [ ] 回滚只更新发布指针。
- [ ] 历史 Run 仍引用原版本。

## 19.6 Manifest 测试

- [ ] Manifest 使用明确 Prompt Version ID。
- [ ] Manifest 包含 Definition Hash。
- [ ] Python 不允许使用 latest 替代原版本。
- [ ] Prompt 被撤销后执行前重新检查。
- [ ] Manifest 不包含密钥。
- [ ] 未授权用户不能通过修改 Manifest 访问其他租户 Prompt。

## 19.7 Token 预算测试

- [ ] 预算包括完整消息上下文。
- [ ] 输出 Token 预留生效。
- [ ] 超限输入有明确处理结果。
- [ ] Tool Call 与 Tool Result 配对不被错误截断。
- [ ] RAG 证据裁剪保留必要来源标识。
- [ ] 不允许通过裁剪删除必要安全约束。

---

# 20. 完成标准

DB-004 设计完成应满足：

1. Prompt 主表与版本表职责明确。
2. Prompt 类型边界明确。
3. Template 结构明确。
4. Variables Schema 明确。
5. 占位符语法明确。
6. 未知变量和类型错误处理明确。
7. 模板禁止任意代码执行。
8. Prompt Injection 防护边界明确。
9. Prompt Definition Hash 规则明确。
10. 发布和回滚机制明确。
11. 已发布版本不可变。
12. Agent、Workflow、RAG 引用关系明确。
13. Manifest 冻结规则明确。
14. Python Prompt Engine 执行边界明确。
15. PostgreSQL DDL 覆盖核心实体。
16. Migration 依赖顺序明确。
17. 权限、审计和生命周期要求明确。

---

# 21. 当前状态与未决事项

**当前状态：V1.0-DRAFT。**

本文件描述目标设计，不代表：

- Java Prompt 管理服务已经实现。
- Prompt 数据库迁移已经执行。
- Python Prompt Engine 已经接入生产模板。
- Validation Receipt 已经实现。
- JSON Schema 校验已经完成。
- 模板代码执行防护已经通过安全测试。
- Token 预算已经接入真实模型 Tokenizer。
- 历史 Prompt 数据已经迁移。

待后续确认：

| 编号 | 待确认事项 | 影响范围 |
|---|---|---|
| DB004-OPEN-001 | 首版模板 Schema 的正式规范 | Java / Python |
| DB004-OPEN-002 | JSON Schema Validator 版本 | 变量校验 |
| DB004-OPEN-003 | 占位符是否支持嵌套路径 | Renderer |
| DB004-OPEN-004 | Prompt 最大长度与消息数量限制 | 数据库 / API |
| DB004-OPEN-005 | Renderer Version 兼容策略 | Manifest |
| DB004-OPEN-006 | Prompt 调试结果保留策略 | DB-009 / DB-012 |
| DB004-OPEN-007 | Validation Receipt 签名与有效期 | 发布流程 |
| DB004-OPEN-008 | Prompt 撤销后的在途 Run 处理规则 | 动态授权 |

上述事项尚未形成正式冻结决策。

---

# 22. 最终设计结论

DB-004 建立平台统一 Prompt 模板与版本管理体系。

核心数据链路：

```text
Tenant
  |
  v
Prompt
  |
  v
Prompt Version
  |
  +------ Template Messages
  |
  +------ Variables Schema
  |
  +------ Definition Hash
  |
  v
Python Validate
  |
  v
Java Publish
  |
  v
Agent / Workflow Version
  |
  v
Execution Manifest
  |
  v
Python Prompt Engine
  |
  +------ Variable Validation
  |
  +------ Template Rendering
  |
  +------ Token Budget
  |
  v
Model Gateway
```

最终职责边界：

- Java 是 Prompt 配置和版本的唯一管理者。
- Python 是 Prompt 渲染的执行者。
- Prompt Version 发布后不可修改。
- Agent 和 Workflow 必须引用明确 Prompt Version。
- Run 使用原始 Manifest，不自动切换最新 Prompt。
- Prompt 不授予用户、Agent 或 Tool 权限。
- Prompt 渲染不能绕过 RAG ACL。
- Prompt 模板不能执行任意代码。
- Prompt 调试必须受权限、脱敏和审计控制。
- 两个后端数据库继续保持独立。

**DB-004 完成后，按照既定 12 份数据库设计文档顺序，下一份进入 DB-005《知识库与文档元数据数据库设计》。**