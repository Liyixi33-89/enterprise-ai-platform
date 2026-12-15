# CONTRACT-011《文件上传、对象存储与文件访问安全契约》

**文档编号**：CONTRACT-011  
**文档名称**：文件上传、对象存储与文件访问安全契约  
**版本**：V1.0-DRAFT  
**所属项目**：Enterprise AI Agent / RAG Platform  
**所属阶段**：07-接口与事件契约  
**文档状态**：设计草案  
**适用范围**：React、Java Platform、Python AI Engine、对象存储、文件解析服务、RAG、Agent、Workflow  
**关联文档**：ARCH-005、ARCH-008、ARCH-009、ARCH-010、ARCH-011、DB-005、DB-009、DB-010、DB-011、DB-012、CONTRACT-001～CONTRACT-010

---

## 1. 文档目的

本契约定义平台文件上传、对象存储、文件读取、文件下载、文件访问授权、文件派生物管理和文件删除的统一接口及安全边界。

平台文件不只是普通附件，还可能成为：

- RAG 知识库的原始文档。
- Agent 执行所需的输入文件。
- Workflow 节点之间传递的数据。
- 模型上下文引用的来源。
- Evaluation 数据集样本。
- Python AI Engine 生成的执行产物。
- 用户下载的报告、导出文件和处理结果。

文件一旦进入 AI 执行链路，就可能被解析、切分、Embedding、检索、引用、缓存或再次生成派生产物。

因此，文件安全不能只依赖对象存储 Bucket 的访问权限。

本契约解决以下问题：

1. 文件身份由哪个服务管理？
2. 文件上传前后如何验证用户权限？
3. 浏览器如何安全上传文件？
4. Python 如何获取文件内容？
5. 文件访问如何与 Tenant、User、Run、ACL 绑定？
6. 如何防止伪造 MIME、恶意文件和解析器攻击？
7. 如何防止对象存储 URL 泄漏？
8. 如何管理原始文件和派生产物？
9. 文件删除如何跨 Java、Python 和对象存储完成？
10. 如何保证删除后不能继续读取旧文件？
11. 如何处理上传中断、重复上传和删除并发？
12. 如何建立文件访问审计和数据生命周期管理？

本契约与 DB-012 配合，定义接口和安全协议，不代替数据库 DDL。

## 2. 核心架构原则

### 2.1 Java 管理文件身份和生命周期

Java Platform 是文件元数据、文件授权和文件生命周期的唯一权威中心。

Java 负责：

- 文件身份。
- Tenant 归属。
- 上传用户和所有者。
- 文件元数据。
- 文件版本。
- 文件 ACL。
- 文件状态。
- 上传会话。
- 存储策略。
- 文件访问授权。
- 下载授权。
- 文件删除请求。
- 删除任务协调。
- 生命周期与保留策略。
- 文件访问审计。

Python 不得自行创建可被 Java 识别为平台正式文件的文件身份。

### 2.2 Python 管理执行侧派生产物

Python AI Engine 负责：

- 文件解析。
- 文档抽取。
- Chunk 生成。
- Embedding 生成。
- 临时处理文件。
- 执行中间产物。
- 运行报告及受控 Artifact。
- 执行产物清理。
- 接收删除命令并返回清理 ACK。

Python 生成的运行产物不得自动成为平台正式文件。

如果产物需要进入用户文件空间，必须通过 Java 受控的 Artifact 注册或文件导入流程。

### 2.3 对象存储不是权限中心

对象存储只负责对象持久化和传输。

对象存储不得决定：

- 用户是否属于某个 Tenant。
- 用户是否有权查看某个文件。
- 文件是否已经删除。
- 文件是否处于隔离状态。
- 文件是否允许被模型读取。
- 文件是否允许被其他 Run 使用。

这些判断必须由 Java 的权威元数据和授权服务完成。

### 2.4 文件访问必须经过授权

任何文件访问都必须有明确的授权依据。

禁止：

- 仅凭 objectKey 读取文件。
- 仅凭 fileId 读取其他 Tenant 的文件。
- 使用永久公开 URL 访问私有文件。
- 将对象存储长期凭证放入浏览器。
- 将对象存储 URL 直接写入 Prompt 或事件。
- Python 使用任意 objectKey 绕过 Java。
- 已删除文件继续通过历史 URL 访问。

### 2.5 原始文件和派生产物分离

必须区分：

| 类型 | 权威管理方 | 示例 |
|---|---|---|
| 平台原始文件 | Java | 用户上传的 PDF |
| 平台文件版本 | Java | document version |
| RAG 派生数据 | Python | Chunk、Embedding |
| 执行临时文件 | Python | 解析临时文件 |
| 执行产物 | Python | Run 报告、模型生成结果 |
| 用户可见正式产物 | Java 注册，Python 提供内容 | 可下载报告 |

文件身份、存储对象身份和执行产物身份不能混为一谈。

## 3. 服务职责边界

### 3.1 React

React 负责：

- 文件选择。
- 上传进度。
- 上传失败提示。
- 文件元数据展示。
- 文件预览入口。
- 下载入口。
- 删除操作入口。
- 上传会话恢复。
- 用户可见的文件状态展示。

React 不得：

- 保存对象存储永久凭证。
- 自行构造 objectKey。
- 直接修改 Tenant 或文件所有者。
- 自行判定文件是否已通过安全扫描。
- 绕过 Java 访问 Python 内部文件接口。
- 把浏览器本地文件路径当成服务端文件路径。

浏览器本地 File 对象只用于上传，不作为平台文件身份。

### 3.2 Java Platform

Java 是文件控制面。

| 能力 | 职责 |
|---|---|
| 文件创建 | 创建平台 fileId |
| 上传会话 | 创建、续传、完成、取消 |
| 元数据 | 保存名称、大小、类型、Hash、版本 |
| 授权 | 检查 Tenant、User、ACL |
| 存储 | 选择存储策略和隔离位置 |
| 下载 | 授权后代理读取或签发短期下载能力 |
| 删除 | 立即撤权并创建清理任务 |
| 生命周期 | 保留、归档、过期、删除 |
| 审计 | 记录上传、读取、下载和删除行为 |

### 3.3 Python AI Engine

Python 是文件执行数据面。

| 能力 | 职责 |
|---|---|
| 文件读取 | 通过受控短期访问能力读取 |
| 文件解析 | 隔离解析和内容抽取 |
| 文档处理 | Chunk、Embedding、Generation |
| 执行产物 | 生成与保存运行产物 |
| 清理 | 清理派生文件和临时文件 |
| 删除 ACK | 返回清理完成事实 |
| 访问控制 | 执行前校验 Delegation 和授权上下文 |

Python 不得直接连接 `platform_db`。

### 3.4 对象存储

对象存储提供：

- 私有 Bucket。
- 对象上传和下载。
- 分段上传。
- 对象版本或等效保护机制。
- 生命周期策略。
- 服务端加密。
- 对象删除。
- 存储完整性检查。

对象存储不承载平台业务 ACL。

## 4. 文件领域对象

### 4.1 Platform File

平台文件逻辑身份。

建议关联 DB-012 中的：

`platform_file`

代表一个平台可管理的文件资源。

核心属性包括：

