package com.modernshopflow.catalog.web;

import com.modernshopflow.catalog.api.AutocompleteResponse;
import com.modernshopflow.catalog.api.PageResponse;
import com.modernshopflow.catalog.api.ProductFilterRequest;
import com.modernshopflow.catalog.api.ProductListItem;
import com.modernshopflow.catalog.api.SearchResponse;
import com.modernshopflow.catalog.domain.PageResult;
import com.modernshopflow.catalog.service.SearchService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * REST controller for search, autocomplete and advanced product filtering.
 *
 * Endpoints:
 * - GET /search?q=...&limit=20                 → full-text search across products and categories
 * - GET /search/autocomplete?q=...&limit=5     → fast prefix autocomplete suggestions
 * - GET /products/filter?categoryIds=1,2&colors=Black,Blue&sizes=128GB&inStock=true&...
 *                                              → advanced multi-condition product filter
 */
@RestController
@RequestMapping
public class SearchController {

    private final SearchService searchService;

    public SearchController(SearchService searchService) {
        this.searchService = searchService;
    }

    /**
     * Full-text search endpoint.
     * Searches across products (using PostgreSQL tsvector + ILIKE fallback)
     * and categories (using ILIKE with pg_trgm index).
     *
     * @param q      search query string
     * @param limit  max results per entity type (default 20, max 50)
     */
    @GetMapping("/search")
    public SearchResponse search(
            @RequestParam String q,
            @RequestParam(required = false) Integer limit) {
        return searchService.search(q, limit);
    }

    /**
     * Autocomplete endpoint optimised for fast response (&lt; 100ms).
     * Returns lightweight name suggestions matching the prefix.
     * Uses pg_trgm GIN index on LOWER(name) for performance.
     *
     * @param q      prefix entered by the user
     * @param limit  max suggestions (default 5, max 10)
     */
    @GetMapping("/search/autocomplete")
    public AutocompleteResponse autocomplete(
            @RequestParam String q,
            @RequestParam(required = false) Integer limit) {
        return searchService.autocomplete(q, limit);
    }

    /**
     * Advanced multi-condition product filter.
     * Accepts array query parameters for multi-value filtering.
     *
     * Supported parameters:
     * - page, size                → pagination
     * - categoryIds               → filter by multiple category IDs (comma-separated or repeated)
     * - q                         → search term within results
     * - minPrice, maxPrice        → price range
     * - colors                    → filter by variant colors (multi-value)
     * - sizes                     → filter by variant sizes (multi-value)
     * - inStock                   → only show products with available stock
     * - sort                      → priceAsc, priceDesc, newest, nameAsc, nameDesc
     *
     * Example: /products/filter?categoryIds=1,2&colors=Black&colors=Blue&minPrice=100&inStock=true
     */
    @GetMapping("/products/filter")
    public PageResponse<ProductListItem> filterProducts(
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) List<Long> categoryIds,
            @RequestParam(name = "q", required = false) String search,
            @RequestParam(required = false) Long minPrice,
            @RequestParam(required = false) Long maxPrice,
            @RequestParam(required = false) List<String> colors,
            @RequestParam(required = false) List<String> sizes,
            @RequestParam(required = false) Boolean inStock,
            @RequestParam(required = false) String sort) {

        ProductFilterRequest request = new ProductFilterRequest(
                page, size, categoryIds, search, minPrice, maxPrice,
                colors, sizes, inStock, sort);
        PageResult<ProductListItem> result = searchService.filterProducts(request);

        int requestedPage = page == null ? 0 : page;
        int requestedSize = size == null ? 20 : size;
        return PageResponse.fromPageResult(result, requestedPage, requestedSize);
    }
}
