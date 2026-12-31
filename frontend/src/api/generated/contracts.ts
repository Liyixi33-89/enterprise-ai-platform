// ⚠️ 生成物，禁止手工修改。
// 真源：contracts/（error-catalog.yaml + contracts/**/*.schema.json）
// 生成：python scripts/contracts/generate_frontend_types.py
// 校验：python scripts/contracts/generate_frontend_types.py --check
/** 错误码常量（真源：contracts/errors/error-catalog.yaml）。 */
export const ERROR_CODES = [
  "UNAUTHORIZED",
  "SERVICE_IDENTITY_REJECTED",
  "DELEGATION_INVALID",
  "DELEGATION_EXPIRED",
  "DELEGATION_SCOPE_EXCEEDED",
  "ACCESS_DENIED",
  "ACCESS_REVOKED",
  "AUTH_TOKEN_EXPIRED",
  "COMMON_INVALID_ARGUMENT",
  "COMMON_RESOURCE_NOT_FOUND",
  "COMMON_VERSION_MISMATCH",
  "COMMON_STATE_CONFLICT",
  "COMMON_IDEMPOTENCY_CONFLICT",
  "COMMON_PRECONDITION_REQUIRED",
  "COMMON_REQUEST_TOO_LARGE",
  "COMMON_METHOD_NOT_ALLOWED",
  "COMMON_SCHEMA_INVALID",
  "AGENT_WORKFLOW_NODE_UNSUPPORTED",
  "APPROVAL_NOT_FOUND",
  "APPROVAL_STATE_INVALID",
  "APPROVAL_EXPIRED",
  "APPROVAL_REVOKED",
  "APPROVAL_ALREADY_CONSUMED",
  "APPROVAL_BINDING_MISMATCH",
  "APPROVAL_NOT_PERMITTED",
  "APPROVAL_DECISION_DUPLICATED",
  "RUN_BUDGET_EXCEEDED",
  "MODEL_PROVIDER_NOT_FOUND",
  "MODEL_PROVIDER_DISABLED",
  "MODEL_NOT_FOUND",
  "MODEL_VERSION_NOT_FOUND",
  "MODEL_VERSION_NOT_PUBLISHED",
  "MODEL_CONFIG_INVALID",
  "MODEL_CAPABILITY_UNSUPPORTED",
  "MODEL_PROVIDER_RATE_LIMITED",
  "MODEL_PROVIDER_TIMEOUT",
  "MODEL_PROVIDER_UNAVAILABLE",
  "MODEL_PROVIDER_AUTH_FAILED",
  "MODEL_SECRET_LEASE_INVALID",
  "MODEL_SECRET_LEASE_EXPIRED",
  "TOOL_RESULT_UNKNOWN",
  "TOOL_SCHEMA_INVALID",
  "INTERNAL_UNEXPECTED_ERROR",
  "UPSTREAM_UNAVAILABLE",
  "UPSTREAM_TIMEOUT",
  "CONFIG_VALIDATION_FAILED",
  "CONFIG_VALIDATION_INDETERMINATE",
  "TENANT_ALREADY_EXISTS",
  "TENANT_NOT_FOUND",
  "TENANT_STATE_CONFLICT",
  "TENANT_CONTEXT_MISMATCH",
  "SEC_DELEGATION_REVOKED",
  "SEC_RUN_BINDING_MISMATCH",
  "SEC_TENANT_BINDING_MISMATCH",
  "SEC_MANIFEST_HASH_MISMATCH",
  "SEC_AUTHORIZATION_STALE",
  "SEC_AUTHORIZATION_UNAVAILABLE",
  "SEC_APPROVAL_REQUIRED",
  "SEC_APPROVAL_INVALID",
  "MEMBER_INVITATION_NOT_FOUND",
  "MEMBER_INVITATION_ALREADY_EXISTS",
  "MEMBER_INVITATION_STATE_CONFLICT",
  "MEMBER_INVITATION_TOKEN_INVALID",
  "PROMPT_NOT_FOUND",
  "PROMPT_VERSION_NOT_FOUND",
  "PROMPT_VERSION_NOT_PUBLISHED",
  "PROMPT_TEMPLATE_INVALID",
  "PROMPT_VARIABLE_MISSING",
  "PROMPT_VARIABLE_UNKNOWN",
  "PROMPT_VARIABLE_INVALID",
  "PROMPT_CONTEXT_BUDGET_EXCEEDED",
  "KB_NOT_FOUND",
  "KB_CODE_CONFLICT",
  "KB_STATE_CONFLICT",
  "KB_GENERATION_REVISION_MISMATCH",
  "KB_DOCUMENT_NOT_FOUND",
  "KB_DOCUMENT_VERSION_NOT_FOUND",
  "KB_DOCUMENT_FILE_INVALID",
  "KB_DOCUMENT_STATE_CONFLICT",
  "KB_DOCUMENT_SCAN_FAILED",
  "KB_DOCUMENT_PARSE_FAILED",
  "KB_DOCUMENT_OCR_REQUIRED",
  "KB_GENERATION_NOT_READY",
  "KB_GENERATION_EPOCH_STALE",
  "KB_DELETE_COMMAND_CONFLICT",
  "KB_EMBEDDING_DIMENSION_MISMATCH",
  "KB_RETRIEVAL_NOT_FOUND",
  "KB_RETRIEVAL_QUERY_INVALID",
  "KB_RETRIEVAL_FILTER_INVALID",
  "KB_RETRIEVAL_GENERATION_UNAVAILABLE",
  "KB_RETRIEVAL_EMPTY_AUTHORIZATION",
  "KB_RETRIEVAL_CONTEXT_BUDGET_EXCEEDED",
  "KB_RETRIEVAL_AUTHORIZATION_STALE",
  "KB_CITATION_INVALID_REFERENCE",
  "AGENT_NOT_FOUND",
  "AGENT_CODE_CONFLICT",
  "AGENT_STATE_CONFLICT",
  "AGENT_VERSION_NOT_FOUND",
  "AGENT_DEFINITION_INVALID",
  "AGENT_TOOL_BINDING_INVALID",
  "AGENT_TOOL_NOT_FOUND",
  "AGENT_TOOL_CODE_CONFLICT",
  "AGENT_TOOL_STATE_CONFLICT",
  "AGENT_TOOL_VERSION_NOT_FOUND",
  "AGENT_TOOL_CONFIG_INVALID",
  "TOOL_EXECUTION_FAILED",
  "TOOL_EXECUTION_IN_PROGRESS",
  "AGENT_WORKFLOW_NOT_FOUND",
  "AGENT_WORKFLOW_CODE_CONFLICT",
  "AGENT_WORKFLOW_STATE_CONFLICT",
  "AGENT_WORKFLOW_VERSION_NOT_FOUND",
  "AGENT_WORKFLOW_DEFINITION_INVALID",
  "AGENT_WORKFLOW_VALIDATION_REQUIRED",
  "AGENT_WORKFLOW_VALIDATION_FAILED",
  "FILE_NOT_FOUND",
  "FILE_STATE_CONFLICT",
  "FILE_RETENTION_BLOCKED",
  "FILE_DELETION_NOT_ACKNOWLEDGED",
  "FILE_STORAGE_POLICY_CONFLICT",
  "AGENT_TOOL_TYPE_NOT_AVAILABLE",
  "EVAL_DATASET_NOT_FOUND",
  "EVAL_DATASET_VERSION_NOT_FOUND",
  "EVAL_DATASET_VERSION_NOT_PUBLISHED",
  "EVAL_DATASET_SCHEMA_INVALID",
  "EVAL_SAMPLE_INVALID",
  "EVAL_TARGET_NOT_FOUND",
  "EVAL_JOB_NOT_FOUND",
  "EVAL_JOB_STATE_CONFLICT",
] as const;