- fileId。
- tenantId。
- ownerUserId。
- fileName。
- mediaType。
- fileSize。
- status。
- currentVersionId。
- storagePolicyId。
- createdAt。
- updatedAt。

具体字段以 DB-012 最终版本为准。

### 4.2 Platform File Version

文件版本。

对应 DB-012：

`platform_file_version`

每次内容变化必须产生新的版本，不得静默覆盖已被 Run 或文档版本引用的内容。

建议记录：

- fileVersionId。
- fileId。
- versionNumber。
- sha256。
- fileSize。
- detectedMediaType。
- objectKey 引用。
- status。
- createdAt。

版本内容一经发布或被执行引用，应保持不可变。

### 4.3 Storage Object

物理存储对象。

对应 DB-012：

`platform_storage_object`

表示对象存储中的实际对象。

逻辑文件与物理对象分离。

一个文件版本可以引用一个或多个物理对象，例如：

- 原始对象。
- 加密对象。
- 归档副本。
- 受控转换副本。

objectKey 是内部存储标识，不是授权凭证。

### 4.4 Upload Session

上传会话。

对应 DB-012：

`platform_file_upload_session`

负责管理上传过程中的状态、分段信息、过期时间和完成结果。

上传会话不是正式文件内容的授权凭证。

### 4.5 Storage Policy

存储策略。

对应 DB-012：

`platform_storage_policy`

定义：

- 存储提供商。
- Bucket 或存储区域。
- 加密策略。
- 保留策略。
- 上传大小限制。
- 访问方式。
- 生命周期。
- 隔离级别。

具体对象存储厂商尚未冻结，不能在契约中假设已经选定 MinIO、S3 或其他产品。

### 4.6 File Deletion Job

文件删除任务。

对应 DB-012：

`platform_file_deletion_job`

负责协调：

- Java 撤权。
- Python 派生产物清理。
- 对象存储物理删除。
- 删除 ACK。
- 失败重试。
- 最终状态确认。

### 4.7 Engine Artifact

Python 执行产物。

对应 Python 数据库中的：

`engine_artifact`

它是执行侧产物引用，不等同于 `platform_file`。

如果用户需要长期保存、跨 Run 访问或通过平台文件 API 下载，必须由 Java 完成注册和授权管理。

## 5. 文件状态模型

### 5.1 平台文件状态

建议定义：

| 状态 | 说明 |
|---|---|
| UPLOADING | 正在上传 |
| UPLOADED | 上传完成，等待安全处理 |
| SCANNING | 安全扫描中 |
| PROCESSING | 文件解析或转换处理中 |
| READY | 文件可供授权访问 |
| QUARANTINED | 文件被隔离 |
| FAILED | 上传或处理失败 |
| DELETING | 已撤权，正在清理 |
| DELETED | 删除流程完成 |
| EXPIRED | 超过保留期限 |
| ARCHIVED | 已归档，不允许普通在线访问 |

最终状态枚举应与 DB-012、PRD-17 和相关数据库状态定义统一。

### 5.2 状态转换

```mermaid
stateDiagram-v2
    [*] --> UPLOADING
    UPLOADING --> UPLOADED
    UPLOADING --> FAILED
    UPLOADING --> DELETED

    UPLOADED --> SCANNING
    SCANNING --> PROCESSING
    SCANNING --> QUARANTINED
    SCANNING --> FAILED

    PROCESSING --> READY
    PROCESSING --> FAILED
    PROCESSING --> QUARANTINED

    READY --> ARCHIVED
    READY --> DELETING
    ARCHIVED --> DELETING

    QUARANTINED --> DELETING
    FAILED --> DELETING
    EXPIRED --> DELETING
    DELETING --> DELETED
```

### 5.3 状态访问规则

| 状态 | 上传 | 下载 | Python 读取 | RAG 索引 |
|---|---|---|---|---|
| UPLOADING | 允许继续 | 禁止 | 禁止 | 禁止 |
| UPLOADED | 禁止修改当前版本 | 禁止 | 仅安全处理流程 | 禁止 |
| SCANNING | 禁止 | 禁止 | 仅隔离扫描流程 | 禁止 |
| PROCESSING | 禁止 | 按策略限制 | 仅处理任务 | 不得对外检索 |
| READY | 新版本另行上传 | 授权后允许 | 授权后允许 | 满足 KB 条件后允许 |
| QUARANTINED | 禁止 | 禁止普通下载 | 仅安全分析权限 | 禁止 |
| FAILED | 重新创建上传会话 | 按失败策略限制 | 禁止普通执行读取 | 禁止 |
| DELETING | 禁止 | 禁止 | 禁止新读取 | 立即撤权 |
| DELETED | 禁止 | 禁止 | 禁止 | 禁止 |
| EXPIRED | 禁止 | 禁止普通访问 | 禁止普通执行读取 | 禁止 |
| ARCHIVED | 按策略重新归档 | 受控恢复后允许 | 按策略允许 | 默认不参与活动检索 |

**READY 是普通业务访问的必要条件，但不是充分条件。**

读取时仍然必须检查当前用户、Tenant、ACL、资源状态和 Run 授权。

## 6. 文件上传安全契约

### 6.1 上传总体流程

```mermaid
flowchart TD
    A[React 选择文件] --> B[Java 创建上传会话]
    B --> C[Java 检查权限与上传策略]
    C --> D[分配隔离存储位置]
    D --> E[React 上传文件内容]
    E --> F[Java 完成上传确认]
    F --> G[验证大小与完整性]
    G --> H[安全扫描]
    H --> I{扫描结果}
    I -->|通过| J[文件处理]
    I -->|拒绝| K[QUARANTINED]
    J --> L{处理成功}
    L -->|是| M[READY]
    L -->|否| N[FAILED]
```

### 6.2 上传前预检

Java 在创建上传会话前必须验证：

- 用户身份。
- Tenant 状态。
- 用户上传权限。
- 目标资源权限。
- 文件大小限制。
- 文件类型策略。
- 上传频率限制。
- 存储配额。
- 当前存储策略。
- 是否允许该业务用途。

浏览器提交的文件名、扩展名和 MIME 仅作为声明信息，不能作为可信文件类型依据。

### 6.3 文件名处理

必须防止：

- 路径穿越。
- `../` 路径片段。
- 绝对路径。
- Windows 驱动器路径。
- 空字节。
- 控制字符。
- 超长文件名。
- Unicode 混淆。
- 同名覆盖。

文件名只作为展示元数据。

对象存储 Key 必须由服务端生成，不能直接使用用户提供的文件名作为对象 Key。

### 6.4 MIME 与文件类型识别

上传过程中至少保留三种不同信息：

- originalFileName：用户声明的名称。
- declaredMediaType：客户端声明 MIME。
- detectedMediaType：服务端检测结果。

安全策略必须以服务端检测结果为准。

扩展名、HTTP Content-Type、文件 Magic Bytes 和实际内容之间不一致时，应根据文件类型策略拒绝或隔离。

不能因为客户端声明 `application/pdf` 就认定文件是安全 PDF。

### 6.5 文件大小限制

必须同时控制：

- 单文件大小。
- 单次请求大小。
- 分段上传单块大小。
- 分段数量。
- Tenant 总存储量。
- 用户上传频率。
- 解压后大小。
- 文件解析资源消耗。

