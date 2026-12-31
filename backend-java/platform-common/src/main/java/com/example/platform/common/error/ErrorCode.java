package com.example.platform.common.error;

/**
 * 错误码常量（Java 侧引用视图）。
 *
 * <p>契约常量真源：仓库根 contracts/errors/error-catalog.yaml。
 * 本类只收录 Java 侧当前用到的码；新增码必须先改 error-catalog.yaml 并通过
 * scripts/contracts/validate_contracts.py 校验，不得在代码中自造未注册的码。
 */
public final class ErrorCode {

    /** 未认证（401）。 */
    public static final String UNAUTHORIZED = "UNAUTHORIZED";
    /** 无权限（403）。 */
    public static final String ACCESS_DENIED = "ACCESS_DENIED";
    /** 通用参数/请求非法（400/422）。 */
    public static final String COMMON_INVALID_ARGUMENT = "COMMON_INVALID_ARGUMENT";
    /** Schema 校验失败（422）。 */
    public static final String COMMON_SCHEMA_INVALID = "COMMON_SCHEMA_INVALID";
    /** 资源不存在或不可见（404，含隐藏存在性）。 */
    public static final String COMMON_RESOURCE_NOT_FOUND = "COMMON_RESOURCE_NOT_FOUND";
    /** 状态冲突（409）。 */
    public static final String COMMON_STATE_CONFLICT = "COMMON_STATE_CONFLICT";
    /** 资源版本冲突（409/412，If-Match 不匹配）。 */
    public static final String COMMON_VERSION_MISMATCH = "COMMON_VERSION_MISMATCH";
    /** 幂等键冲突（409）。 */
    public static final String COMMON_IDEMPOTENCY_CONFLICT = "COMMON_IDEMPOTENCY_CONFLICT";
    /** 缺少前置条件（428，如缺少 If-Match）。 */
    public static final String COMMON_PRECONDITION_REQUIRED = "COMMON_PRECONDITION_REQUIRED";
    /** 请求体过大（413）。 */
    public static final String COMMON_REQUEST_TOO_LARGE = "COMMON_REQUEST_TOO_LARGE";
    /** 方法不允许（405）。 */
    public static final String COMMON_METHOD_NOT_ALLOWED = "COMMON_METHOD_NOT_ALLOWED";
    /** 下游不可用（503）。 */
    public static final String UPSTREAM_UNAVAILABLE = "UPSTREAM_UNAVAILABLE";
    /** 下游超时（504）。 */
    public static final String UPSTREAM_TIMEOUT = "UPSTREAM_TIMEOUT";
    /** 未预期的内部异常（500）。见 DEC-API-009 / CONTRACT-015 §5.1。 */
    public static final String INTERNAL_UNEXPECTED_ERROR = "INTERNAL_UNEXPECTED_ERROR";
    /** 访问令牌过期（401）。见 DEC-API-007：与 UNAUTHORIZED 的边界 = 走刷新而非重新登录。 */
    public static final String AUTH_TOKEN_EXPIRED = "AUTH_TOKEN_EXPIRED";
    /** 授权上下文过期（403，authEpoch / authorizationEpoch 已变更）。 */
    public static final String SEC_AUTHORIZATION_STALE = "SEC_AUTHORIZATION_STALE";
    /** 租户标识已存在（409）。 */
    public static final String TENANT_ALREADY_EXISTS = "TENANT_ALREADY_EXISTS";
    /** 租户不存在或不可见（404，隐藏存在性）。 */
    public static final String TENANT_NOT_FOUND = "TENANT_NOT_FOUND";
    /** 租户状态不允许该操作（409）。 */
    public static final String TENANT_STATE_CONFLICT = "TENANT_STATE_CONFLICT";
    /** 请求身份与租户上下文不匹配（403，含伪造 tenantId）。 */
    public static final String TENANT_CONTEXT_MISMATCH = "TENANT_CONTEXT_MISMATCH";
    /** Delegation 无效（403：签名/issuer/audience/绑定校验失败）。 */
    public static final String DELEGATION_INVALID = "DELEGATION_INVALID";
    /** Delegation 已过期（403）。 */
    public static final String DELEGATION_EXPIRED = "DELEGATION_EXPIRED";
    /** 操作超出 Delegation 允许范围（403）。 */
    public static final String DELEGATION_SCOPE_EXCEEDED = "DELEGATION_SCOPE_EXCEEDED";
    /** Delegation 已被撤销（403）。 */
    public static final String SEC_DELEGATION_REVOKED = "SEC_DELEGATION_REVOKED";
    /** 服务身份被拒（403）。 */
    public static final String SERVICE_IDENTITY_REJECTED = "SERVICE_IDENTITY_REJECTED";
    /** Manifest hash 与 Run 绑定不一致（403；CONTRACT-009 §12.3）。 */
    public static final String SEC_MANIFEST_HASH_MISMATCH = "SEC_MANIFEST_HASH_MISMATCH";
    /** 事件/账本中的 runId/taskId 与 Run 绑定不一致（403）。 */
    public static final String SEC_RUN_BINDING_MISMATCH = "SEC_RUN_BINDING_MISMATCH";
    /** 审批不存在（404）。 */
    public static final String APPROVAL_NOT_FOUND = "APPROVAL_NOT_FOUND";
    /** 审批状态不允许该操作（409）。 */
    public static final String APPROVAL_STATE_INVALID = "APPROVAL_STATE_INVALID";
    /** 审批已过期（409）。 */
    public static final String APPROVAL_EXPIRED = "APPROVAL_EXPIRED";
    /** 审批已被消费（409，不同幂等键的二次消费）。 */
    public static final String APPROVAL_ALREADY_CONSUMED = "APPROVAL_ALREADY_CONSUMED";
    /** 审批绑定字段不匹配（409：tenant/run/toolVersion/action/argsHash）。 */
    public static final String APPROVAL_BINDING_MISMATCH = "APPROVAL_BINDING_MISMATCH";
    /** 审批人无对应审批权限（403，含禁止自审批）。 */
    public static final String APPROVAL_NOT_PERMITTED = "APPROVAL_NOT_PERMITTED";
    /** 同一审批人重复决策（409）。 */
    public static final String APPROVAL_DECISION_DUPLICATED = "APPROVAL_DECISION_DUPLICATED";
    /** 运行/租户预算超限（429；PRD-16 FR-16-008 预留失败不得继续启动）。 */
    public static final String RUN_BUDGET_EXCEEDED = "RUN_BUDGET_EXCEEDED";