export type ErrorCode = (typeof ERROR_CODES)[number];

export interface ErrorCodeMeta {
  readonly httpStatus: number;
  readonly retryable: boolean;
  readonly message: string;
  readonly module: string;
}

export const ERROR_CODE_META: Readonly<Record<ErrorCode, ErrorCodeMeta>> = {
  "UNAUTHORIZED": { httpStatus: 401, retryable: false, message: "Authentication required.", module: "AUTH" },
  "SERVICE_IDENTITY_REJECTED": { httpStatus: 403, retryable: false, message: "Service identity rejected.", module: "AUTH" },
  "DELEGATION_INVALID": { httpStatus: 403, retryable: false, message: "Delegation invalid.", module: "AUTH" },
  "DELEGATION_EXPIRED": { httpStatus: 403, retryable: false, message: "Delegation expired.", module: "AUTH" },
  "DELEGATION_SCOPE_EXCEEDED": { httpStatus: 403, retryable: false, message: "Operation exceeds delegation scope.", module: "AUTH" },
  "ACCESS_DENIED": { httpStatus: 403, retryable: false, message: "Access denied.", module: "AUTH" },
  "ACCESS_REVOKED": { httpStatus: 403, retryable: false, message: "Access revoked.", module: "AUTH" },
  "AUTH_TOKEN_EXPIRED": { httpStatus: 401, retryable: false, message: "Access token expired.", module: "AUTH" },
  "COMMON_INVALID_ARGUMENT": { httpStatus: 400, retryable: false, message: "Request argument is invalid.", module: "COMMON" },
  "COMMON_RESOURCE_NOT_FOUND": { httpStatus: 404, retryable: false, message: "Resource not found.", module: "COMMON" },
  "COMMON_VERSION_MISMATCH": { httpStatus: 412, retryable: false, message: "Resource version does not match.", module: "COMMON" },
  "COMMON_STATE_CONFLICT": { httpStatus: 409, retryable: false, message: "Resource state conflict.", module: "COMMON" },
  "COMMON_IDEMPOTENCY_CONFLICT": { httpStatus: 409, retryable: false, message: "Idempotency key conflict.", module: "COMMON" },
  "COMMON_PRECONDITION_REQUIRED": { httpStatus: 428, retryable: false, message: "Precondition required.", module: "COMMON" },
  "COMMON_REQUEST_TOO_LARGE": { httpStatus: 413, retryable: false, message: "Request payload too large.", module: "COMMON" },
  "COMMON_METHOD_NOT_ALLOWED": { httpStatus: 405, retryable: false, message: "Method not allowed.", module: "COMMON" },
  "COMMON_SCHEMA_INVALID": { httpStatus: 422, retryable: false, message: "Request schema validation failed.", module: "COMMON" },
  "AGENT_WORKFLOW_NODE_UNSUPPORTED": { httpStatus: 422, retryable: false, message: "Workflow node type is not supported.", module: "AGENT" },
  "APPROVAL_NOT_FOUND": { httpStatus: 404, retryable: false, message: "Approval not found.", module: "APPROVAL" },
  "APPROVAL_STATE_INVALID": { httpStatus: 409, retryable: false, message: "Approval state does not allow this operation.", module: "APPROVAL" },
  "APPROVAL_EXPIRED": { httpStatus: 409, retryable: false, message: "Approval expired.", module: "APPROVAL" },
  "APPROVAL_REVOKED": { httpStatus: 409, retryable: false, message: "Approval revoked.", module: "APPROVAL" },
  "APPROVAL_ALREADY_CONSUMED": { httpStatus: 409, retryable: false, message: "Approval already consumed.", module: "APPROVAL" },
  "APPROVAL_BINDING_MISMATCH": { httpStatus: 409, retryable: false, message: "Approval binding mismatch.", module: "APPROVAL" },
  "APPROVAL_NOT_PERMITTED": { httpStatus: 403, retryable: false, message: "Operation not permitted for approver.", module: "APPROVAL" },
  "APPROVAL_DECISION_DUPLICATED": { httpStatus: 409, retryable: false, message: "Decision already submitted.", module: "APPROVAL" },
  "RUN_BUDGET_EXCEEDED": { httpStatus: 429, retryable: false, message: "Run budget exceeded.", module: "RUN" },
  "MODEL_PROVIDER_NOT_FOUND": { httpStatus: 404, retryable: false, message: "Model provider not found.", module: "MODEL" },
  "MODEL_PROVIDER_DISABLED": { httpStatus: 409, retryable: false, message: "Model provider is disabled.", module: "MODEL" },
  "MODEL_NOT_FOUND": { httpStatus: 404, retryable: false, message: "Model not found.", module: "MODEL" },
  "MODEL_VERSION_NOT_FOUND": { httpStatus: 404, retryable: false, message: "Model version not found.", module: "MODEL" },
  "MODEL_VERSION_NOT_PUBLISHED": { httpStatus: 409, retryable: false, message: "Model version is not published.", module: "MODEL" },
  "MODEL_CONFIG_INVALID": { httpStatus: 422, retryable: false, message: "Model configuration is invalid.", module: "MODEL" },
  "MODEL_CAPABILITY_UNSUPPORTED": { httpStatus: 422, retryable: false, message: "Model capability is not supported.", module: "MODEL" },
  "MODEL_PROVIDER_RATE_LIMITED": { httpStatus: 429, retryable: true, message: "Model provider rate limited.", module: "MODEL" },
  "MODEL_PROVIDER_TIMEOUT": { httpStatus: 504, retryable: true, message: "Model provider timed out.", module: "MODEL" },
  "MODEL_PROVIDER_UNAVAILABLE": { httpStatus: 503, retryable: true, message: "Model provider is unavailable.", module: "MODEL" },
  "MODEL_PROVIDER_AUTH_FAILED": { httpStatus: 503, retryable: false, message: "Model provider authentication failed.", module: "MODEL" },
  "MODEL_SECRET_LEASE_INVALID": { httpStatus: 403, retryable: false, message: "Secret lease is invalid.", module: "MODEL" },
  "MODEL_SECRET_LEASE_EXPIRED": { httpStatus: 403, retryable: false, message: "Secret lease has expired.", module: "MODEL" },
  "TOOL_RESULT_UNKNOWN": { httpStatus: 202, retryable: false, message: "Tool result unknown, verification required.", module: "RUN" },
  "TOOL_SCHEMA_INVALID": { httpStatus: 422, retryable: false, message: "Tool input or output violates schema.", module: "RUN" },
  "INTERNAL_UNEXPECTED_ERROR": { httpStatus: 500, retryable: false, message: "Unexpected internal error.", module: "INTERNAL" },
  "UPSTREAM_UNAVAILABLE": { httpStatus: 503, retryable: true, message: "Upstream service unavailable.", module: "COMMON" },
  "UPSTREAM_TIMEOUT": { httpStatus: 504, retryable: true, message: "Upstream call timed out.", module: "COMMON" },
  "CONFIG_VALIDATION_FAILED": { httpStatus: 422, retryable: false, message: "Configuration validation failed.", module: "CONFIG" },
  "CONFIG_VALIDATION_INDETERMINATE": { httpStatus: 503, retryable: true, message: "Configuration validation indeterminate.", module: "CONFIG" },
  "TENANT_ALREADY_EXISTS": { httpStatus: 409, retryable: false, message: "Tenant code already exists.", module: "TENANT" },
  "TENANT_NOT_FOUND": { httpStatus: 404, retryable: false, message: "Tenant not found.", module: "TENANT" },
  "TENANT_STATE_CONFLICT": { httpStatus: 409, retryable: false, message: "Tenant state does not allow this operation.", module: "TENANT" },
  "TENANT_CONTEXT_MISMATCH": { httpStatus: 403, retryable: false, message: "Request identity does not match tenant context.", module: "TENANT" },
  "SEC_DELEGATION_REVOKED": { httpStatus: 403, retryable: false, message: "Delegation revoked.", module: "SEC" },
  "SEC_RUN_BINDING_MISMATCH": { httpStatus: 403, retryable: false, message: "Run binding mismatch.", module: "SEC" },
  "SEC_TENANT_BINDING_MISMATCH": { httpStatus: 403, retryable: false, message: "Tenant binding mismatch.", module: "SEC" },
  "SEC_MANIFEST_HASH_MISMATCH": { httpStatus: 403, retryable: false, message: "Manifest hash mismatch.", module: "SEC" },
  "SEC_AUTHORIZATION_STALE": { httpStatus: 403, retryable: false, message: "Authorization context is stale.", module: "SEC" },
  "SEC_AUTHORIZATION_UNAVAILABLE": { httpStatus: 503, retryable: true, message: "Authorization service unavailable.", module: "SEC" },
  "SEC_APPROVAL_REQUIRED": { httpStatus: 403, retryable: false, message: "Approval required.", module: "SEC" },
  "SEC_APPROVAL_INVALID": { httpStatus: 403, retryable: false, message: "Approval ticket invalid.", module: "SEC" },
  "MEMBER_INVITATION_NOT_FOUND": { httpStatus: 404, retryable: false, message: "Member invitation not found.", module: "MEMBER" },
  "MEMBER_INVITATION_ALREADY_EXISTS": { httpStatus: 409, retryable: false, message: "Member invitation already exists.", module: "MEMBER" },
  "MEMBER_INVITATION_STATE_CONFLICT": { httpStatus: 409, retryable: false, message: "Member invitation state does not allow this operation.", module: "MEMBER" },
  "MEMBER_INVITATION_TOKEN_INVALID": { httpStatus: 403, retryable: false, message: "Member invitation token invalid.", module: "MEMBER" },
  "PROMPT_NOT_FOUND": { httpStatus: 404, retryable: false, message: "Prompt not found.", module: "PROMPT" },
  "PROMPT_VERSION_NOT_FOUND": { httpStatus: 404, retryable: false, message: "Prompt version not found.", module: "PROMPT" },
  "PROMPT_VERSION_NOT_PUBLISHED": { httpStatus: 409, retryable: false, message: "Prompt version is not published.", module: "PROMPT" },
  "PROMPT_TEMPLATE_INVALID": { httpStatus: 422, retryable: false, message: "Prompt template is invalid.", module: "PROMPT" },
  "PROMPT_VARIABLE_MISSING": { httpStatus: 422, retryable: false, message: "Prompt variable is missing.", module: "PROMPT" },
  "PROMPT_VARIABLE_UNKNOWN": { httpStatus: 422, retryable: false, message: "Unknown prompt variable.", module: "PROMPT" },
  "PROMPT_VARIABLE_INVALID": { httpStatus: 422, retryable: false, message: "Prompt variable value is invalid.", module: "PROMPT" },
  "PROMPT_CONTEXT_BUDGET_EXCEEDED": { httpStatus: 422, retryable: false, message: "Prompt exceeds context token budget.", module: "PROMPT" },
  "KB_NOT_FOUND": { httpStatus: 404, retryable: false, message: "Knowledge base not found.", module: "KB" },
  "KB_CODE_CONFLICT": { httpStatus: 409, retryable: false, message: "Knowledge base code already exists.", module: "KB" },
  "KB_STATE_CONFLICT": { httpStatus: 409, retryable: false, message: "Knowledge base state does not allow this operation.", module: "KB" },
  "KB_GENERATION_REVISION_MISMATCH": { httpStatus: 412, retryable: false, message: "Knowledge base generation revision does not match.", module: "KB" },
  "KB_DOCUMENT_NOT_FOUND": { httpStatus: 404, retryable: false, message: "Document not found.", module: "KB" },
  "KB_DOCUMENT_VERSION_NOT_FOUND": { httpStatus: 404, retryable: false, message: "Document version not found.", module: "KB" },
  "KB_DOCUMENT_FILE_INVALID": { httpStatus: 422, retryable: false, message: "Document file is invalid.", module: "KB" },
  "KB_DOCUMENT_STATE_CONFLICT": { httpStatus: 409, retryable: false, message: "Document state does not allow this operation.", module: "KB" },
  "KB_DOCUMENT_SCAN_FAILED": { httpStatus: 422, retryable: false, message: "Document security scan failed.", module: "KB" },
  "KB_DOCUMENT_PARSE_FAILED": { httpStatus: 422, retryable: false, message: "Document parsing failed.", module: "KB" },
  "KB_DOCUMENT_OCR_REQUIRED": { httpStatus: 422, retryable: false, message: "Scanned PDF requires OCR (not supported in P0).", module: "KB" },
  "KB_GENERATION_NOT_READY": { httpStatus: 409, retryable: false, message: "Generation is not READY.", module: "KB" },
  "KB_GENERATION_EPOCH_STALE": { httpStatus: 409, retryable: false, message: "Command epoch is stale.", module: "KB" },
  "KB_DELETE_COMMAND_CONFLICT": { httpStatus: 409, retryable: false, message: "Delete command conflicts with previous payload.", module: "KB" },
  "KB_EMBEDDING_DIMENSION_MISMATCH": { httpStatus: 422, retryable: false, message: "Embedding dimension does not match profile.", module: "KB" },
  "KB_RETRIEVAL_NOT_FOUND": { httpStatus: 404, retryable: false, message: "Retrieval record not found.", module: "KB" },
  "KB_RETRIEVAL_QUERY_INVALID": { httpStatus: 422, retryable: false, message: "Retrieval query is invalid.", module: "KB" },
  "KB_RETRIEVAL_FILTER_INVALID": { httpStatus: 422, retryable: false, message: "Retrieval metadata filter is invalid.", module: "KB" },
  "KB_RETRIEVAL_GENERATION_UNAVAILABLE": { httpStatus: 409, retryable: false, message: "Retrieval generation is unavailable.", module: "KB" },
  "KB_RETRIEVAL_EMPTY_AUTHORIZATION": { httpStatus: 403, retryable: false, message: "No authorized documents for retrieval.", module: "KB" },
  "KB_RETRIEVAL_CONTEXT_BUDGET_EXCEEDED": { httpStatus: 422, retryable: false, message: "Context exceeds token budget.", module: "KB" },
  "KB_RETRIEVAL_AUTHORIZATION_STALE": { httpStatus: 403, retryable: false, message: "Authorization changed during retrieval.", module: "KB" },
  "KB_CITATION_INVALID_REFERENCE": { httpStatus: 422, retryable: false, message: "Citation references unknown evidence.", module: "KB" },
  "AGENT_NOT_FOUND": { httpStatus: 404, retryable: false, message: "Agent not found.", module: "AGENT" },
  "AGENT_CODE_CONFLICT": { httpStatus: 409, retryable: false, message: "Agent code already exists.", module: "AGENT" },
  "AGENT_STATE_CONFLICT": { httpStatus: 409, retryable: false, message: "Agent state does not allow this operation.", module: "AGENT" },
  "AGENT_VERSION_NOT_FOUND": { httpStatus: 404, retryable: false, message: "Agent version not found.", module: "AGENT" },
  "AGENT_DEFINITION_INVALID": { httpStatus: 422, retryable: false, message: "Agent definition is invalid.", module: "AGENT" },
  "AGENT_TOOL_BINDING_INVALID": { httpStatus: 422, retryable: false, message: "Agent tool binding is invalid.", module: "AGENT" },
  "AGENT_TOOL_NOT_FOUND": { httpStatus: 404, retryable: false, message: "Tool not found.", module: "AGENT" },
  "AGENT_TOOL_CODE_CONFLICT": { httpStatus: 409, retryable: false, message: "Tool code already exists.", module: "AGENT" },
  "AGENT_TOOL_STATE_CONFLICT": { httpStatus: 409, retryable: false, message: "Tool state does not allow this operation.", module: "AGENT" },
  "AGENT_TOOL_VERSION_NOT_FOUND": { httpStatus: 404, retryable: false, message: "Tool version not found.", module: "AGENT" },
  "AGENT_TOOL_CONFIG_INVALID": { httpStatus: 422, retryable: false, message: "Tool configuration is invalid.", module: "AGENT" },
  "TOOL_EXECUTION_FAILED": { httpStatus: 409, retryable: false, message: "Tool execution already failed for this logical call.", module: "RUN" },
  "TOOL_EXECUTION_IN_PROGRESS": { httpStatus: 409, retryable: false, message: "Tool execution is already in progress.", module: "RUN" },
  "AGENT_WORKFLOW_NOT_FOUND": { httpStatus: 404, retryable: false, message: "Workflow not found.", module: "AGENT" },
  "AGENT_WORKFLOW_CODE_CONFLICT": { httpStatus: 409, retryable: false, message: "Workflow code already exists.", module: "AGENT" },
  "AGENT_WORKFLOW_STATE_CONFLICT": { httpStatus: 409, retryable: false, message: "Workflow state does not allow this operation.", module: "AGENT" },
  "AGENT_WORKFLOW_VERSION_NOT_FOUND": { httpStatus: 404, retryable: false, message: "Workflow version not found.", module: "AGENT" },
  "AGENT_WORKFLOW_DEFINITION_INVALID": { httpStatus: 422, retryable: false, message: "Workflow definition is invalid.", module: "AGENT" },
  "AGENT_WORKFLOW_VALIDATION_REQUIRED": { httpStatus: 409, retryable: false, message: "Workflow version must pass Python validation before publish.", module: "AGENT" },
  "AGENT_WORKFLOW_VALIDATION_FAILED": { httpStatus: 422, retryable: false, message: "Workflow validation failed.", module: "AGENT" },
  "FILE_NOT_FOUND": { httpStatus: 404, retryable: false, message: "File not found.", module: "FILE" },
  "FILE_STATE_CONFLICT": { httpStatus: 409, retryable: false, message: "File state does not allow this operation.", module: "FILE" },
  "FILE_RETENTION_BLOCKED": { httpStatus: 409, retryable: false, message: "File is under legal hold or retention period.", module: "FILE" },
  "FILE_DELETION_NOT_ACKNOWLEDGED": { httpStatus: 409, retryable: false, message: "File deletion requires engine and storage cleanup ACK.", module: "FILE" },
  "FILE_STORAGE_POLICY_CONFLICT": { httpStatus: 409, retryable: false, message: "Storage policy code already exists.", module: "FILE" },
  "AGENT_TOOL_TYPE_NOT_AVAILABLE": { httpStatus: 422, retryable: false, message: "Tool type is not available yet.", module: "AGENT" },
  "EVAL_DATASET_NOT_FOUND": { httpStatus: 404, retryable: false, message: "Evaluation dataset not found.", module: "EVAL" },
  "EVAL_DATASET_VERSION_NOT_FOUND": { httpStatus: 404, retryable: false, message: "Evaluation dataset version not found.", module: "EVAL" },
  "EVAL_DATASET_VERSION_NOT_PUBLISHED": { httpStatus: 409, retryable: false, message: "Evaluation dataset version is not published.", module: "EVAL" },
  "EVAL_DATASET_SCHEMA_INVALID": { httpStatus: 422, retryable: false, message: "Evaluation dataset schema is invalid.", module: "EVAL" },
  "EVAL_SAMPLE_INVALID": { httpStatus: 422, retryable: false, message: "Evaluation sample is invalid.", module: "EVAL" },
  "EVAL_TARGET_NOT_FOUND": { httpStatus: 404, retryable: false, message: "Evaluation target not found.", module: "EVAL" },
  "EVAL_JOB_NOT_FOUND": { httpStatus: 404, retryable: false, message: "Evaluation job not found.", module: "EVAL" },
  "EVAL_JOB_STATE_CONFLICT": { httpStatus: 409, retryable: false, message: "Evaluation job state does not allow this transition.", module: "EVAL" },
};

