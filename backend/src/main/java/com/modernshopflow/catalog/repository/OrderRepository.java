package com.modernshopflow.catalog.repository;

import com.modernshopflow.catalog.api.NotificationResponse;
import com.modernshopflow.catalog.api.OrderDetailResponse;
import com.modernshopflow.catalog.api.OrderListItem;
import com.modernshopflow.catalog.domain.PageResult;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Repository for order tracking, status history and notification queries.
 */
@Repository("trackingOrderRepository")
public class OrderRepository {

    private final JdbcTemplate jdbc;

    public OrderRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ── Order queries ───────────────────────────────────────────────────

    public Optional<OrderDetailResponse> findOrder(long id) {
        String orderSql = """
                SELECT id, order_code, user_id, status, total_amount,
                       shipping_address, tracking_number, carrier, note,
                       created_at, updated_at
                FROM integrated_tracking_orders WHERE id = ?
                """;
        List<OrderBase> orders = jdbc.query(orderSql, this::mapOrderBase, id);
        if (orders.isEmpty()) {
            return Optional.empty();
        }
        OrderBase order = orders.getFirst();

        String itemsSql = """
                SELECT id, variant_id, product_name, variant_info, quantity, unit_price
                FROM order_items WHERE order_id = ? ORDER BY id
                """;
        List<OrderDetailResponse.OrderItemResponse> items =
                jdbc.query(itemsSql, this::mapOrderItem, id);

        String historySql = """
                SELECT id, old_status, new_status, changed_by, note, created_at
                FROM order_status_history WHERE order_id = ? ORDER BY created_at DESC
                """;
        List<OrderDetailResponse.OrderStatusHistoryResponse> history =
                jdbc.query(historySql, this::mapStatusHistory, id);

        return Optional.of(new OrderDetailResponse(
                order.id(), order.orderCode(), order.userId(), order.status(),
                order.totalAmount(), order.shippingAddress(),
                order.trackingNumber(), order.carrier(), order.note(),
                order.createdAt(), order.updatedAt(),
                items, history));
    }

    public PageResult<OrderListItem> findOrders(long userId, int size, int offset) {
        String sql = """
                SELECT id, order_code, status, total_amount,
                       tracking_number, carrier, created_at,
                       COUNT(*) OVER() AS total_items
                FROM integrated_tracking_orders WHERE user_id = ?
                ORDER BY created_at DESC
                LIMIT ? OFFSET ?
                """;
        List<OrderListWithTotal> rows = jdbc.query(sql, this::mapOrderListWithTotal,
                userId, size, offset);
        return new PageResult<>(
                rows.stream().map(OrderListWithTotal::item).toList(),
                rows.isEmpty() ? jdbc.queryForObject("SELECT COUNT(*) FROM integrated_tracking_orders WHERE user_id=?",Long.class,userId) : rows.getFirst().totalItems());
    }

    // ── Status update ───────────────────────────────────────────────────

    public int updateOrderStatus(long orderId, String status, String trackingNumber, String carrier) {
        return jdbc.update("""
                UPDATE orders SET tracking_stage = ?, tracking_number = COALESCE(?, tracking_number),
                    carrier = COALESCE(?, carrier), updated_at = CURRENT_TIMESTAMP
                WHERE id = ?
                """, status, trackingNumber, carrier, orderId);
    }

    public void insertStatusHistory(long orderId, String oldStatus, String newStatus,
                                     String changedBy, String note) {
        jdbc.update("""
                INSERT INTO order_status_history (order_id, old_status, new_status, changed_by, note)
                VALUES (?, ?, ?, ?, ?)
                """, orderId, oldStatus, newStatus, changedBy, note);
    }

    // ── Notification queries ────────────────────────────────────────────

