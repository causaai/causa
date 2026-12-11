package com.causa.app.core.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;

import java.util.List;

/**
 * Generic paginated result wrapper used across layers and serialized to JSON.
 *
 * @param <T>        the item type
 * @param items      the current page of items
 * @param page       the 1-based page index that was requested
 * @param pageSize   the maximum number of items per page
 * @param total      total number of matching records across all pages
 * @param totalPages total number of pages
 */
public record PageResult<T>(
        List<T> items,
        int page,
        int pageSize,
        long total,
        int totalPages
) {

    public static <T> PageResult<T> of(List<T> items, long total, PageRequest req) {
        int totalPages = req.size() == 0 ? 0 : (int) Math.ceil((double) total / req.size());
        return new PageResult<>(items, req.page(), req.size(), total, totalPages);
    }

    public static <T> PageResult<T> of(List<T> items, int page, int pageSize, long total) {
        int totalPages = pageSize == 0 ? 0 : (int) Math.ceil((double) total / pageSize);
        return new PageResult<>(items, page, pageSize, total, totalPages);
    }

    @JsonIgnore
    public boolean isEmpty() {
        return items.isEmpty();
    }
}
