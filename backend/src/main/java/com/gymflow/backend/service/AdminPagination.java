package com.gymflow.backend.service;

import com.gymflow.backend.common.ApiException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/**
 * Shared {@code page}/{@code size} handling for the Super Admin list endpoints.
 * It mirrors the bounds and error codes already used by the gym-side list
 * endpoints ({@code INVALID_PAGE} / {@code INVALID_PAGE_SIZE}, maximum 100), so
 * paging behaves identically across the whole API.
 */
final class AdminPagination {

    static final int DEFAULT_PAGE_SIZE = 20;
    static final int MAX_PAGE_SIZE = 100;

    private AdminPagination() {
    }

    static Pageable pageable(Integer page, Integer size, Sort sort) {
        int pageNumber = page == null ? 0 : page;
        int pageSize = size == null ? DEFAULT_PAGE_SIZE : size;
        if (pageNumber < 0) {
            throw ApiException.badRequest("INVALID_PAGE", "Page must be zero or greater");
        }
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw ApiException.badRequest("INVALID_PAGE_SIZE",
                    "Page size must be between 1 and " + MAX_PAGE_SIZE);
        }
        return PageRequest.of(pageNumber, pageSize, sort);
    }
}