    public long insertNotification(long userId, Long orderId, String type,
                                    String title, String message) {
        var key = new org.springframework.jdbc.support.GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement(
                    "INSERT INTO notifications (user_id, order_id, type, title, message) VALUES (?, ?, ?, ?, ?)",
                    new String[]{"id"});
            statement.setLong(1,userId); statement.setObject(2,orderId); statement.setString(3,type);
            statement.setString(4,title); statement.setString(5,message); return statement;
        }, key);
        if (key.getKey()==null) throw new IllegalStateException("Database did not return notification id");
        return key.getKey().longValue();
    }

    public PageResult<NotificationResponse> findNotifications(long userId, int size, int offset) {
        String sql = """
                SELECT id, order_id, type, title, message, is_read, created_at,
                       COUNT(*) OVER() AS total_items
                FROM notifications WHERE user_id = ?
                ORDER BY created_at DESC
                LIMIT ? OFFSET ?
                """;
        List<NotificationWithTotal> rows = jdbc.query(sql, this::mapNotificationWithTotal,
                userId, size, offset);
        return new PageResult<>(
                rows.stream().map(NotificationWithTotal::notification).toList(),
                rows.isEmpty() ? jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE user_id=?",Long.class,userId) : rows.getFirst().totalItems());
    }

    public int markNotificationRead(long notificationId, long userId) {
        return jdbc.update("""
                UPDATE notifications SET is_read = TRUE
                WHERE id = ? AND user_id = ?
                """, notificationId, userId);
    }

    /** Find notifications that haven't been sent via email yet. */
    public List<PendingEmailNotification> findPendingEmailNotifications(int batchSize) {
        return jdbc.query("""
                SELECT n.id, n.user_id, u.email, u.display_name,
                       n.title, n.message, n.order_id
                FROM notifications n
                JOIN users u ON u.id = n.user_id
                WHERE n.is_email_sent = FALSE
                ORDER BY n.created_at ASC
                LIMIT ?
                """, this::mapPendingEmail, batchSize);
    }

    public int markEmailSent(long notificationId) {
        return jdbc.update("""
                UPDATE notifications SET is_email_sent = TRUE WHERE id = ?
                """, notificationId);
    }

    // ── Row mappers ─────────────────────────────────────────────────────

    private OrderBase mapOrderBase(ResultSet rs, int rowNum) throws SQLException {
        return new OrderBase(
                rs.getLong("id"),
                rs.getString("order_code"),
                rs.getObject("user_id",Long.class),
                rs.getString("status"),
                rs.getBigDecimal("total_amount").longValueExact(),
                rs.getString("shipping_address"),
                rs.getString("tracking_number"),
                rs.getString("carrier"),
                rs.getString("note"),
                rs.getObject("created_at", java.time.OffsetDateTime.class),
                rs.getObject("updated_at", java.time.OffsetDateTime.class));
    }

    private OrderDetailResponse.OrderItemResponse mapOrderItem(ResultSet rs, int rowNum)
            throws SQLException {
        return new OrderDetailResponse.OrderItemResponse(
                rs.getLong("id"),
                rs.getLong("variant_id"),
                rs.getString("product_name"),
                rs.getString("variant_info"),
                rs.getInt("quantity"),
                rs.getBigDecimal("unit_price").longValueExact());
    }

    private OrderDetailResponse.OrderStatusHistoryResponse mapStatusHistory(ResultSet rs, int rowNum)
            throws SQLException {
        return new OrderDetailResponse.OrderStatusHistoryResponse(
                rs.getLong("id"),
                rs.getString("old_status"),
                rs.getString("new_status"),
                rs.getString("changed_by"),
                rs.getString("note"),
                rs.getObject("created_at", java.time.OffsetDateTime.class));
    }

    private OrderListWithTotal mapOrderListWithTotal(ResultSet rs, int rowNum)
            throws SQLException {
        return new OrderListWithTotal(
                new OrderListItem(
                        rs.getLong("id"),
                        rs.getString("order_code"),
                        rs.getString("status"),
                        rs.getBigDecimal("total_amount").longValueExact(),
                        rs.getString("tracking_number"),
                        rs.getString("carrier"),
                        rs.getObject("created_at", java.time.OffsetDateTime.class)),
                rs.getLong("total_items"));
    }

    private NotificationWithTotal mapNotificationWithTotal(ResultSet rs, int rowNum)
            throws SQLException {
        return new NotificationWithTotal(
                new NotificationResponse(
                        rs.getLong("id"),
                        rs.getObject("order_id") != null ? rs.getLong("order_id") : null,
                        rs.getString("type"),
                        rs.getString("title"),
                        rs.getString("message"),
                        rs.getBoolean("is_read"),
                        rs.getObject("created_at", java.time.OffsetDateTime.class)),
                rs.getLong("total_items"));
    }

    private PendingEmailNotification mapPendingEmail(ResultSet rs, int rowNum)
            throws SQLException {
        return new PendingEmailNotification(
                rs.getLong("id"),
                rs.getObject("user_id",Long.class),
                rs.getString("email"),
                rs.getString("display_name"),
                rs.getString("title"),
                rs.getString("message"),
                rs.getObject("order_id") != null ? rs.getLong("order_id") : null);
    }

    // ── Internal records ────────────────────────────────────────────────

    private record OrderBase(
            Long id, String orderCode, Long userId, String status,
            long totalAmount, String shippingAddress,
            String trackingNumber, String carrier, String note,
            java.time.OffsetDateTime createdAt, java.time.OffsetDateTime updatedAt) {}

    private record OrderListWithTotal(OrderListItem item, long totalItems) {}

    private record NotificationWithTotal(NotificationResponse notification, long totalItems) {}

    public record PendingEmailNotification(
            long notificationId, long userId, String email,
            String displayName, String title, String message, Long orderId) {}
}
