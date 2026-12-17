package com.example.platform.common.page;

import java.util.List;

/**
 * 分页结果容器（契约真源：contracts/openapi/common/schemas/pagination.yaml 的 PaginatedData）。
 *
 * <p>items 即使无数据也必须返回空数组，不得为 null。
 */
public record Paginated<T>(List<T> items, long total, int page, int size) {

    public Paginated {
        items = items == null ? List.of() : List.copyOf(items);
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

    public static <T> Paginated<T> empty(int page, int size) {
        return new Paginated<>(List.of(), 0, page, size);
    }

    public PageMetadata metadata() {
        return new PageMetadata(total, page, size);
    }
}