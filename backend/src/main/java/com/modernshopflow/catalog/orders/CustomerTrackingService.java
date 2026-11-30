package com.modernshopflow.catalog.orders;

import com.modernshopflow.catalog.api.OrderDetailResponse;
import com.modernshopflow.catalog.api.PageResponse;
import com.modernshopflow.catalog.domain.CatalogNotFoundException;
import com.modernshopflow.catalog.repository.OrderRepository;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Customer-owned order history backed by the tracking schema on main. */
@Service
public class CustomerTrackingService {
    private static final Set<String> STATUSES = Set.of("PENDING", "CONFIRMED", "PROCESSING", "SHIPPING", "DELIVERED", "CANCELLED", "RETURNED");
    private final JdbcTemplate jdbc;
    private final OrderRepository tracking;

    public CustomerTrackingService(JdbcTemplate jdbc, OrderRepository tracking) {
        this.jdbc = jdbc;
        this.tracking = tracking;
    }

    public PageResponse<Summary> list(long userId, int page, int size, String status) {
        if (page < 0 || size < 1 || size > 100 || page > Integer.MAX_VALUE / size)
            throw new IllegalArgumentException("Invalid page or size");
        String selected = status == null || status.isBlank() ? null : status.trim().toUpperCase(Locale.ROOT);
        if (selected != null && !STATUSES.contains(selected)) throw new IllegalArgumentException("Invalid order status");
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM integrated_tracking_orders WHERE user_id=? AND (CAST(? AS VARCHAR) IS NULL OR status=?)",
                Long.class, userId, selected, selected);
        List<Summary> items = jdbc.query("""
                SELECT o.id,o.order_code,o.status,o.total_amount,o.created_at,
                  (SELECT pi.image_url FROM order_items oi JOIN product_variants pv ON pv.id=oi.variant_id
                   JOIN product_images pi ON pi.product_id=pv.product_id WHERE oi.order_id=o.id
                   ORDER BY oi.id, pi.is_primary DESC, pi.display_order,pi.id LIMIT 1) AS image_url
                FROM integrated_tracking_orders o WHERE o.user_id=? AND (CAST(? AS VARCHAR) IS NULL OR o.status=?)
                ORDER BY o.created_at DESC,o.id DESC LIMIT ? OFFSET ?
                """, (rs, row) -> new Summary(rs.getLong("id"), rs.getString("order_code"), rs.getString("status"),
                        rs.getBigDecimal("total_amount").longValueExact(), rs.getObject("created_at", OffsetDateTime.class),
                        rs.getString("image_url")), userId, selected, selected, size, page * size);
        long total = count == null ? 0 : count;
        return new PageResponse<>(items, page, size, total, Math.toIntExact(total / size + (total % size == 0 ? 0 : 1)));
    }

    public Detail detail(long userId, long orderId) {
        var order = tracking.findOrder(orderId).orElseThrow(() -> new CatalogNotFoundException("Order was not found"));
        if (!java.util.Objects.equals(order.userId(), userId)) throw new CatalogNotFoundException("Order was not found");
        String paymentMethod = jdbc.queryForObject("SELECT payment_method FROM orders WHERE id=? AND customer_id=?",
                String.class, orderId, userId);
        return new Detail(order, paymentMethod);
    }

    public record Summary(long id, String orderCode, String status, long totalAmount,
                          OffsetDateTime createdAt, String imageUrl) {}
    public record Detail(OrderDetailResponse order, String paymentMethod) {}
}