不能只限制上传文件的压缩前大小。

### 6.6 分段上传

大文件允许采用分段上传。

建议流程：

1. 创建 Upload Session。
2. Java 生成 sessionId。
3. 分配隔离的临时对象位置。
4. 返回受限上传能力。
5. React 上传分段。
6. Java 验证分段清单。
7. Java 执行完成合并。
8. 校验最终对象大小和 Hash。
9. 进入安全扫描。

必须具备：

- 分段编号约束。
- 分段完整性检查。
- 上传会话有效期。
- 重复分段处理。
- 完成操作幂等性。
- 未完成会话清理。
- 上传失败恢复。
- Tenant 和用户绑定。

分段上传完成之前，临时对象不得进入普通文件读取路径。

### 6.7 上传完整性

建议以 SHA-256 作为文件完整性校验基础。

```text
expectedSha256 = SHA-256(originalFileBytes)
actualSha256   = SHA-256(storedObjectBytes)
```

必须验证上传内容与最终存储对象一致。

对象存储提供的 ETag 不应被默认解释为文件 SHA-256，尤其是分段上传场景。

Hash 是完整性标识，不是访问授权凭证。

### 6.8 上传隔离

新上传对象必须进入隔离区域。

在完成必要的：

- 完整性校验。
- 文件类型识别。
- 恶意文件扫描。
- 安全策略检查。
- 必要的内容处理。

之前，不得将文件交给普通 Agent、RAG 或 Workflow 使用。

扫描失败时进入 QUARANTINED 或 FAILED，不得索引。

## 7. 文件安全扫描与解析

### 7.1 安全扫描职责

Java 负责协调文件状态和扫描任务。

Python 或专门的隔离扫描服务负责执行实际内容扫描。

最终扫描状态必须能够被 Java 验证和持久化。

不能仅依赖浏览器端杀毒结果。

### 7.2 解析器隔离

文件解析必须在受限执行环境内运行。

建议具备：

- 独立进程或容器。
- 最小权限用户。
- 只读输入挂载。
- 独立临时目录。
- CPU 限额。
- 内存限额。
- 文件数量限额。
- 最大解析时间。
- 最大递归深度。
- 最大解压比例。
- 网络默认禁用。
- 系统调用和进程权限限制。

解析器不能与平台主服务共享不受限的文件系统权限。

### 7.3 特殊文件风险

必须重点处理：

| 文件类型或行为 | 风险 | 处理要求 |
|---|---|---|
| ZIP | Zip Bomb、路径穿越 | 解压大小、数量、路径限制 |
| PDF | 解析器漏洞、嵌入对象 | 隔离解析、禁用危险外部资源 |
| Office | 宏、嵌入对象 | 禁止执行宏，必要时隔离转换 |
| XML | XXE、实体扩展 | 禁止外部实体和外部 DTD |
| HTML | XSS、脚本执行 | 不作为可信 HTML 直接渲染 |
| SVG | 脚本与外部引用 | 默认下载或安全转换 |
| 图片 | 解码器漏洞、超大尺寸 | 限制像素、尺寸和解码资源 |
| 音视频 | 解码器攻击、资源耗尽 | 限制时长、码率和处理资源 |
| 可执行文件 | 恶意代码 | 默认拒绝或隔离 |
| 加密压缩包 | 无法扫描 | 根据策略拒绝或保持隔离 |

不得将解析出的文档文本、元数据或嵌入指令当作可信系统指令。

文件内容进入 Agent 或 Prompt 时，必须作为不可信数据处理。

### 7.4 解析失败

解析失败不能自动等同于文件安全。

应区分：

- 文件类型不支持。
- 文件格式损坏。
- 安全扫描失败。
- 超出资源限制。
- 解析器异常。
- 文件包含被禁止内容。

失败文件不能因为任务结束就自动进入 READY。

## 8. 对象存储访问契约

### 8.1 私有存储

所有平台私有文件默认使用私有 Bucket 或等效私有存储区域。

禁止将业务文件放在匿名公开读取的 Bucket 中。

存储访问密钥不得进入：

- React。
- Prompt。
- Agent Context。
- Workflow Checkpoint。
- MQ Event。
- 日志。
- 普通 API 响应。

### 8.2 Object Key

对象 Key 必须由服务端生成。

建议逻辑结构：

```text
private/
  {environment}/
    {tenantStorageNamespace}/
      {fileId}/
        {fileVersionId}/
          {opaqueObjectId}
```

以上是逻辑示例，不要求对象存储必须使用该物理目录结构。

安全要求：

- 不包含用户原始文件名。
- 不暴露敏感业务名称。
- 不接受客户端自报 Key。
- 不允许跨 Tenant 复用可写对象路径。
- 文件版本与对象引用保持一致。
- 生产、测试和开发环境隔离。

### 8.3 对象存储凭证

对象存储凭证必须存放在服务端受控秘密管理机制中。

Java 和 Python 使用独立服务身份及最小权限凭证。

凭证应按环境、Bucket、操作类型和服务用途限制权限。

Python 不得获得不必要的全局 Bucket 管理权限。

### 8.4 服务端加密

建议启用对象存储服务端加密。

加密密钥应通过受控 KMS 或等效秘密管理体系维护。

加密密钥、KEK 和对象访问凭证不能与文件内容放在同一个普通元数据记录中。

具体加密算法、密钥托管服务和轮换机制由安全架构决策冻结。

### 8.5 预签名 URL

如果采用预签名 URL，必须遵循：

- 由 Java 完成业务授权后生成。
- 绑定具体对象和具体操作。
- 设置短有效期。
- 限制 HTTP 方法。
- 限制上传对象 Key。
- 限制允许的请求头和内容类型（适用时）。
- 不允许通过 URL 修改其他对象。
- 不作为永久文件引用。
- 不写入长期日志或业务事件。
- URL 失效后必须重新授权。

预签名 URL 本质上是短期 Bearer Capability。

任何获得该 URL 的主体，在有效期内都可能使用它，因此不能把它当作普通文件 ID。

对高敏感文件，可采用 Java 代理传输或更严格的受控访问方式。

### 8.6 重定向与来源校验

文件访问不得因为重定向而泄露授权头或敏感查询参数。

如果服务端使用 HTTP 下载外部文件，必须遵守 CONTRACT-006 的网络出口安全约束：

- HTTPS。
- 域名白名单。
- 全量 DNS/IP 检查。
- 禁止内网和云元数据地址。
- 禁止 DNS 重绑定。
- 重定向逐跳校验或禁用。
- 限制响应体大小。
- 限制下载时间。

## 9. 文件读取与下载授权

### 9.1 读取授权流程

```mermaid
sequenceDiagram
    participant R as React
    participant J as Java Platform
    participant P as Python AI Engine
    participant S as Object Storage

    R->>J: 请求文件内容
    J->>J: 身份、Tenant、ACL、状态检查
    J->>S: 代理读取或受控获取对象
    S-->>J: 文件内容
    J-->>R: 授权后的文件内容

    P->>J: 请求文件读取授权
    J->>J: Delegation、Run、ACL 动态校验
    J-->>P: 短期文件访问能力
    P->>S: 受控读取
    S-->>P: 文件内容
```

