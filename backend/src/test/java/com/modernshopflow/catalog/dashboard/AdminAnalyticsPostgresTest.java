package com.modernshopflow.catalog.dashboard;

import static org.junit.jupiter.api.Assertions.*;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

/** Runs against an explicitly supplied disposable PostgreSQL database. */
@EnabledIfEnvironmentVariable(named = "SPRINT4_POSTGRES_URL", matches = ".+")
class AdminAnalyticsPostgresTest {
    @Test void reportsPaidOrdersAndTimezoneBoundariesUsingPostgres() {
        var dataSource = new SingleConnectionDataSource(System.getenv("SPRINT4_POSTGRES_URL"), "postgres", "test", true);
        try {
            JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            jdbc.execute("CREATE TEMP TABLE orders (id bigint, status varchar(30), total_amount numeric(12,2), created_at timestamptz)");
            jdbc.execute("CREATE TEMP TABLE order_items (order_id bigint, product_id bigint, product_name varchar(255), unit_price numeric(12,2), quantity int)");
            jdbc.update("INSERT INTO orders VALUES (1,'PAID',100000,'2042-02-01 00:00:00+07'),(2,'PAID',200000,'2042-02-02 23:59:59+07'),(3,'CANCELLED',50000,'2042-02-01 12:00:00+07'),(4,'PAID',999,'2042-02-03 00:00:00+07')");
            jdbc.update("INSERT INTO order_items VALUES (1,7,'Guitar',50000,2),(2,7,'Guitar',100000,2),(3,7,'Guitar',50000,1)");
            var reports = new AdminAnalyticsService(jdbc);
            var from = LocalDate.parse("2042-02-01"); var to = LocalDate.parse("2042-02-02");
            var summary = reports.summary(from, to);
            assertEquals(300000, summary.revenue()); assertEquals(3, summary.orderCount());
            assertEquals(150000, summary.averageOrderValue()); assertEquals(1, summary.cancelledOrderCount());
            assertEquals(100000, reports.revenue(from, to, "day").items().get(0).revenue());
            assertEquals(200000, reports.revenue(from, to, "day").items().get(1).revenue());
            assertEquals(300000, reports.revenue(from, to, "month").items().getFirst().revenue());
            assertEquals(4, reports.topProducts(from, to, 10).getFirst().quantity());
        } finally { dataSource.destroy(); }
    }
}
