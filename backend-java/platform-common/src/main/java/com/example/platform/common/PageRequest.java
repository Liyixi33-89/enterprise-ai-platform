package com.example.platform.common;

/**
 * 分页请求（契约真源：contracts/openapi/common/schemas/pagination.yaml 的 PaginationRequest）。
 *
 * <p>page 从 1 开始；size 默认 20、最大 100。
 */
public record PageRequest(int page, int size) {

    public static final int DEFAULT_PAGE = 1;
    public static final int DEFAULT_SIZE = 20;
    public static final int MAX_SIZE = 100;

    public PageRequest {
        if (page < 1) {
            throw new IllegalArgumentException("page must be >= 1");
        }
        if (size < 1 || size > MAX_SIZE) {
            throw new IllegalArgumentException("size must be in [1,100]");
        }
    }

    public static PageRequest defaults() {
        return new PageRequest(DEFAULT_PAGE, DEFAULT_SIZE);
    }

    public static PageRequest of(Integer page, Integer size) {
        return new PageRequest(
                page == null ? DEFAULT_PAGE : page,
                size == null ? DEFAULT_SIZE : size);
    }
}