上图是逻辑流程。实际对象存储访问可以通过 Java 代理、短期预签名 URL 或受控内部访问代理实现，具体方式由后续决策冻结。

### 9.2 Java Public API 读取

沿用现有 API 基线：

```http
GET /api/v1/documents/{id}
GET /api/v1/documents/{id}/content
GET /api/v1/documents/{id}/chunks
```

文件内容接口必须执行：

- 身份验证。
- Tenant 校验。
- 文件状态检查。
- 用户 ACL 检查。
- 文档与知识库关系检查。
- 删除状态检查。
- 下载或预览权限检查。

普通业务文件也应使用统一文件访问 API，不应通过任意 objectKey 读取。

### 9.3 Python 内部读取

Python 不得直接凭 fileId 访问对象存储。

建议使用 Java 授权后签发的短期 File Access Capability。

授权请求至少关联：

- tenantId。
- userId。
- runId。
- fileId。
- fileVersionId。
- action。
- purpose。
- manifestHash。
- delegationId。
- resourceScope。

授权响应应包含：

- fileId。
- fileVersionId。
- objectRef 或受控读取地址。
- allowedAction。
- expiresAt。
- authorizationVersion 或等效校验信息。
- traceId。

响应不得返回对象存储永久凭证。

### 9.4 读取用途

必须明确文件用途：

- USER_DOWNLOAD。
- USER_PREVIEW。
- DOCUMENT_PARSE。
- RAG_INGESTION。
- AGENT_CONTEXT。
- WORKFLOW_INPUT。
- EVALUATION_INPUT。
- ARTIFACT_EXPORT。

用途不同，允许的资源范围和有效期可能不同。

不能因为某个 Run 获得文件读取权限，就默认允许所有其他 Run 读取同一文件。

### 9.5 文件下载响应

下载必须设置合理的响应头：

- `Content-Type`：采用服务端检测结果或安全转换后的类型。
- `Content-Disposition`：根据风险采用 attachment 或受控 inline。
- `X-Content-Type-Options: nosniff`。
- `Cache-Control: private, no-store`（敏感文件）。
- 合适的文件名编码。
- 必要的安全策略响应头。

不得将 HTML、SVG 等主动内容直接在平台主站同源环境中作为可信页面执行。

### 9.6 预览隔离

对 HTML、SVG 和其他可执行主动内容：

- 默认下载，不直接 inline。
- 如需预览，使用隔离的文件预览来源。
- 禁止访问平台认证 Cookie。
- 配置严格 CSP。
- 禁止脚本执行。
- 禁止任意外部资源加载。
- 禁止通过预览页面访问平台内部 API。

PDF 和 Office 预览也应采用受控转换或隔离查看器。

## 10. 文件与 RAG 的关联

### 10.1 原始文件到知识库

RAG 文档处理链路：

1. Java 创建或确认平台文件身份。
2. Java 创建 Document 与 Document Version 关联。
3. Java 确认文件状态满足处理条件。
4. Java 通过 Outbox 提交处理命令。
5. Python 接收命令。
6. Python 获取受控文件访问能力。
7. Python 解析、切分和生成 Embedding。
8. Python 建立 Generation。
9. Python 返回处理事实。
10. Java 更新业务状态投影并按发布协议激活版本。

### 10.2 文件版本绑定

RAG 处理必须绑定明确的文件版本。

不得：

- 使用 fileId 自动读取“最新内容”替换历史任务输入。
- 在旧 Generation 中混入新版本 Chunk。
- 在 Manifest 中只记录不稳定的文件名。
- 将文件版本变更解释为旧执行输入自动更新。

应使用不可变的 fileVersionId、Document Version 或等效版本引用。

### 10.3 ACL 前置过滤

文件 ACL 必须参与检索权限控制。

沿用安全基线：

ANN 查询必须先按以下条件过滤：

- tenant。
- 有效 Generation。
- 有效 Document Version。
- 当前授权集合。
- 资源 ACL。

不能先检索所有向量，再在结果返回后简单过滤。

输出前还必须复查资源授权。

### 10.4 派生数据

Python 派生数据至少需要保留来源关联：

- sourceFileId。
- sourceFileVersionId。
- sourceDocumentId。
- sourceDocumentVersionId。
- generationId。
- processingVersion。
- sourceHash。

派生数据不能脱离原始文件权限独立授权。

原始文件撤权或删除时，关联派生数据必须进入对应的禁用或清理流程。

## 11. Engine Artifact 契约

### 11.1 产物类型

Python 可能生成：

- 执行报告。
- 文档转换结果。
- 图片处理结果。
- 临时导出文件。
- Evaluation 输出。
- Workflow 中间产物。
- Agent 执行附件。

这些产物首先属于 Python 执行域。

### 11.2 产物访问

每个 Engine Artifact 必须关联：

- tenantId。
- runId 或 executionId。
- artifactId。
- artifactType。
- sourceReference（适用时）。
- createdAt。
- expiresAt。
- contentHash。
- storageReference。

实际字段以 DB-009 最终设计为准。

读取产物必须检查当前 Run、Tenant 和用户权限。

### 11.3 注册为平台文件

如果用户需要长期保留或通过平台文件中心访问产物：

1. Python 生成产物。
2. Python 向 Java 报告产物元数据和内容摘要。
3. Java 检查 Run 和产物归属。
4. Java 检查用户是否有权创建目标文件。
5. Java 创建正式平台文件身份或文件版本。
6. 受控转移或注册对象存储引用。
7. Java 完成授权和生命周期管理。
8. 返回平台 fileId。

不能把 Python 内部 objectKey 直接暴露为公共下载地址。

### 11.4 产物过期

Engine Artifact 必须具有保留策略。

临时文件和中间产物应按 Run、Tenant 和生命周期策略清理。

已经注册为平台正式文件的产物，后续删除必须遵循 Java 权威删除流程。

## 12. 文件删除与跨服务清理

### 12.1 删除原则

文件删除遵循：

**先撤权，再清理，最后确认删除。**

Java 是删除流程的权威协调者。

### 12.2 标准删除流程

```mermaid
sequenceDiagram
    participant R as React
    participant J as Java Platform
    participant O as Outbox
    participant P as Python AI Engine
    participant S as Object Storage

    R->>J: DELETE 文件
    J->>J: 校验权限并标记 DELETING
    J->>J: 立即撤销访问授权
    J->>O: 写入删除命令
    O-->>P: 投递删除命令
    P->>P: 清理 Chunk、Embedding、Artifact、Context 引用
    P-->>J: 删除清理 ACK
    J->>S: 删除原始对象及副本
    S-->>J: 删除确认
    J->>J: 标记 DELETED
    J-->>R: 返回删除任务状态
```

### 12.3 删除立即撤权

Java 将文件标记为 DELETING 后，必须立即阻止新的普通读取。

必须同步影响：

- 用户下载。
- 文件预览。
- Python 新读取授权。
- 新的 RAG 检索。
- 新的 Agent Context 注入。
- 新的 Workflow 文件输入。

不得等待 Python 清理完成后才撤权。

### 12.4 Python 清理责任

Python 收到删除命令后，应清理与文件关联的：

- Chunk。
- Embedding。
- Generation 中对应的文档数据。
- 临时解析文件。
- 派生产物。
- Context 引用。
- 其他可识别的执行缓存。