    // ------------------------------------------------- 知识库与文档（M4.1；DB-005）
    /** 知识库不存在或不可见（404）。 */
    public static final String KB_NOT_FOUND = "KB_NOT_FOUND";
    /** 同租户知识库 code 重复（409；DB-005 AC-001/AC-002）。 */
    public static final String KB_CODE_CONFLICT = "KB_CODE_CONFLICT";
    /** 知识库状态不允许该操作（409；DISABLED/DELETING 不接受文档或激活）。 */
    public static final String KB_STATE_CONFLICT = "KB_STATE_CONFLICT";
    /** 激活指针 CAS 失败（412；DB-005 §10.5）。 */
    public static final String KB_GENERATION_REVISION_MISMATCH = "KB_GENERATION_REVISION_MISMATCH";
    /** 文档不存在或不可见（404）。 */
    public static final String KB_DOCUMENT_NOT_FOUND = "KB_DOCUMENT_NOT_FOUND";
    /** 文档版本不存在或不可见（404）。 */
    public static final String KB_DOCUMENT_VERSION_NOT_FOUND = "KB_DOCUMENT_VERSION_NOT_FOUND";
    /** 文件摘要/大小/MIME/文件名非法（422；PRD-04 §6.1）。 */
    public static final String KB_DOCUMENT_FILE_INVALID = "KB_DOCUMENT_FILE_INVALID";
    /** 文档/版本状态不允许该操作（409）。 */
    public static final String KB_DOCUMENT_STATE_CONFLICT = "KB_DOCUMENT_STATE_CONFLICT";
    /** 安全扫描未通过（422；fail-closed）。 */
    public static final String KB_DOCUMENT_SCAN_FAILED = "KB_DOCUMENT_SCAN_FAILED";
    /** 文件解析失败（422）。 */
    public static final String KB_DOCUMENT_PARSE_FAILED = "KB_DOCUMENT_PARSE_FAILED";
    /** 扫描版 PDF 需 OCR（422；P0 不支持）。 */
    public static final String KB_DOCUMENT_OCR_REQUIRED = "KB_DOCUMENT_OCR_REQUIRED";
    /** Generation 非 READY 禁止激活（409）。 */
    public static final String KB_GENERATION_NOT_READY = "KB_GENERATION_NOT_READY";
    /** 激活命令 epoch 过旧（409）。 */
    public static final String KB_GENERATION_EPOCH_STALE = "KB_GENERATION_EPOCH_STALE";
    /** 相同 commandId 不同 payloadHash（409）。 */
    public static final String KB_DELETE_COMMAND_CONFLICT = "KB_DELETE_COMMAND_CONFLICT";
    /** 向量维度与 profile 不一致（422）。 */
    public static final String KB_EMBEDDING_DIMENSION_MISMATCH = "KB_EMBEDDING_DIMENSION_MISMATCH";
    /** 检索记录不存在（404）。 */
    public static final String KB_RETRIEVAL_NOT_FOUND = "KB_RETRIEVAL_NOT_FOUND";
    /** 检索查询非法（422）。 */
    public static final String KB_RETRIEVAL_QUERY_INVALID = "KB_RETRIEVAL_QUERY_INVALID";
    /** Metadata Filter 非法（422）。 */
    public static final String KB_RETRIEVAL_FILTER_INVALID = "KB_RETRIEVAL_FILTER_INVALID";
    /** 检索代次不可用（409）。 */
    public static final String KB_RETRIEVAL_GENERATION_UNAVAILABLE =
            "KB_RETRIEVAL_GENERATION_UNAVAILABLE";
    /** 空授权集合（403）。 */
    public static final String KB_RETRIEVAL_EMPTY_AUTHORIZATION =
            "KB_RETRIEVAL_EMPTY_AUTHORIZATION";
    /** Context 超预算（422）。 */
    public static final String KB_RETRIEVAL_CONTEXT_BUDGET_EXCEEDED =
            "KB_RETRIEVAL_CONTEXT_BUDGET_EXCEEDED";
    /** 输出前二次授权复查失败（403）。 */
    public static final String KB_RETRIEVAL_AUTHORIZATION_STALE =
            "KB_RETRIEVAL_AUTHORIZATION_STALE";
    /** 引用未知 Evidence（422）。 */
    public static final String KB_CITATION_INVALID_REFERENCE = "KB_CITATION_INVALID_REFERENCE";

