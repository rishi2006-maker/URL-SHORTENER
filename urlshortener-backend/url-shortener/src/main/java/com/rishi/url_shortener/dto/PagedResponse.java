package com.rishi.url_shortener.dto;

import lombok.*;

import java.util.List;

/**
 * Generic paginated response wrapper.
 * Provides pagination metadata alongside the content for any list endpoint.
 *
 * @param <T> the type of elements in the content list
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PagedResponse<T> {

    /** The content items for the current page. */
    private List<T> content;

    /** Current page number (zero-based). */
    private int page;

    /** Page size (number of items requested). */
    private int size;

    /** Total number of elements across all pages. */
    private long totalElements;

    /** Total number of pages. */
    private int totalPages;
}