清理必须幂等。

重复收到同一个删除命令，不得造成异常状态或误删其他资源。

### 12.5 删除 ACK

Python 返回 ACK 时，必须能够说明：

- tenantId。
- fileId 或 documentId。
- fileVersionId。
- deletionJobId 或 commandId。
- 已清理的资源类别。
- 清理结果。
- 完成时间。
- 失败项（如有）。

ACK 必须表示对应清理任务的实际结果，不能只表示“命令已收到”。

### 12.6 对象存储删除

Java 在获得必要的 Python 清理确认后，负责协调原始对象删除。

如果对象存储支持版本控制，删除必须覆盖需要清除的对象版本或按照存储策略执行不可恢复清理。

还应处理：

- 原始对象。
- 复制对象。
- 临时上传对象。
- 分段上传残留。
- 转换副本。
- 归档副本。

### 12.7 删除失败

如果 Python 或对象存储删除失败：

- 文件保持 DELETING。
- 普通访问继续拒绝。
- 删除任务保留失败原因。
- 按幂等策略重试。
- 超过重试阈值进入人工处置或 DEAD。
- 通过对账任务发现漏删对象。

不能因为删除任务失败就恢复文件访问权限。

### 12.8 删除与并发读取

必须防止以下竞态：

1. Python 获得文件访问能力。
2. Java 将文件标记为 DELETING。
3. Python 随后开始读取。

访问能力必须短期有效，并在执行关键操作前复查授权。

对于无法在每个字节读取时实时撤销的短期 URL，应通过极短 TTL、受控代理、对象隔离和任务取消等机制限制风险。

对于高敏感数据，应优先采用可即时撤销的服务端代理读取方式。

### 12.9 最终删除状态

只有在：

- Java 已撤权。
- Python 派生产物清理完成或按明确策略完成风险处置。
- 对象存储清理确认完成。
- 删除任务审计已持久化。

之后，才能将文件最终标记为 DELETED。

法律保留、监管冻结等例外必须有独立策略，不得以普通删除失败代替合法保留流程。

## 13. API 契约

### 13.1 Java Public API

以下是建议的公共 API 清单。

| 方法 | 路径 | 用途 |
|---|---|---|
| POST | `/api/v1/files/upload-sessions` | 创建上传会话 |
| GET | `/api/v1/files/upload-sessions/{sessionId}` | 查询上传进度 |
| POST | `/api/v1/files/upload-sessions/{sessionId}/complete` | 完成上传 |
| POST | `/api/v1/files/upload-sessions/{sessionId}/abort` | 取消上传 |
| GET | `/api/v1/files` | 查询文件列表 |
| GET | `/api/v1/files/{fileId}` | 查询文件元数据 |
| GET | `/api/v1/files/{fileId}/versions` | 查询文件版本 |
| GET | `/api/v1/files/{fileId}/content` | 授权读取文件 |
| GET | `/api/v1/files/{fileId}/download` | 授权下载文件 |
| DELETE | `/api/v1/files/{fileId}` | 删除文件 |
| GET | `/api/v1/files/{fileId}/deletion-status` | 查询删除进度 |

已有文档 API：

```http
GET /api/v1/documents/{id}
/content
/chunks
```

继续用于知识库文档及其受控内容访问。

文件 API 和 Document API 不能产生两套互相矛盾的文件授权体系。

### 13.2 创建上传会话

```http
POST /api/v1/files/upload-sessions
```

请求示例：

```json
{
  "fileName": "architecture.pdf",
  "declaredMediaType": "application/pdf",
  "fileSize": 5242880,
  "sha256": "sha256:...",
  "purpose": "KNOWLEDGE_BASE",
  "targetResource": {
    "type": "knowledge_base",
    "id": "kb_001"
  }
}
```

Java 必须验证用户对目标知识库的上传权限。

响应示例：

```json
{
  "data": {
    "sessionId": "upload_001",
    "fileId": "file_001",
    "status": "UPLOADING",
    "uploadMode": "MULTIPART",
    "expiresAt": "2026-12-15T11:00:00Z",
    "uploadInstructions": {
      "method": "CONTROLLED_UPLOAD",
      "partSize": 8388608
    }
  },
  "traceId": "trace_001"
}
```

实际上传方式可能是 Java 代理、短期预签名 URL 或内部上传网关，最终由存储架构决策冻结。

### 13.3 完成上传

```http
POST /api/v1/files/upload-sessions/{sessionId}/complete
```

请求示例：

```json
{
  "parts": [
    {
      "partNumber": 1,
      "checksum": "sha256:..."
    }
  ],
  "expectedSha256": "sha256:..."
}
```

Java 必须重新校验上传会话、分段状态和最终对象完整性。

不得直接信任客户端报告的上传成功结果。

### 13.4 查询文件

```http
GET /api/v1/files/{fileId}
```

响应示例：

```json
{
  "data": {
    "fileId": "file_001",
    "fileName": "architecture.pdf",
    "mediaType": "application/pdf",
    "fileSize": 5242880,
    "status": "READY",
    "currentVersionId": "file_version_001",
    "createdAt": "2026-12-15T09:00:00Z"
  },
  "traceId": "trace_001"
}
```

不得返回：

- 对象存储 Access Key。
- Secret Key。
- 永久下载 URL。
- 内部 Bucket 管理地址。
- 不必要的物理 objectKey。

### 13.5 下载文件

```http
GET /api/v1/files/{fileId}/download
```

下载必须由 Java 授权。

可以由 Java 代理文件流，也可以在授权后返回短期下载地址。

如果返回短期下载地址，响应必须明确其有效期和用途，并设置敏感响应不缓存策略。

### 13.6 删除文件

```http
DELETE /api/v1/files/{fileId}
```

请求头：

```http
Idempotency-Key: <unique-key>
```

响应示例：

```http
HTTP/1.1 202 Accepted
```

```json
{
  "data": {
    "fileId": "file_001",
    "deletionJobId": "delete_001",
    "status": "DELETING"
  },
  "traceId": "trace_001"
}
```

删除接口采用异步任务模式。

返回 202 代表删除任务已受理并完成撤权，不代表物理删除已经完成。

### 13.7 Python 内部 API

建议 Java → Python：

| 方法 | 路径 | 用途 |
|---|---|---|
| POST | `/internal/v1/files/process` | 提交文件处理任务 |
| POST | `/internal/v1/files/delete` | 清理文件派生数据 |
| POST | `/internal/v1/artifacts/register` | 申请将执行产物注册为平台文件 |
| GET | `/internal/v1/artifacts/{artifactId}` | 查询执行产物 |
| POST | `/internal/v1/files/access-check` | 申请或检查文件访问授权 |

建议 Python → Java：

| 方法 | 路径 | 用途 |
|---|---|---|
| POST | `/internal/v1/files/access-capabilities` | 申请短期文件访问能力 |
| POST | `/internal/v1/files/deletion-ack` | 提交清理完成 ACK |
| POST | `/internal/v1/artifacts/registration-result` | 提交产物注册结果 |

具体路径最终应与 API-010、API-011、API-012 统一，不能在不同文档中形成重复但语义不同的接口。

## 14. 内部文件访问能力契约

### 14.1 申请访问能力

