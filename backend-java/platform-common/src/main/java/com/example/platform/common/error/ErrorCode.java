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

    private ErrorCode() {
    }
}