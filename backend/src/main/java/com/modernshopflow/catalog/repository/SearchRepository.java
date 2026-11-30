package com.modernshopflow.catalog.repository;

import com.modernshopflow.catalog.api.AutocompleteResponse;
import com.modernshopflow.catalog.api.ProductListItem;
import com.modernshopflow.catalog.api.SearchResponse;
import com.modernshopflow.catalog.domain.PageResult;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Repository for full-text search and autocomplete queries.
 * Uses PostgreSQL tsvector full-text search and pg_trgm LIKE for autocomplete.
 */
@Repository
public class SearchRepository {

    private final JdbcTemplate jdbc;

    public SearchRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Full-text search across products and categories.
     * Uses ts_rank for relevance ordering when a tsquery can be formed,
     * falls back to ILIKE for short or special-character queries.
     */
    public SearchResponse search(String query, int limit) {
        List<SearchResponse.SearchResultItem> products = searchProducts(query, limit);
        List<SearchResponse.SearchResultItem> categories = searchCategories(query, limit);

        long totalProducts = countProductMatches(query);
        long totalCategories = countCategoryMatches(query);

        return new SearchResponse(products, categories, totalProducts, totalCategories);
    }

    /**
     * Lightweight autocomplete: returns name suggestions limited to a small
     * result set. Optimised for sub-100ms response by using ILIKE with the
     * pg_trgm GIN index on LOWER(name).
     */
    public AutocompleteResponse autocomplete(String prefix, int limit) {
        List<AutocompleteResponse.Suggestion> suggestions = new ArrayList<>();

        // Product suggestions
        String productSql = """
                SELECT id, name FROM products
                WHERE is_deleted = FALSE AND LOWER(name) LIKE LOWER(CONCAT(?, '%%'))
                ORDER BY name ASC
                LIMIT ?
                """;
        suggestions.addAll(jdbc.query(productSql, (rs, rowNum) ->
                new AutocompleteResponse.Suggestion(
                        rs.getLong("id"), rs.getString("name"), "product"),
                prefix, limit));

        // Category suggestions
        String categorySql = """
                SELECT id, name FROM categories
                WHERE is_deleted = FALSE AND LOWER(name) LIKE LOWER(CONCAT(?, '%%'))
                ORDER BY name ASC
                LIMIT ?
                """;
        suggestions.addAll(jdbc.query(categorySql, (rs, rowNum) ->
                new AutocompleteResponse.Suggestion(
                        rs.getLong("id"), rs.getString("name"), "category"),
                prefix, limit));

        return new AutocompleteResponse(suggestions);
    }

    // ── Advanced multi-condition product filter ─────────────────────────

    /**
     * Filters products with multiple simultaneous conditions including
     * multi-value category, color, size arrays and in-stock checks.
     */
    public PageResult<ProductListItem> findProductsAdvanced(
            int size, int offset,
            List<Long> categoryIds,
            String search,
            Long minPrice, Long maxPrice,
            List<String> colors, List<String> sizes,
            Boolean inStock,
            String sort) {

        StringBuilder sql = new StringBuilder("""
                SELECT p.id, p.category_id, c.name AS category_name, p.sku, p.name,
                       p.slug, p.description, p.list_price,
                       COALESCE((SELECT SUM(GREATEST(COALESCE(ii2.quantity,0)-COALESCE(ii2.reserved_quantity,0)-COALESCE((SELECT SUM(sh.quantity) FROM stock_holds sh WHERE sh.inventory_item_id=ii2.id AND sh.status='HOLDING' AND sh.expires_at>CURRENT_TIMESTAMP),0),0)) FROM product_variants pv2 JOIN inventory_items ii2 ON ii2.variant_id=pv2.id WHERE pv2.product_id=p.id AND pv2.is_deleted=FALSE),0) AS available_quantity,
                       (SELECT pi.image_url FROM product_images pi WHERE pi.product_id=p.id ORDER BY pi.is_primary DESC, pi.display_order, pi.id LIMIT 1) AS image_url,
                       COALESCE((SELECT AVG(CAST(pr.rating AS NUMERIC)) FROM product_reviews pr WHERE pr.product_id=p.id),0) AS average_rating,
                       (SELECT COUNT(*) FROM product_reviews pr WHERE pr.product_id=p.id) AS review_count,
                       COUNT(*) OVER() AS total_items
                FROM products p
                JOIN categories c ON c.id = p.category_id AND c.is_deleted = FALSE
                """);

        // LEFT JOIN for stock / color / size filters
        boolean needVariantJoin = hasValues(colors) || hasValues(sizes) || Boolean.TRUE.equals(inStock);
        if (needVariantJoin) {
            sql.append("JOIN product_variants pv ON pv.product_id = p.id AND pv.is_deleted = FALSE\n");
        }
        if (Boolean.TRUE.equals(inStock)) {
            sql.append("""
                    JOIN inventory_items ii ON ii.variant_id=pv.id
                      AND ii.quantity > ii.reserved_quantity + COALESCE((
                        SELECT SUM(sh.quantity) FROM stock_holds sh
                        WHERE sh.inventory_item_id=ii.id AND sh.status='HOLDING' AND sh.expires_at>CURRENT_TIMESTAMP
                      ),0)
                    """);
        }

        sql.append("WHERE p.is_deleted = FALSE\n");

        List<Object> params = new ArrayList<>();

        // Multi-category filter
        if (hasValues(categoryIds)) {
            sql.append("  AND p.category_id = ANY(?)\n");
            params.add(categoryIds.toArray(new Long[0]));
        }

        // Search filter (ILIKE with pg_trgm)
        if (search != null) {
            sql.append("  AND LOWER(p.name) LIKE LOWER(CONCAT('%%', CAST(? AS TEXT), '%%'))\n");
            params.add(search);
        }

        // Price range
        if (minPrice != null) {
            sql.append("  AND p.list_price >= CAST(? AS NUMERIC)\n");
            params.add(minPrice);
        }
        if (maxPrice != null) {
            sql.append("  AND p.list_price <= CAST(? AS NUMERIC)\n");
            params.add(maxPrice);
        }

        // Multi-color filter
        if (hasValues(colors)) {
            sql.append("  AND LOWER(pv.color) = ANY(?)\n");
            params.add(colors.stream().map(String::toLowerCase).toArray(String[]::new));
        }

        // Multi-size filter
        if (hasValues(sizes)) {
            sql.append("  AND LOWER(pv.size) = ANY(?)\n");
            params.add(sizes.stream().map(String::toLowerCase).toArray(String[]::new));
        }

        // Deduplicate when variant join is used
        if (needVariantJoin) {
            sql.append("GROUP BY p.id, p.category_id, c.name, p.sku, p.name, p.slug, p.description, p.list_price\n");
        }

        String filteredSql = sql.toString();
        Object[] filterParams = params.toArray();
        sql.append("ORDER BY ").append(orderClause(sort)).append("\n");
        sql.append("LIMIT ? OFFSET ?");
        params.add(size);
        params.add(offset);

        List<ProductListWithTotal> rows = jdbc.query(
                sql.toString(),
                (rs, rowNum) -> new ProductListWithTotal(
                        new ProductListItem(
                                rs.getLong("id"),
                                rs.getLong("category_id"),
                                rs.getString("category_name"),
                                rs.getString("sku"),
                                rs.getString("name"),
                                rs.getString("slug"),
                                rs.getString("description"),
                                rs.getBigDecimal("list_price").longValueExact(),
                                rs.getLong("available_quantity"), rs.getString("image_url"),
                                rs.getDouble("average_rating"), rs.getLong("review_count")),
                        rs.getLong("total_items")),
                params.toArray());

        long total = rows.isEmpty()
                ? jdbc.queryForObject("SELECT COUNT(*) FROM (" + filteredSql + ") filtered_products", Long.class, filterParams)
                : rows.getFirst().totalItems();
        return new PageResult<>(rows.stream().map(ProductListWithTotal::product).toList(), total);
    }