Python 需要读取文件时，应向 Java 申请访问能力。

建议请求：

```json
{
  "tenantId": "tenant_001",
  "userId": "user_001",
  "runId": "run_001",
  "fileId": "file_001",
  "fileVersionId": "file_version_001",
  "action": "READ",
  "purpose": "DOCUMENT_PARSE",
  "manifestHash": "sha256:...",
  "delegationId": "delegation_001"
}
```

Java 必须检查：

- Service Identity。
- Delegation 签名与 audience。
- Tenant 和 User 绑定。
- Run 绑定。
- Manifest Hash。
- 文件状态。
- 文件版本。
- 资源 ACL。
- 当前用户授权。
- 目标用途。
- 当前授权 Epoch 或等效机制。

### 14.2 授权响应

建议响应：

```json
{
  "data": {
    "capabilityId": "file_cap_001",
    "fileId": "file_001",
    "fileVersionId": "file_version_001",
    "action": "READ",
    "purpose": "DOCUMENT_PARSE",
    "expiresAt": "2026-12-15T10:05:00Z",
    "objectAccess": {
      "mode": "CONTROLLED_PROXY",
      "reference": "opaque_reference_001"
    }
  },
  "traceId": "trace_001"
}
```

该示例使用受控引用。

如果最终选择预签名 URL，必须遵循第 8.5 节要求，且不得将 URL 写入 Manifest、Outbox 或长期执行记录。

### 14.3 Capability 限制

File Access Capability 必须：

- 绑定具体文件和版本。
- 绑定 Tenant。
- 绑定用途。
- 绑定 Run（适用时）。
- 绑定允许动作。
- 设置短有效期。
- 不能扩展为任意文件读取。
- 不能通过修改请求参数扩大范围。
- 支持撤权和失效检查。

Capability 不是永久访问令牌，也不能替代 Delegation。

### 14.4 访问审计

Java 应记录能力申请和授权结果。

Python 应记录实际读取的文件版本及关联 Execution。

审计至少关联：

- fileId。
- fileVersionId。
- tenantId。
- userId。
- runId。
- executionId。
- purpose。
- action。
- capabilityId。
- traceId。
- result。
- occurredAt。

不记录完整文件正文或访问凭证。

## 15. 事件契约

### 15.1 FileUploaded

表示上传对象已经完成基础完整性验证，尚不代表可以被普通业务读取。

```json
{
  "schemaVersion": "1.0",
  "eventId": "evt_file_001",
  "producer": "java-platform",
  "type": "FileUploaded",
  "tenantId": "tenant_001",
  "occurredAt": "2026-12-15T09:10:00Z",
  "payload": {
    "fileId": "file_001",
    "fileVersionId": "file_version_001",
    "uploadSessionId": "upload_001",
    "fileSize": 5242880,
    "sha256": "sha256:..."
  }
}
```

### 15.2 FileReady

表示文件完成必要的安全处理，达到普通业务访问条件。

```json
{
  "schemaVersion": "1.0",
  "eventId": "evt_file_002",
  "producer": "java-platform",
  "type": "FileReady",
  "tenantId": "tenant_001",
  "occurredAt": "2026-12-15T09:20:00Z",
  "payload": {
    "fileId": "file_001",
    "fileVersionId": "file_version_001",
    "status": "READY",
    "detectedMediaType": "application/pdf"
  }
}
```

### 15.3 FileDeletionRequested

```json
{
  "schemaVersion": "1.0",
  "eventId": "evt_file_003",
  "producer": "java-platform",
  "type": "FileDeletionRequested",
  "tenantId": "tenant_001",
  "occurredAt": "2026-12-15T10:00:00Z",
  "payload": {
    "fileId": "file_001",
    "deletionJobId": "delete_001",
    "deletionScope": "ALL_DERIVATIVES"
  }
}
```

### 15.4 FileDeletionAcknowledged

```json
{
  "schemaVersion": "1.0",
  "eventId": "evt_file_004",
  "producer": "python-ai-engine",
  "type": "FileDeletionAcknowledged",
  "tenantId": "tenant_001",
  "occurredAt": "2026-12-15T10:05:00Z",
  "payload": {
    "fileId": "file_001",
    "deletionJobId": "delete_001",
    "status": "SUCCEEDED",
    "cleanedResourceTypes": [
      "CHUNK",
      "EMBEDDING",
      "ARTIFACT",
      "CONTEXT_REFERENCE"
    ]
  }
}
```

### 15.5 FileDeleted

表示 Java 已完成最终删除确认。

```json
{
  "schemaVersion": "1.0",
  "eventId": "evt_file_005",
  "producer": "java-platform",
  "type": "FileDeleted",
  "tenantId": "tenant_001",
  "occurredAt": "2026-12-15T10:06:00Z",
  "payload": {
    "fileId": "file_001",
    "deletionJobId": "delete_001",
    "status": "DELETED"
  }
}
```

### 15.6 事件安全要求

事件不得携带：

- 对象存储密钥。
- 永久下载 URL。
- 永久访问 Token。
- 完整文件正文。
- 不必要的个人信息。
- 可直接访问其他 Tenant 的对象引用。

事件采用 DB-011 Outbox/Inbox。

重复事件必须幂等处理。

事件投递成功不代表消费者已经完成实际文件清理。

## 16. 幂等、并发与故障恢复

### 16.1 上传会话幂等

相同幂等键和相同规范化请求应返回原有会话结果。

相同幂等键对应不同请求内容时返回 409。

不能通过重复创建上传会话覆盖其他用户的文件对象。

### 16.2 完成上传幂等

相同 Upload Session 的完成请求重复到达时：

- 已完成则返回原始完成结果。
- 正在处理则返回当前状态。
- 内容不一致则拒绝。
- 已取消或过期则拒绝。

### 16.3 上传与删除竞态

必须处理：

- 上传尚未完成时用户删除。
- 文件扫描时用户删除。
- 上传完成和删除命令并发。
- 文件版本创建和删除并发。

删除成功进入 DELETING 后，任何后续上传完成回调都不能将文件重新设置为 READY。

### 16.4 读取与删除竞态

文件进入 DELETING 后：

- 拒绝新的访问能力申请。
- 使可撤销的已有访问能力失效。
- 阻止新的 RAG 任务。
- 取消或隔离相关执行任务。
- 处理已在执行中的读取。
- 通过审计记录确认残余读取行为。

### 16.5 对象存储不可用

对象存储不可用时：

- 上传不得报告成功。
- 下载返回依赖不可用。
- 删除任务保持未完成。
- 不得提前标记 DELETED。
- 恢复后通过任务和对账机制继续处理。

### 16.6 Python 不可用

Python 不可用时：

- Java 立即撤权。
- 删除任务保持 DELETING。
- Outbox 持久化待处理命令。
- Python 恢复后继续清理。
- 不得因 Python 暂时不可用而恢复文件访问。

### 16.7 上传孤儿对象

必须定期清理：

- 过期 Upload Session。
- 未完成分段。
- 没有正式 File Version 引用的对象。
- 失败处理产生的临时对象。
- 不再被任何合法资源引用的中间产物。

清理任务必须先核对引用关系，不能仅凭对象年龄删除仍被合法业务引用的对象。

## 17. 错误码契约

建议使用 FILE 命名空间。

