package com.aieyaan.splynt.common;

import java.util.List;

/** Explicit paging metadata for every bounded API collection. */
public record PageResult<T>(List<T> items, int page, int size, long totalItems, boolean hasMore) {
    public static <T> PageResult<T> of(List<T> items, int page, int size, long totalItems) {
        return new PageResult<>(List.copyOf(items), page, size, totalItems,
                ((long) page + 1) * size < totalItems);
    }
}
