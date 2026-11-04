package com.shopflow.backend.service;

import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import com.shopflow.backend.service.AccountService.AccountProfile;

/** Reads a customer's order history and current paid-order totals. */
@Service
public class CustomerCrmService {
    private final AccountService accounts;
    private final JdbcTemplate jdbc;
    public CustomerCrmService(AccountService accounts, JdbcTemplate jdbc) { this.accounts = accounts; this.jdbc = jdbc; }

    public CustomerDetail detail(long id) {
        AccountProfile customer = accounts.customer(id);
        Metrics metrics = jdbc.queryForObject("""
                SELECT COUNT(*) AS orders, COUNT(CASE WHEN status='PAID' THEN 1 END) AS paid,
                COALESCE(SUM(CASE WHEN status='PAID' THEN total_amount ELSE 0 END),0) AS spent
                FROM orders WHERE customer_id=?
                """, (rs, n) -> new Metrics(rs.getLong("orders"), rs.getLong("paid"),
                rs.getBigDecimal("spent").longValueExact()), id);
        List<OrderSummary> recent = jdbc.query("""
                SELECT id, status, delivery_status, total_amount, created_at FROM orders
                WHERE customer_id=? ORDER BY created_at DESC, id DESC LIMIT 20
                """, (rs, n) -> new OrderSummary(rs.getLong("id"), rs.getString("status"),
                rs.getString("delivery_status"), rs.getBigDecimal("total_amount").longValueExact(),
                rs.getObject("created_at", OffsetDateTime.class)), id);
        return new CustomerDetail(customer, metrics, recent);
    }
    public record Metrics(long orderCount, long paidOrderCount, long totalSpent) {}
    public record OrderSummary(long orderId, String status, String deliveryStatus, long totalAmount, OffsetDateTime createdAt) {}
    public record CustomerDetail(AccountProfile customer, Metrics metrics, List<OrderSummary> recentOrders) {}
}
