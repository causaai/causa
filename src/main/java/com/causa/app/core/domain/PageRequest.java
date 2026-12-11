package com.causa.app.core.domain;

/**
 * Pagination request value object representing a 1-based page index and size.
 */
public record PageRequest(
        int page,
        int size
) {

    public static PageRequest of(int page, int size) {
        return new PageRequest(page, size);
    }
}
