package com.modernshopflow.catalog.api;

import java.util.List;

/**
 * Response for the search/autocomplete endpoints.
 */
public record SearchResponse(
        List<SearchResultItem> products,
        List<SearchResultItem> categories,
        long totalProducts,
        long totalCategories) {

    public record SearchResultItem(
            Long id,
            String name,
            String slug,
            String type,
            String highlight) {}
}
