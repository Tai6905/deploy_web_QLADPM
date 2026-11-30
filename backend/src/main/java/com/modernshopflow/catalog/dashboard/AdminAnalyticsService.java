package com.modernshopflow.catalog.dashboard;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Reporting uses current order state and order creation dates in Vietnam time. */
@Service
public class AdminAnalyticsService {
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private final JdbcTemplate jdbc;

    public AdminAnalyticsService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    private Window window(LocalDate from, LocalDate to) {
        if (from == null || to == null || from.isAfter(to) || from.plusYears(5).isBefore(to))
            throw new IllegalArgumentException("from and to must define a valid range of at most five years");
        return new Window(from.atStartOfDay(ZONE).toOffsetDateTime(), to.plusDays(1).atStartOfDay(ZONE).toOffsetDateTime());
    }

    public Summary summary(LocalDate from, LocalDate to) {
        Window w = window(from, to);
        return jdbc.queryForObject("""
                SELECT COUNT(*) AS total, COUNT(CASE WHEN status='PAID' THEN 1 END) AS paid,
                    COUNT(CASE WHEN status='CANCELLED' THEN 1 END) AS cancelled,
                    COALESCE(SUM(CASE WHEN status='PAID' THEN total_amount ELSE 0 END), 0) AS revenue
                FROM orders WHERE created_at >= ? AND created_at < ?
                """, (rs, n) -> {
                    long total = rs.getLong("total"), paid = rs.getLong("paid"), cancelled = rs.getLong("cancelled");
                    long revenue = rs.getBigDecimal("revenue").longValueExact();
                    return new Summary(from, to, revenue, total, paid, cancelled,
                            paid == 0 ? 0 : java.math.BigDecimal.valueOf(revenue).divide(java.math.BigDecimal.valueOf(paid), 0, java.math.RoundingMode.HALF_UP).longValueExact(),
                            total == 0 ? 0 : (double) cancelled * 100 / total);
                }, w.from(), w.to());
    }

    public RevenueReport revenue(LocalDate from, LocalDate to, String groupBy) {
        Window w = window(from, to);
        if (!List.of("day", "week", "month", "year").contains(groupBy))
            throw new IllegalArgumentException("groupBy must be day, week, month or year");
        Map<LocalDate, Long> buckets = new LinkedHashMap<>();
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) buckets.putIfAbsent(bucket(day, groupBy), 0L);
        jdbc.query("SELECT created_at, total_amount FROM orders WHERE status='PAID' AND created_at >= ? AND created_at < ? ORDER BY created_at",
                rs -> {
                    LocalDate day = rs.getObject("created_at", java.time.OffsetDateTime.class).atZoneSameInstant(ZONE).toLocalDate();
                    buckets.merge(bucket(day, groupBy), rs.getBigDecimal("total_amount").longValueExact(), Math::addExact);
                }, w.from(), w.to());
        List<RevenueBucket> result = new ArrayList<>();
        buckets.forEach((period, amount) -> result.add(new RevenueBucket(period, amount)));
        return new RevenueReport(from, to, groupBy, result);
    }

    private LocalDate bucket(LocalDate date, String groupBy) {
        return switch (groupBy) {
            case "week" -> date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            case "month" -> date.withDayOfMonth(1);
            case "year" -> date.withDayOfYear(1);
            default -> date;
        };
    }

    public List<TopProduct> topProducts(LocalDate from, LocalDate to, int limit) {
        Window w = window(from, to);
        if (limit < 1 || limit > 100) throw new IllegalArgumentException("limit must be 1 to 100");
        return jdbc.query("""
                SELECT oi.product_id, MAX(oi.product_name) AS name, SUM(oi.quantity) AS quantity,
                    SUM(oi.unit_price * oi.quantity) AS gross_amount
                FROM order_items oi JOIN orders o ON o.id=oi.order_id
                WHERE o.status='PAID' AND o.created_at >= ? AND o.created_at < ?
                GROUP BY oi.product_id ORDER BY quantity DESC, oi.product_id ASC LIMIT ?
                """, (rs, n) -> new TopProduct(rs.getLong("product_id"), rs.getString("name"),
                        rs.getLong("quantity"), rs.getBigDecimal("gross_amount").longValueExact()), w.from(), w.to(), limit);
    }

    public void validateRange(LocalDate from, LocalDate to) { window(from, to); }

    /** Streams one row per order; no customer contact information is exported. */
    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public void writeOrdersCsv(LocalDate from, LocalDate to, java.io.OutputStream output) throws java.io.IOException {
        Window w = window(from, to);
        var writer = new java.io.OutputStreamWriter(output, java.nio.charset.StandardCharsets.UTF_8);
        writer.write("orderId,orderRef,createdAt,status,deliveryStatus,paymentMethod,totalVnd\r\n");
        try {
            jdbc.query(connection -> {
                var statement = connection.prepareStatement("""
                    SELECT id, order_ref, created_at, status, delivery_status, payment_method, total_amount
                    FROM orders WHERE created_at >= ? AND created_at < ? ORDER BY created_at, id
                    """, java.sql.ResultSet.TYPE_FORWARD_ONLY, java.sql.ResultSet.CONCUR_READ_ONLY);
                statement.setObject(1, w.from()); statement.setObject(2, w.to()); statement.setFetchSize(500);
                return statement;
            }, (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
                try {
                    writer.write(rs.getLong("id") + "," + csv(rs.getString("order_ref")) + ","
                        + csv(rs.getObject("created_at", java.time.OffsetDateTime.class).atZoneSameInstant(ZONE).toOffsetDateTime().toString()) + ","
                        + csv(rs.getString("status")) + "," + csv(rs.getString("delivery_status")) + ","
                        + csv(rs.getString("payment_method")) + "," + rs.getBigDecimal("total_amount").longValueExact() + "\r\n");
                } catch (java.io.IOException exception) { throw new java.io.UncheckedIOException(exception); }
            });
            writer.flush();
        } catch (java.io.UncheckedIOException exception) { throw exception.getCause(); }
    }

    private String csv(String value) {
        if (value == null) return "";
        String escaped = value.replace("\"", "\"\"");
        if (escaped.matches("^[\\s]*[=+@-].*")) escaped = "'" + escaped;
        return "\"" + escaped + "\"";
    }

    private record Window(java.time.OffsetDateTime from, java.time.OffsetDateTime to) {}
    public record Summary(LocalDate from, LocalDate to, long revenue, long orderCount, long paidOrderCount,
                          long cancelledOrderCount, long averageOrderValue, double cancellationRatePercent) {}
    public record RevenueBucket(LocalDate periodStart, long revenue) {}
    public record RevenueReport(LocalDate from, LocalDate to, String groupBy, List<RevenueBucket> items) {}
    public record TopProduct(long productId, String productName, long quantity, long grossAmount) {}
}