/** RunState 状态枚举（真源：contracts/state/run-state.schema.json）。 */
export const RUN_STATUS = [
  "ACCEPTED",
  "QUEUED",
  "RUNNING",
  "WAITING",
  "SUCCEEDED",
  "FAILED",
  "CANCEL_REQUESTED",
  "CANCELED",
  "TIMED_OUT",
  "REJECTED",
] as const;

export type RunStatus = (typeof RUN_STATUS)[number];

/** ExecutionState 状态枚举（真源：contracts/state/execution-state.schema.json）。 */
export const EXECUTION_STATUS = [
  "ACCEPTED",
  "QUEUED",
  "RUNNING",
  "WAITING",
  "WAITING_APPROVAL",
  "CANCEL_REQUESTED",
  "SUCCESS",
  "FAILED",
  "CANCELED",
  "UNKNOWN",
  "TIMED_OUT",
] as const;

export type ExecutionStatus = (typeof EXECUTION_STATUS)[number];

/** TaskState 状态枚举（真源：contracts/state/task-state.schema.json）。 */
export const TASK_STATUS = [
  "CREATED",
  "QUEUED",
  "DISPATCHING",
  "ACCEPTED",
  "RUNNING",
  "WAITING",
  "CANCEL_REQUESTED",
  "SUCCEEDED",
  "FAILED",
  "CANCELED",
  "TIMED_OUT",
  "REJECTED",
] as const;