    // ── Private helpers ─────────────────────────────────────────────────

    private List<SearchResponse.SearchResultItem> searchProducts(String query, int limit) {
        String sql = """
                SELECT id, name, slug, description,
                       ts_headline('simple', name, plainto_tsquery('simple', ?),
                           'StartSel=<b>, StopSel=</b>, MaxWords=50, MinWords=20') AS highlight
                FROM products
                WHERE is_deleted = FALSE
                  AND (search_vector @@ plainto_tsquery('simple', ?)
                       OR LOWER(name) LIKE LOWER(CONCAT('%%', ?, '%%')))
                ORDER BY ts_rank(search_vector, plainto_tsquery('simple', ?)) DESC, id DESC
                LIMIT ?
                """;
        return jdbc.query(sql, (rs, rowNum) ->
                new SearchResponse.SearchResultItem(
                        rs.getLong("id"),
                        rs.getString("name"),
                        rs.getString("slug"),
                        "product",
                        rs.getString("highlight")),
                query, query, query, query, limit);
    }

    private List<SearchResponse.SearchResultItem> searchCategories(String query, int limit) {
        String sql = """
                SELECT id, name, slug,
                       name AS highlight
                FROM categories
                WHERE is_deleted = FALSE
                  AND LOWER(name) LIKE LOWER(CONCAT('%%', ?, '%%'))
                ORDER BY name ASC
                LIMIT ?
                """;
        return jdbc.query(sql, (rs, rowNum) ->
                new SearchResponse.SearchResultItem(
                        rs.getLong("id"),
                        rs.getString("name"),
                        rs.getString("slug"),
                        "category",
                        rs.getString("highlight")),
                query, limit);
    }

    private long countProductMatches(String query) {
        Long count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM products
                WHERE is_deleted = FALSE
                  AND (search_vector @@ plainto_tsquery('simple', ?)
                       OR LOWER(name) LIKE LOWER(CONCAT('%%', ?, '%%')))
                """, Long.class, query, query);
        return count == null ? 0 : count;
    }

    private long countCategoryMatches(String query) {
        Long count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM categories
                WHERE is_deleted = FALSE
                  AND LOWER(name) LIKE LOWER(CONCAT('%%', ?, '%%'))
                """, Long.class, query);
        return count == null ? 0 : count;
    }

    private String orderClause(String sort) {
        return switch (sort) {
            case "priceAsc" -> "p.list_price ASC, p.id DESC";
            case "priceDesc" -> "p.list_price DESC, p.id DESC";
            case "newest" -> "p.created_at DESC, p.id DESC";
            case "nameAsc" -> "p.name ASC, p.id DESC";
            case "nameDesc" -> "p.name DESC, p.id DESC";
            default -> "p.created_at DESC, p.id DESC";
        };
    }

    private boolean hasValues(List<?> list) {
        return list != null && !list.isEmpty();
    }

    private record ProductListWithTotal(ProductListItem product, long totalItems) {}
}