    // ------------------------------------------- Agent / Tool 配置管理（M5.1；DB-006）
    /** Agent 不存在或不可见（404）。 */
    public static final String AGENT_NOT_FOUND = "AGENT_NOT_FOUND";
    /** 同租户 Agent code 重复（409）。 */
    public static final String AGENT_CODE_CONFLICT = "AGENT_CODE_CONFLICT";
    /** Agent 状态不允许该操作（409）。 */
    public static final String AGENT_STATE_CONFLICT = "AGENT_STATE_CONFLICT";
    /** Agent 版本不存在（404）。 */
    public static final String AGENT_VERSION_NOT_FOUND = "AGENT_VERSION_NOT_FOUND";
    /** Agent 版本定义非法（422）。 */
    public static final String AGENT_DEFINITION_INVALID = "AGENT_DEFINITION_INVALID";
    /** Agent 工具绑定非法（422）。 */
    public static final String AGENT_TOOL_BINDING_INVALID = "AGENT_TOOL_BINDING_INVALID";
    /** Tool 不存在或不可见（404）。 */
    public static final String AGENT_TOOL_NOT_FOUND = "AGENT_TOOL_NOT_FOUND";
    /** 同租户 Tool code 重复（409）。 */
    public static final String AGENT_TOOL_CODE_CONFLICT = "AGENT_TOOL_CODE_CONFLICT";
    /** Tool 状态不允许该操作（409）。 */
    public static final String AGENT_TOOL_STATE_CONFLICT = "AGENT_TOOL_STATE_CONFLICT";
    /** Tool 版本不存在（404）。 */
    public static final String AGENT_TOOL_VERSION_NOT_FOUND = "AGENT_TOOL_VERSION_NOT_FOUND";
    /** Tool 版本配置非法（422）。 */
    public static final String AGENT_TOOL_CONFIG_INVALID = "AGENT_TOOL_CONFIG_INVALID";