| 错误码 | HTTP | 说明 |
|---|---:|---|
| FILE_NOT_FOUND | 404 | 文件不存在或不可见 |
| FILE_ACCESS_DENIED | 403 | 无文件访问权限 |
| FILE_NOT_READY | 409 | 文件尚不可访问 |
| FILE_QUARANTINED | 409 | 文件处于隔离状态 |
| FILE_DELETING | 409 | 文件正在删除 |
| FILE_DELETED | 410 | 文件已经删除 |
| FILE_VERSION_NOT_FOUND | 404 | 文件版本不存在 |
| FILE_VERSION_MISMATCH | 409 | 文件版本不匹配 |
| FILE_UPLOAD_SESSION_EXPIRED | 410 | 上传会话过期 |
| FILE_UPLOAD_SESSION_INVALID | 409 | 上传会话无效 |
| FILE_UPLOAD_SIZE_EXCEEDED | 413 | 文件大小超限 |
| FILE_UPLOAD_QUOTA_EXCEEDED | 429 | 存储配额超限 |
| FILE_MEDIA_TYPE_UNSUPPORTED | 415 | 文件类型不支持 |
| FILE_MEDIA_TYPE_MISMATCH | 422 | 声明类型与检测类型不匹配 |
| FILE_INTEGRITY_CHECK_FAILED | 422 | Hash 或完整性校验失败 |
| FILE_SCAN_FAILED | 422 | 安全扫描失败 |
| FILE_SCAN_UNAVAILABLE | 503 | 安全扫描服务不可用 |
| FILE_PARSE_FAILED | 422 | 文件解析失败 |
| FILE_PARSE_RESOURCE_LIMIT | 422 | 解析资源超限 |
| FILE_UPLOAD_CONFLICT | 409 | 上传状态冲突 |
| FILE_UPLOAD_INCOMPLETE | 409 | 分段上传不完整 |
| FILE_UPLOAD_IDEMPOTENCY_CONFLICT | 409 | 幂等键对应不同请求 |
| FILE_STORAGE_UNAVAILABLE | 503 | 对象存储不可用 |
| FILE_STORAGE_INTEGRITY_FAILED | 500 | 存储对象完整性异常 |
| FILE_CAPABILITY_INVALID | 401 | 文件访问能力无效 |
| FILE_CAPABILITY_EXPIRED | 401 | 文件访问能力过期 |
| FILE_CAPABILITY_SCOPE_DENIED | 403 | 文件访问能力范围不匹配 |
| FILE_DELETION_PENDING | 202 | 删除仍在处理中 |
| FILE_DELETION_FAILED | 503 | 删除任务失败 |
| FILE_DELETION_ACK_INVALID | 409 | 删除 ACK 无效 |
| FILE_ARTIFACT_REGISTRATION_DENIED | 403 | 执行产物注册不允许 |

错误响应遵循 CONTRACT-002。

不得向调用方暴露物理 Bucket、对象存储凭证、内部文件系统路径和其他 Tenant 的文件信息。

## 18. 数据库映射

### 18.1 Java Platform

对应 DB-012：

| 表 | 职责 |
|---|---|
| platform_file | 文件逻辑身份与生命周期 |
| platform_file_version | 不可变文件版本 |
| platform_storage_object | 物理存储对象引用 |
| platform_file_upload_session | 上传会话与分段上传状态 |
| platform_storage_policy | 存储策略 |
| platform_file_deletion_job | 删除任务和清理状态 |

上述表名沿用 DB-012 的既有设计，不代表本契约新增数据库表。

### 18.2 Python AI Engine

对应 DB-012 和 DB-009：

| 数据对象 | 职责 |
|---|---|
| engine_artifact | 执行产物 |
| 文档解析记录 | 解析任务及结果 |
| document_chunk | 文档切分结果 |
| embedding_record | Embedding 数据 |
| Generation 关联 | 文档版本与索引代次关系 |
| 删除命令处理记录 | 删除任务幂等处理 |

具体表结构以对应数据库设计文档为准。

### 18.3 跨库边界

继续遵循：

- Java 只访问 `platform_db`。
- Python 只访问 `ai_engine_db`。
- 不允许跨库 JOIN。
- 不允许跨库外键。
- 不允许 Python 直接查询 Java 文件表。
- 不允许 Java 直接修改 Python 派生数据表。

跨服务通过 API、Outbox、Inbox 和删除 ACK 交换事实。

## 19. 安全审计与数据生命周期

### 19.1 审计事件

以下行为应记录审计：

- 文件上传会话创建。
- 文件上传完成。
- 文件安全扫描结果。
- 文件隔离。
- 文件状态变化。
- 文件预览。
- 文件下载。
- Python 文件访问能力申请。
- 文件访问拒绝。
- 文件删除。
- 派生产物清理。
- 对象存储删除。
- 文件归档。
- 文件恢复。
- 生命周期自动清理。

### 19.2 日志字段

建议记录：

- tenantId。
- fileId。
- fileVersionId。
- userId。
- runId。
- executionId。
- action。
- purpose。
- status。
- fileSize。
- contentHash。
- traceId。
- occurredAt。

不记录：

- 完整文件正文。
- 对象存储密钥。
- 永久访问凭证。
- 完整预签名 URL。
- 不必要的敏感文件内容。

### 19.3 数据保留

文件生命周期必须受平台保留策略管理。

至少区分：

- 用户正式文件。
- 知识库原始文档。
- 临时上传对象。
- 解析中间产物。
- RAG 派生数据。
- Run 执行产物。
- 审计与删除证明。

保留期限应支持 Tenant 策略、法规要求和业务用途。

不能把临时对象保留时间直接套用到正式业务文件。

### 19.4 删除证明

对于需要证明删除完成的业务场景，应保存：

- 删除请求。
- 删除任务 ID。
- 撤权时间。
- Python 清理 ACK。
- 对象存储删除结果。
- 最终删除状态。
- 异常与人工处置记录。

删除证明不得包含已经删除的文件正文。

## 20. 建议机器可读契约产物

本文件是设计说明，以下文件尚未创建。

建议目录：

```text
contracts/
├── files/
│   ├── README.md
│   ├── file.schema.json
│   ├── file-version.schema.json
│   ├── storage-object.schema.json
│   ├── upload-session.schema.json
│   ├── upload-complete-request.schema.json
│   ├── upload-complete-response.schema.json
│   ├── file-download-response.schema.json
│   ├── file-access-capability.schema.json
│   ├── file-access-request.schema.json
│   ├── file-deletion-request.schema.json
│   ├── file-deletion-status.schema.json
│   └── file-deletion-ack.schema.json
│
├── artifacts/
│   ├── engine-artifact.schema.json
│   └── artifact-registration.schema.json
│
├── events/
│   ├── file-uploaded.schema.json
│   ├── file-ready.schema.json
│   ├── file-deletion-requested.schema.json
│   ├── file-deletion-acknowledged.schema.json
│   └── file-deleted.schema.json
│
└── security/
    ├── file-access-capability.schema.json
    └── storage-access-policy.schema.json
```

### 20.1 Schema 统一要求

所有 Schema 必须遵循：