export type TaskStatus = (typeof TASK_STATUS)[number];

/** 真源：contracts/adapters/adapter-execute-request.schema.json */
export interface AdapterExecuteRequest {
  readonly toolExecutionId: string;
  readonly runId: string;
  readonly tenantId: string;
  readonly toolId: string;
  readonly toolVersionId: string;
  readonly connectorId: string;
  readonly connectorVersionId: string;
  readonly action: string;
  readonly arguments: Readonly<Record<string, unknown>>;
  readonly argsHash: string;
  readonly resourceScopeHash?: string | null;
  readonly deadlineAt: string;
  readonly idempotencyKey?: string;
  readonly approvalTicketId?: string | null;
  readonly traceId?: string | null;
}

/** 真源：contracts/adapters/mcp-capability-snapshot.schema.json */
export interface McpToolDescriptor {
  readonly remoteToolName: string;
  readonly description?: string;
  readonly inputSchemaHash: string;
  readonly outputSchemaHash?: string | null;
  readonly schemaStatus: "VALID" | "UNPARSEABLE" | "TOO_LARGE" | "MISSING";
  readonly platformToolId?: string | null;
}
export interface McpCapabilitySnapshot {
  readonly snapshotId: string;
  readonly connectorId: string;
  readonly connectorVersionId: string;
  readonly mcpServerId: string;
  readonly mcpProtocolVersion: string;
  readonly adapterVersion: string;
  readonly transport?: "STDIO" | "STREAMABLE_HTTP";
  readonly tools: readonly McpToolDescriptor[];
  readonly capabilityHash: string;
  readonly discoveredAt: string;
  readonly discoveryStatus: "SUCCESS" | "PARTIAL" | "FAILED";
  readonly discoveryError?: string | null;
}

