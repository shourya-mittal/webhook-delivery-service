package com.shourya.webhooks.delivery;

import java.util.List;

import org.springframework.data.domain.Page;

/** Our own JSON for a page, so the API doesn't depend on Spring's internal Page class. */
public record PageResponse<T>(List<T> items, int page, int size, long totalItems, int totalPages) {

    static <T> PageResponse<T> from(Page<T> page) {
        return new PageResponse<>(
                page.getContent(), page.getNumber(), page.getSize(), page.getTotalElements(), page.getTotalPages());
    }
}