- CONTRACT-001 的目录映射。
- CONTRACT-002 的公共基础 Schema。
- 统一 `$schema`。
- 统一 `$id`。
- 公共错误响应引用。
- 统一 ID 和 UTC 时间规则。
- 明确必填字段。
- 明确枚举和版本兼容策略。

文件 Hash、大小、MIME 和状态字段不能在多个 Schema 中各自定义不同语义。

## 21. 测试与验收标准

### 21.1 上传测试

- 正常文件上传成功。
- 超大文件被拒绝。
- 不支持的类型被拒绝。
- 伪造 MIME 被识别。
- 文件 Hash 不匹配时失败。
- 分段缺失时不能完成上传。
- 重复完成请求返回原始结果。
- 上传会话过期后不能继续上传。
- 跨 Tenant 上传请求被拒绝。

### 21.2 恶意文件测试

- Zip Bomb 被资源限制阻止。
- Zip 路径穿越被阻止。
- XXE 不得读取本地文件或访问外网。
- SVG 脚本不能在平台主站执行。
- HTML 不能在主站同源执行。
- 恶意宏不能执行。
- 超大图片解码被限制。
- 解析器超时能终止任务。
- 解析进程不能访问不必要的文件系统和网络。

### 21.3 授权测试

- 用户不能访问其他 Tenant 文件。
- 用户不能读取无 ACL 权限文件。
- Python 不能通过裸 fileId 读取文件。
- 伪造 Delegation 被拒绝。
- 过期 Capability 被拒绝。
- 错误 Run 的 Capability 被拒绝。
- 错误 fileVersionId 被拒绝。
- 已撤权文件不能申请新的访问能力。

### 21.4 对象存储测试

- 私有对象不能匿名访问。
- 永久公开 URL 不存在。
- 预签名 URL 到期后失效。
- 预签名 URL 不能用于其他对象。
- 上传能力不能变成下载能力。
- 下载能力不能变成写入能力。
- 不同环境的凭证和 Bucket 隔离。
- 不能通过对象 Key 推测其他 Tenant 文件。

### 21.5 删除测试

- DELETING 后立即撤权。
- Python 重复收到删除命令仍然幂等。
- Python 不可用时文件仍不可读取。
- 对象存储不可用时不能标记 DELETED。
- 删除 ACK 丢失时可安全补报。
- 删除期间上传完成回调不能恢复 READY。
- 归档对象和分段残留能够被清理。
- 删除后历史下载能力不能继续使用。
- 删除失败可以通过对账发现。

### 21.6 RAG 与 Artifact 测试

- RAG 只读取授权文件版本。
- 删除原始文档后派生数据不能继续被检索。
- ACL 在 ANN 查询前生效。
- Engine Artifact 不能跨 Tenant 读取。
- 非正式 Artifact 不能直接出现在平台文件中心。
- Artifact 注册必须通过 Java 授权。

## 22. 待冻结决策

以下事项需要后续 ADR 或正式决策记录确认。

| 决策编号 | 主题 | 待确定内容 |
|---|---|---|
| FIL-DEC-001 | 对象存储提供商 | MinIO、S3 兼容服务或云厂商对象存储 |
| FIL-DEC-002 | 上传传输方式 | Java 代理、预签名 URL、内部上传网关 |
| FIL-DEC-003 | 大文件策略 | 分段大小、并发数、最大文件大小 |
| FIL-DEC-004 | 文件扫描引擎 | 恶意文件扫描产品与部署方式 |
| FIL-DEC-005 | 文件类型策略 | 支持类型和拒绝类型清单 |
| FIL-DEC-006 | 解析隔离 | 独立容器、进程沙箱及资源限额 |
| FIL-DEC-007 | 文件加密 | 服务端加密与客户密钥策略 |
| FIL-DEC-008 | 文件访问方式 | Java 代理、短期 URL 或组合方式 |
| FIL-DEC-009 | Capability TTL | 不同用途的短期访问有效期 |
| FIL-DEC-010 | 即时撤权 | 已签发访问能力的撤销机制 |
| FIL-DEC-011 | 下载预览 | 文件预览隔离域和转换方案 |
| FIL-DEC-012 | 删除确认 | Python ACK 与对象存储删除的最终条件 |
| FIL-DEC-013 | 版本保留 | 文件版本与历史 Run 的保留关系 |
| FIL-DEC-014 | 孤儿对象 | 对账和自动清理策略 |
| FIL-DEC-015 | Artifact 注册 | Python 产物转为正式平台文件的具体协议 |
| FIL-DEC-016 | 生命周期 | 不同文件类型和 Tenant 的保留期限 |
| FIL-DEC-017 | 合规删除 | 监管保留、法律冻结和删除证明机制 |

在这些决策冻结前，不能把建议的存储产品、上传模式、TTL 或扫描实现描述为已确定技术基线。

## 23. 完成标准

本契约正式冻结前，必须满足：

1. Java 与 Python 文件职责边界明确。
2. 平台文件与 Engine Artifact 的边界明确。
3. 文件状态机与 DB-012 一致。
4. 上传会话和分段上传协议明确。
5. MIME、Hash 和文件大小验证规则明确。
6. 恶意文件扫描和解析隔离要求明确。
7. 对象存储私有访问规则明确。
8. 文件访问 Capability 结构明确。
9. 文件下载与预览安全规则明确。
10. 文件版本与 RAG Generation 绑定规则明确。
11. 删除撤权、Python 清理和对象存储删除流程明确。
12. 删除 ACK 和最终删除条件明确。
13. OpenAPI 和 JSON Schema 完成。
14. 文件事件与 DB-011 一致。
15. 文件安全测试覆盖上传、读取、删除和跨 Tenant 攻击。
16. 生命周期策略与 PRD-17、DB-012 一致。
17. 相关 ADR 和安全决策完成。

## 24. 最终架构结论

平台文件采用统一的控制面与数据面分离架构：

- Java Platform 是文件身份、元数据、版本、ACL 和生命周期的唯一权威中心。
- Python AI Engine 负责文件解析、RAG 派生数据和执行产物。
- 对象存储只提供私有数据持久化，不承担业务授权。
- React 只通过 Java Public API 操作平台文件。
- 所有文件读取必须绑定 Tenant、文件版本、用途和授权上下文。
- 对象存储访问必须使用受控服务身份或短期访问能力。
- 新上传文件必须先隔离、校验和扫描，不能直接进入 Agent 或 RAG。
- 文件版本不可被历史 Run 静默替换。
- RAG 必须在 ANN 查询前执行 Tenant、ACL、Generation 和 Document Version 过滤。
- Engine Artifact 不自动成为正式平台文件。
- 文件删除必须先撤权，再清理 Python 派生产物，最后清理对象存储并确认。
- 文件处于 DELETING 时不能因为服务故障、消息延迟或历史访问地址而恢复访问。
- 文件删除、上传和访问均必须支持幂等、审计和故障恢复。

**最终安全原则：文件 ID 代表资源身份，不代表访问权限；对象存储地址代表数据位置，不代表访问授权；只有 Java 当前确认有效的授权上下文，才能决定谁可以在什么用途下读取哪个文件版本。**

---

**文档状态：V1.0-DRAFT**

本文件定义设计契约，不代表 OpenAPI、JSON Schema、对象存储配置、数据库 DDL、Java API 或 Python 文件处理代码已经创建或实现。