/** 真源：contracts/errors/error-response.schema.json */
export interface ErrorResponse {
  readonly error: {
    readonly code: string;
    readonly message: string;
    readonly details?: {
      readonly errors?: readonly {
        readonly path: string;
        readonly code: string;
        readonly message: string;
        readonly nodeId?: string;
        readonly edgeId?: string;
      }[];
    };
  };
  readonly traceId: string;
}

/** 真源：contracts/security/approval-ticket.schema.json */
export interface ApprovalTicket {
  readonly approvalId: string;
  readonly tenantId: string;
  readonly userId: string;
  readonly runId: string;
  readonly toolVersionId: string;
  readonly action: string;
  readonly argsHash: string;
  readonly nonce: string;
  readonly expiry: string;
  readonly status: "PENDING" | "APPROVED" | "REJECTED" | "EXPIRED" | "REVOKED" | "CONSUMED" | "CANCELED";
  readonly manifestHash?: string;
}

/** 真源：contracts/security/authorization-check-response.schema.json */
export interface AuthorizationCheckResponse {
  readonly decision: "ALLOW" | "DENY";
  readonly authorizationStatus: "AUTHORIZED" | "DENIED" | "REVOKED" | "EXPIRED" | "STALE";
  readonly evaluatedAt: string;
  readonly authEpoch: number;
  readonly reasonCode: "AUTHORIZATION_VALID" | "AUTHENTICATION_REQUIRED" | "TENANT_MISMATCH" | "ACTION_NOT_REGISTERED" | "ACTION_DISABLED" | "PERMISSION_DENIED" | "RESOURCE_SCOPE_DENIED" | "RESOURCE_ACCESS_REVOKED" | "POLICY_DENIED" | "APPROVAL_REQUIRED" | "APPROVAL_INVALID" | "APPROVAL_EXPIRED" | "APPROVAL_REPLAYED" | "DELEGATION_INVALID" | "DELEGATION_EXPIRED" | "DELEGATION_SCOPE_MISMATCH" | "AUTHORIZATION_UNAVAILABLE";
}

