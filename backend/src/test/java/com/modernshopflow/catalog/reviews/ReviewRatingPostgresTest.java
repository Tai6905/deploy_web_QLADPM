package com.modernshopflow.catalog.reviews;

import static org.junit.jupiter.api.Assertions.assertEquals;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

@EnabledIfEnvironmentVariable(named = "SPRINT4_POSTGRES_URL", matches = ".+")
class ReviewRatingPostgresTest {
    @Test void backfillAndTriggerTrackInsertUpdateAndDelete() throws Exception {
        var ds = new SingleConnectionDataSource(System.getenv("SPRINT4_POSTGRES_URL"), "postgres", "test", true);
        try {
            var jdbc = new JdbcTemplate(ds);
            jdbc.execute("CREATE TEMP TABLE products(id BIGINT PRIMARY KEY)");
            jdbc.execute("CREATE TEMP TABLE product_reviews(id BIGINT PRIMARY KEY, product_id BIGINT NOT NULL, rating INT NOT NULL)");
            jdbc.update("INSERT INTO products VALUES (1), (2)");
            jdbc.update("INSERT INTO product_reviews VALUES (1,1,5), (2,1,3)");
            try (var conn = ds.getConnection()) {
                conn.setAutoCommit(false);
                ScriptUtils.executeSqlScript(conn, new EncodedResource(new ClassPathResource("db/migration/create_product_review_rating_trigger.sql")),
                        false, false, "--", "@@", "/*", "*/");
                conn.commit(); conn.setAutoCommit(true);
            }
            check(jdbc, 4, 2);
            jdbc.update("INSERT INTO product_reviews VALUES (3,1,4)"); check(jdbc, 4, 3);
            jdbc.update("UPDATE product_reviews SET rating=1 WHERE id=1");
            assertEquals(0, new BigDecimal("2.666667").compareTo(jdbc.queryForObject("SELECT average_rating FROM products WHERE id=1", BigDecimal.class)));
            jdbc.update("DELETE FROM product_reviews WHERE product_id=1"); check(jdbc, 0, 0);
        } finally { ds.destroy(); }
    }
    private void check(JdbcTemplate jdbc, int average, int count) {
        assertEquals(0, BigDecimal.valueOf(average).compareTo(jdbc.queryForObject("SELECT average_rating FROM products WHERE id=1", BigDecimal.class)));
        assertEquals(count, jdbc.queryForObject("SELECT review_count FROM products WHERE id=1", Integer.class));
    }
}
