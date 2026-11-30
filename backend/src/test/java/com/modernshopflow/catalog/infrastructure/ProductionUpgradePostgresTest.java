package com.modernshopflow.catalog.infrastructure;

import static org.junit.jupiter.api.Assertions.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

@EnabledIfEnvironmentVariable(named = "SPRINT4_POSTGRES_URL", matches = ".+")
class ProductionUpgradePostgresTest {
    @Test void upgradePreservesExistingReviewsAndChatAndCanRunTwice() throws Exception {
        var ds = new SingleConnectionDataSource(System.getenv("SPRINT4_POSTGRES_URL"), "postgres", "test", true);
        try {
            var jdbc = new JdbcTemplate(ds);
            String schema = "qc_" + UUID.randomUUID().toString().replace("-", "");
            jdbc.execute("CREATE SCHEMA " + schema);
            jdbc.execute("SET search_path TO " + schema);
            jdbc.execute("CREATE TABLE users(id BIGINT PRIMARY KEY)");
            jdbc.execute("CREATE TABLE products(id BIGINT PRIMARY KEY)");
            jdbc.execute("CREATE TABLE order_items(id BIGINT PRIMARY KEY)");
            jdbc.execute("CREATE TABLE product_reviews(id BIGINT PRIMARY KEY,product_id BIGINT NOT NULL REFERENCES products(id),user_id BIGINT NOT NULL REFERENCES users(id),rating INT NOT NULL,CONSTRAINT uq_product_review_customer UNIQUE(product_id,user_id))");
            jdbc.update("INSERT INTO users VALUES (1)"); jdbc.update("INSERT INTO products VALUES (1)");
            jdbc.update("INSERT INTO product_reviews VALUES (1,1,1,5)");
            var initializer = new DatabaseSchemaInitializer(ds, "create_support_chat.sql,create_support_chat_media.sql,create_support_chat_reads.sql,create_review_order_items_and_media.sql,create_product_review_rating_trigger.sql");
            initializer.run(null);
            jdbc.update("INSERT INTO support_rooms(customer_id,subject) VALUES(1,'Existing room')");
            long room = jdbc.queryForObject("SELECT id FROM support_rooms", Long.class);
            jdbc.update("INSERT INTO support_messages(room_id,sender_id,body) VALUES(?,1,'Existing message')", room);
            initializer.run(null);
            assertEquals(5, jdbc.queryForObject("SELECT COUNT(*) FROM schema_migrations", Integer.class));
            assertEquals("Existing message", jdbc.queryForObject("SELECT body FROM support_messages", String.class));
            assertEquals(5, jdbc.queryForObject("SELECT average_rating FROM products WHERE id=1", Integer.class));
            jdbc.update("UPDATE product_reviews SET rating=3 WHERE id=1");
            assertEquals(3, jdbc.queryForObject("SELECT average_rating FROM products WHERE id=1", Integer.class));
        } finally { ds.destroy(); }
    }
}