/** 真源：contracts/security/delegation.schema.json */
export interface ResourceScope {
  readonly resourceType: "agent" | "workflow" | "tool" | "knowledge_base" | "document" | "model" | "prompt" | "conversation" | "file" | "business_resource";
  readonly resourceId: string;
  readonly actions: readonly ("agent.execute" | "workflow.execute" | "model.invoke" | "embedding.invoke" | "rerank.invoke" | "rag.retrieve" | "tool.invoke" | "memory.read" | "memory.write" | "document.process" | "evaluation.execute")[];
}
export interface Delegation {
  readonly iss: string;
  readonly aud: string | readonly string[];
  readonly sub: string;
  readonly tenantId: string;
  readonly userId: string;
  readonly runId: string;
  readonly manifestHash: string;
  readonly allowedActions: readonly ("agent.execute" | "workflow.execute" | "model.invoke" | "embedding.invoke" | "rerank.invoke" | "rag.retrieve" | "tool.invoke" | "memory.read" | "memory.write" | "document.process" | "evaluation.execute")[];
  readonly resourceScopes: readonly ResourceScope[];
  readonly authEpoch: number;
  readonly iat: number;
  readonly exp: number;
  readonly jti: string;
  readonly cnf?: Readonly<Record<string, unknown>>;
}