    // ------------------------------------------------------ Workflow 配置（M6.1；CONTRACT-007）
    /** Workflow 不存在或不可见（404）。 */
    public static final String AGENT_WORKFLOW_NOT_FOUND = "AGENT_WORKFLOW_NOT_FOUND";
    /** 同租户 Workflow code 重复（409）。 */
    public static final String AGENT_WORKFLOW_CODE_CONFLICT = "AGENT_WORKFLOW_CODE_CONFLICT";
    /** Workflow 状态不允许该操作（409）。 */
    public static final String AGENT_WORKFLOW_STATE_CONFLICT = "AGENT_WORKFLOW_STATE_CONFLICT";
    /** Workflow 版本不存在（404）。 */
    public static final String AGENT_WORKFLOW_VERSION_NOT_FOUND =
            "AGENT_WORKFLOW_VERSION_NOT_FOUND";
    /** Workflow 定义非法（422）。 */
    public static final String AGENT_WORKFLOW_DEFINITION_INVALID =
            "AGENT_WORKFLOW_DEFINITION_INVALID";
    /** 发布前必须通过 Python 校验（409）。 */
    public static final String AGENT_WORKFLOW_VALIDATION_REQUIRED =
            "AGENT_WORKFLOW_VALIDATION_REQUIRED";
    /** Workflow 校验失败（422）。 */
    public static final String AGENT_WORKFLOW_VALIDATION_FAILED =
            "AGENT_WORKFLOW_VALIDATION_FAILED";

    // --------------------------------------------------- 文件保留与删除（M6.2；DB-012 / CONTRACT-011）
    /** 文件不存在或不可见（404）。 */
    public static final String FILE_NOT_FOUND = "FILE_NOT_FOUND";
    /** 文件状态不允许该操作（409）。 */
    public static final String FILE_STATE_CONFLICT = "FILE_STATE_CONFLICT";
    /** 法律保留或保留期未到，禁止删除（409）。 */
    public static final String FILE_RETENTION_BLOCKED = "FILE_RETENTION_BLOCKED";
    /** DELETING 未收到两侧清理 ACK，不能置 DELETED（409）。 */
    public static final String FILE_DELETION_NOT_ACKNOWLEDGED =
            "FILE_DELETION_NOT_ACKNOWLEDGED";
    /** 同租户存储策略 code 重复（409）。 */
    public static final String FILE_STORAGE_POLICY_CONFLICT = "FILE_STORAGE_POLICY_CONFLICT";

    // ------------------------------------------------- P1 禁入口（M7.1）
    /** Tool 类型尚未交付（P1 禁入口；422）。 */
    public static final String AGENT_TOOL_TYPE_NOT_AVAILABLE = "AGENT_TOOL_TYPE_NOT_AVAILABLE";

    // ------------------------------------------------------ 评测（M7.1；CONTRACT-014）
    /** 评测数据集不存在（404）。 */
    public static final String EVAL_DATASET_NOT_FOUND = "EVAL_DATASET_NOT_FOUND";
    /** 评测数据集版本不存在（404）。 */
    public static final String EVAL_DATASET_VERSION_NOT_FOUND = "EVAL_DATASET_VERSION_NOT_FOUND";
    /** 评测数据集版本未发布（409）。 */
    public static final String EVAL_DATASET_VERSION_NOT_PUBLISHED =
            "EVAL_DATASET_VERSION_NOT_PUBLISHED";
    /** 评测数据集 Schema 不合法（422）。 */
    public static final String EVAL_DATASET_SCHEMA_INVALID = "EVAL_DATASET_SCHEMA_INVALID";
    /** 评测样本无效（422）。 */
    public static final String EVAL_SAMPLE_INVALID = "EVAL_SAMPLE_INVALID";
    /** 被测对象不存在（404）。 */
    public static final String EVAL_TARGET_NOT_FOUND = "EVAL_TARGET_NOT_FOUND";
    /** 评测任务不存在（404）。 */
    public static final String EVAL_JOB_NOT_FOUND = "EVAL_JOB_NOT_FOUND";
    /** 评测任务状态不允许该操作（409）。 */
    public static final String EVAL_JOB_STATE_CONFLICT = "EVAL_JOB_STATE_CONFLICT";

    private ErrorCode() {
    }
}