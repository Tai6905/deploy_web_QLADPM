package com.modernshopflow.catalog.service;

import com.modernshopflow.catalog.api.AutocompleteResponse;
import com.modernshopflow.catalog.api.ProductFilterRequest;
import com.modernshopflow.catalog.api.ProductListItem;
import com.modernshopflow.catalog.api.SearchResponse;
import com.modernshopflow.catalog.domain.PageResult;
import com.modernshopflow.catalog.repository.SearchRepository;
import org.springframework.stereotype.Service;

/**
 * Service for full-text search, autocomplete and advanced product filtering.
 */
@Service
public class SearchService {

    private static final int MAX_AUTOCOMPLETE = 10;
    private static final int MAX_SEARCH_RESULTS = 50;

    private final SearchRepository searchRepository;

    public SearchService(SearchRepository searchRepository) {
        this.searchRepository = searchRepository;
    }

    /**
     * Full-text search across products and categories.
     *
     * @param query  user-entered search string
     * @param limit  max results per entity type (capped at 50)
     * @return combined search response with products and categories
     */
    public SearchResponse search(String query, Integer limit) {
        if (query == null || query.isBlank()) {
            throw new IllegalArgumentException("Search query must not be empty");
        }
        if(limit != null && limit < 1) throw new IllegalArgumentException("limit must be positive");
        int cappedLimit = limit != null ? Math.min(limit, MAX_SEARCH_RESULTS) : 20;
        return searchRepository.search(query.trim(), cappedLimit);
    }

    /**
     * Autocomplete suggestions optimised for fast (sub-100ms) response.
     * Returns product and category name suggestions matching the prefix.
     *
     * @param prefix  the prefix entered by the user
     * @param limit   max suggestions (capped at 10)
     * @return list of suggestions
     */
    public AutocompleteResponse autocomplete(String prefix, Integer limit) {
        if (prefix == null || prefix.isBlank()) {
            return new AutocompleteResponse(java.util.List.of());
        }
        if(limit != null && limit < 1) throw new IllegalArgumentException("limit must be positive");
        int cappedLimit = limit != null ? Math.min(limit, MAX_AUTOCOMPLETE) : 5;
        return searchRepository.autocomplete(prefix.trim(), cappedLimit);
    }

    /**
     * Advanced multi-condition product filter supporting array parameters.
     */
    public PageResult<ProductListItem> filterProducts(ProductFilterRequest request) {
        ProductFilterRequest req = request.withDefaults();
        validatePagination(req.page(), req.size());
        validatePriceRange(req.minPrice(), req.maxPrice());
        validateSort(req.sort());

        return searchRepository.findProductsAdvanced(
                req.size(),
                req.page() * req.size(),
                req.categoryIds(),
                req.q(),
                req.minPrice(),
                req.maxPrice(),
                req.colors(),
                req.sizes(),
                req.inStock(),
                req.sort());
    }

    // ── Validation ──────────────────────────────────────────────────────

    private void validatePagination(int page, int size) {
        if (page < 0 || size > 0 && page > Integer.MAX_VALUE / size) throw new IllegalArgumentException("page must be >= 0");
        if (size < 1 || size > 100) throw new IllegalArgumentException("size must be between 1 and 100");
    }

    private void validatePriceRange(Long minPrice, Long maxPrice) {
        if (minPrice != null && minPrice < 0) {
            throw new IllegalArgumentException("minPrice must be >= 0");
        }
        if (maxPrice != null && maxPrice < 0) {
            throw new IllegalArgumentException("maxPrice must be >= 0");
        }
        if (minPrice != null && maxPrice != null && minPrice > maxPrice) {
            throw new IllegalArgumentException("minPrice must be <= maxPrice");
        }
    }

    private void validateSort(String sort) {
        if (sort == null) return;
        switch (sort) {
            case "priceAsc", "priceDesc", "newest", "nameAsc", "nameDesc" -> {}
            default -> throw new IllegalArgumentException(
                    "sort must be one of: priceAsc, priceDesc, newest, nameAsc, nameDesc");
        }
    }
}