/** 真源：contracts/security/manifest.schema.json */
export type Identifier = string;
export type Sha256 = string;
export type SchemaVersion = string;
export interface Identity {
  readonly tenantId: Identifier;
  readonly runId: Identifier;
  readonly userId: Identifier;
  readonly conversationId?: Identifier | null;
  readonly agentId: Identifier;
}
export interface AgentSnapshot {
  readonly agentId: Identifier;
  readonly agentVersionId: Identifier;
  readonly version: string;
  readonly contentHash: Sha256;
  readonly configSchemaVersion: SchemaVersion;
  readonly publishedAt?: string;
}
export interface WorkflowSnapshot {
  readonly workflowId: Identifier;
  readonly workflowVersionId: Identifier;
  readonly version: string;
  readonly contentHash: Sha256;
  readonly graphSchemaVersion: SchemaVersion;
}
export interface PromptSnapshot {
  readonly promptId: Identifier;
  readonly promptVersionId: Identifier;
  readonly version: string;
  readonly contentHash: Sha256;
  readonly configSchemaVersion?: SchemaVersion;
  readonly resolvedVariablesHash?: unknown;
}
export interface ModelSnapshot {
  readonly modelConfigId: Identifier;
  readonly modelConfigVersionId: Identifier;
  readonly providerConfigId: Identifier;
  readonly providerConfigVersionId: Identifier;
  readonly logicalModelCode: string;
  readonly providerCode: string;
  readonly modelCode: string;
  readonly configSchemaVersion?: SchemaVersion;
  readonly contentHash: Sha256;
  readonly routingPolicyVersionId?: Identifier | null;
  readonly secretReferences?: readonly SecretReference[];
}
export interface SecretReference {
  readonly secretRefId: string;
  readonly purpose: string;
}
export interface ToolSnapshot {
  readonly toolId: Identifier;
  readonly toolVersionId: Identifier;
  readonly toolBindingId: Identifier;
  readonly toolPolicyVersionId?: Identifier | null;
  readonly inputSchemaHash?: Sha256 | null;
  readonly outputSchemaHash?: Sha256 | null;
  readonly configSchemaVersion?: SchemaVersion;
  readonly contentHash: Sha256;
}
export interface KnowledgeSnapshot {
  readonly knowledgeBaseId: Identifier;
  readonly knowledgeBaseVersionId?: Identifier | null;
  readonly generationId: Identifier;
  readonly embeddingConfigVersionId?: Identifier | null;
  readonly retrievalConfigVersionId?: Identifier | null;
  readonly rerankConfigVersionId?: Identifier | null;
  readonly contentHash: Sha256;
}
export interface ExecutionSnapshot {
  readonly timeoutSeconds: number;
  readonly maxSteps: number;
  readonly maxRetries: number;
  readonly maxConcurrentToolCalls?: number;
  readonly memoryConfigVersionId?: Identifier | null;
  readonly contextConfigVersionId?: Identifier | null;
  readonly streamingEnabled?: boolean;
  readonly configSchemaVersion: SchemaVersion;
}
export interface ConfigurationReference {
  readonly resourceType: "AGENT_VERSION" | "WORKFLOW_VERSION" | "PROMPT_VERSION" | "MODEL_CONFIG_VERSION" | "PROVIDER_CONFIG_VERSION" | "MODEL_ROUTING_VERSION" | "TOOL_VERSION" | "TOOL_POLICY_VERSION" | "TOOL_BINDING_VERSION" | "KB_CONFIG_VERSION" | "KNOWLEDGE_GENERATION" | "EMBEDDING_CONFIG_VERSION" | "RETRIEVAL_CONFIG_VERSION" | "RERANK_CONFIG_VERSION" | "CONTEXT_CONFIG_VERSION" | "MEMORY_CONFIG_VERSION";
  readonly resourceId: Identifier;
  readonly versionId: Identifier;
  readonly contentHash: Sha256;
  readonly schemaVersion: SchemaVersion;
}
export interface Integrity {
  readonly canonicalization: "RFC8785";
  readonly canonicalizationVersion: string;
  readonly hashAlgorithm: "SHA-256";
  readonly manifestHash: Sha256;
}
export interface Manifest {
  readonly manifestSchemaVersion: string;
  readonly manifestId: string;
  readonly manifestVersion: number;
  readonly createdAt: string;
  readonly identity: Identity;
  readonly agent: AgentSnapshot;
  readonly workflow?: WorkflowSnapshot;
  readonly prompts: readonly PromptSnapshot[];
  readonly models: readonly ModelSnapshot[];
  readonly tools: readonly ToolSnapshot[];
  readonly knowledge: readonly KnowledgeSnapshot[];
  readonly execution: ExecutionSnapshot;
  readonly configurationReferences: readonly ConfigurationReference[];
  readonly integrity: Integrity;
}

