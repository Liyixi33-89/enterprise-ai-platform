package com.example.platform.common.page;

/**
 * 分页元数据（契约真源：contracts/openapi/common/schemas/pagination.yaml）。
 *
 * <p>page 从 1 开始；size 默认 20、最大 100；total 是符合过滤条件的总数。
 */
public record PageMetadata(long total, int page, int size) {

    public PageMetadata {
        if (total < 0) {
            throw new IllegalArgumentException("total must be >= 0");
        }
        if (page < 1) {
            throw new IllegalArgumentException("page must be >= 1");
        }
        if (size < 1 || size > 100) {
            throw new IllegalArgumentException("size must be in [1,100]");
        }
    }
}