package com.modernshopflow.catalog.api;

import java.util.List;

/**
 * Request object for advanced multi-condition product filtering.
 * Supports array parameters for multi-value filters.
 */
public record ProductFilterRequest(
        Integer page,
        Integer size,
        List<Long> categoryIds,
        String q,
        Long minPrice,
        Long maxPrice,
        List<String> colors,
        List<String> sizes,
        Boolean inStock,
        String sort) {

    /** Creates a normalized copy with defaults applied. */
    public ProductFilterRequest withDefaults() {
        return new ProductFilterRequest(
                page != null ? page : 0,
                size != null ? size : 20,
                categoryIds,
                q != null && !q.isBlank() ? q.trim() : null,
                minPrice,
                maxPrice,
                colors,
                sizes,
                inStock,
                sort != null && !sort.isBlank() ? sort : "newest");
    }
}