/** 真源：contracts/security/tool-policy.schema.json */
export interface ActionPolicy {
  readonly action: string;
  readonly actionCategory: "READ" | "WRITE" | "DELETE" | "EXTERNAL_SIDE_EFFECT" | "ADMIN";
  readonly riskLevel: "R0" | "R1" | "R2" | "R3";
  readonly approvalRequired?: boolean;
  readonly argumentBindingRequired?: boolean;
}
export interface NetworkPolicy {
  readonly allowedSchemes: readonly "https"[];
  readonly allowedHosts: readonly string[];
  readonly allowedPorts: readonly number[];
  readonly allowPrivateNetworks: boolean;
  readonly allowRedirects: boolean;
  readonly maxResponseBytes: number;
  readonly timeoutSeconds: number;
}
export interface ToolPolicy {
  readonly policyVersionId: string;
  readonly toolId: string;
  readonly toolVersionId: string;
  readonly toolType: "BUILTIN" | "HTTP_API" | "MCP" | "DATABASE" | "FILE" | "CODE_SANDBOX" | "BUSINESS" | "CUSTOM";
  readonly ownerTenantId?: string | null;
  readonly riskLevel: "R0" | "R1" | "R2" | "R3";
  readonly actionPolicies: readonly ActionPolicy[];
  readonly resourceScopeType: "EXACT" | "TENANT" | "ORGANIZATION" | "OWNED" | "FILTERED";
  readonly resourceScopes?: readonly ResourceScope[];
  readonly networkPolicy: NetworkPolicy;
  readonly approvalRequired: boolean;
  readonly secretReferences?: readonly {
    readonly secretRefId: string;
    readonly purpose: string;
  }[];
}

/** 真源：contracts/state/execution-state.schema.json */
export interface ExecutionState {
  readonly executionId: string;
  readonly runId: string;
  readonly tenantId: string;
  readonly status: "ACCEPTED" | "QUEUED" | "RUNNING" | "WAITING" | "WAITING_APPROVAL" | "CANCEL_REQUESTED" | "SUCCESS" | "FAILED" | "CANCELED" | "UNKNOWN" | "TIMED_OUT";
  readonly waitingReason?: "APPROVAL" | "CALLBACK" | "RECONCILIATION" | "RESOURCE" | "OTHER";
  readonly reconciliationRequired?: boolean;
  readonly fencingToken?: number;
  readonly lastEventSequence?: number;
  readonly manifestHash?: string;
  readonly createdAt?: string;
  readonly startedAt?: string | null;
  readonly finishedAt?: string | null;
  readonly errorCode?: string | null;
}

/** 真源：contracts/state/run-state.schema.json */
export interface RunState {
  readonly runId: string;
  readonly tenantId: string;
  readonly userId: string;
  readonly runType: "AGENT" | "WORKFLOW" | "RAG" | "EVALUATION" | "OTHER";
  readonly applicationId?: string | null;
  readonly resourceId?: string;
  readonly resourceVersionId?: string;
  readonly taskId?: string | null;
  readonly manifestId?: string | null;
  readonly manifestHash?: string;
  readonly inputRef?: string | null;
  readonly status: "ACCEPTED" | "QUEUED" | "RUNNING" | "WAITING" | "SUCCEEDED" | "FAILED" | "CANCEL_REQUESTED" | "CANCELED" | "TIMED_OUT" | "REJECTED";
  readonly waitingReason?: "APPROVAL" | "CALLBACK" | "RECONCILIATION" | "RESOURCE" | "OTHER";
  readonly createdAt?: string;
  readonly startedAt?: string | null;
  readonly finishedAt?: string | null;
  readonly resultRef?: string | null;
  readonly errorCode?: string | null;
  readonly rowVersion: number;
}

/** 真源：contracts/state/task-state.schema.json */
export interface TaskState {
  readonly taskId: string;
  readonly tenantId: string;
  readonly taskType: "AI_EXECUTION" | "DOCUMENT_PROCESSING" | "INDEX_BUILD" | "EVALUATION" | "MAINTENANCE";
  readonly runId?: string | null;
  readonly status: "CREATED" | "QUEUED" | "DISPATCHING" | "ACCEPTED" | "RUNNING" | "WAITING" | "CANCEL_REQUESTED" | "SUCCEEDED" | "FAILED" | "CANCELED" | "TIMED_OUT" | "REJECTED";
  readonly waitingReason?: "APPROVAL" | "CALLBACK" | "RECONCILIATION" | "RESOURCE" | "OTHER";
  readonly priority: number;
  readonly queueName?: string | null;
  readonly scheduledAt?: string | null;
  readonly dispatchedAt?: string | null;
  readonly startedAt?: string | null;
  readonly finishedAt?: string | null;
  readonly attemptSummary?: {
    readonly totalAttempts?: number;
    readonly successAttempts?: number;
    readonly failedAttempts?: number;
    readonly unknownAttempts?: number;
    readonly lastAttemptAt?: string | null;
  };
  readonly errorCode?: string | null;
  readonly cancelRequestedAt?: string | null;
  readonly rowVersion: number;
}
