package com.modernshopflow.catalog.infrastructure;

import static org.junit.jupiter.api.Assertions.*;
import java.util.Properties;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

class DatabaseSchemaInitializerTest {
    private DriverManagerDataSource database() {
        return new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID()
                + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
    }

    @Test void productionCreatesOnlyChatAndPreservesMessagesAcrossRestarts() throws Exception {
        var properties = new Properties();
        try (var input = new ClassPathResource("application-production.properties").getInputStream()) {
            properties.load(input);
        }
        assertEquals("true", properties.getProperty("app.schema.initializer.enabled"));
        var source = database();
        var jdbc = new JdbcTemplate(source);
        jdbc.execute("CREATE TABLE users(id BIGINT PRIMARY KEY)");
        jdbc.update("INSERT INTO users VALUES (1)");
        jdbc.execute("CREATE TABLE orders(id BIGINT PRIMARY KEY, status VARCHAR(30))");
        jdbc.update("INSERT INTO orders VALUES(99, 'PAID')");
        assertTrue(properties.getProperty("app.schema.initializer.scripts", "").contains("create_support_chat_media.sql"));
        assertTrue(properties.getProperty("app.schema.initializer.scripts", "").contains("create_product_review_rating_trigger.sql"));
        var initializer = new DatabaseSchemaInitializer(source, "create_support_chat.sql");
        initializer.run(null);
        jdbc.update("INSERT INTO support_rooms(customer_id, subject) VALUES (1, 'Private support')");
        long room = jdbc.queryForObject("SELECT id FROM support_rooms", Long.class);
        jdbc.update("INSERT INTO support_messages(room_id,sender_id,body) VALUES (?,1,'Keep this message')", room);
        initializer.run(null);
        assertEquals("Keep this message", jdbc.queryForObject("SELECT body FROM support_messages", String.class));
        assertEquals("PAID", jdbc.queryForObject("SELECT status FROM orders WHERE id=99", String.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM schema_migrations", Integer.class));
        assertEquals("create_support_chat.sql", jdbc.queryForObject("SELECT script_name FROM schema_migrations", String.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_name='products'", Integer.class));
    }

    @Test void adoptsExistingChatTablesWithoutDeletingTheirData() throws Exception {
        var source = database();
        var jdbc = new JdbcTemplate(source);
        jdbc.execute("CREATE TABLE users(id BIGINT PRIMARY KEY)");
        jdbc.update("INSERT INTO users VALUES (1)");
        try (var connection = source.getConnection()) {
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/migration/create_support_chat.sql"));
        }
        jdbc.update("INSERT INTO support_rooms(customer_id,subject) VALUES (1,'Existing room')");
        new DatabaseSchemaInitializer(source, "create_support_chat.sql").run(null);
        assertEquals("Existing room", jdbc.queryForObject("SELECT subject FROM support_rooms", String.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM schema_migrations", Integer.class));
    }

    @Test void rejectsUnknownScriptsBeforeOpeningDatabaseConnection() {
        assertThrows(IllegalArgumentException.class,
                () -> new DatabaseSchemaInitializer(database(), "../unknown.sql"));
        assertThrows(IllegalArgumentException.class,
                () -> new DatabaseSchemaInitializer(database(), ", ,"));
    }

    @Test void rollsBackMigrationHistoryWhenPrerequisiteUsersTableIsMissing() {
        var source = database();
        assertThrows(Exception.class,
                () -> new DatabaseSchemaInitializer(source, "create_support_chat.sql").run(null));
        assertEquals(0, new JdbcTemplate(source).queryForObject("SELECT COUNT(*) FROM schema_migrations", Integer.class));
    }
}
