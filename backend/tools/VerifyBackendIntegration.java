import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import com.modernshopflow.catalog.repository.SearchRepository;

/** Verifies real PostgreSQL migration SQL in a new schema; rolls back the entire schema and all synthetic rows. */
class VerifyBackendIntegration {
    static String stage="configuration";
    static String extensionSchema;
    static final List<String> BASE=List.of("create_users_auth_and_addresses.sql","create_catalog_tables.sql","create_voucher_tables.sql",
        "create_cart_and_inventory_tables.sql","create_catalog_api_indexes.sql","create_orders_and_payments.sql","create_delivery_status_history.sql",
        "create_receiving_records_and_stock_movements.sql","create_customer_returns.sql","enhance_storefront_and_receiving.sql",
        "add_checkout_addresses_and_vouchers.sql","add_instrument_specifications.sql","add_order_cancellations.sql");
    static void script(Connection connection,String filename) throws Exception {
        stage=filename;
        String sql=Files.readString(Path.of("db/migrations",filename));
        // Read the already-installed extension; never create/move an extension in the shared database.
        sql=sql.replace("CREATE EXTENSION IF NOT EXISTS pg_trgm;", "");
        sql=sql.replace(" gin_trgm_ops", " "+extensionSchema+".gin_trgm_ops");
        var resource=new EncodedResource(new ByteArrayResource(sql.getBytes(StandardCharsets.UTF_8)),StandardCharsets.UTF_8);
        if(filename.equals("create_product_review_rating_trigger.sql") || filename.equals("create_fulltext_search_indexes.sql"))
            ScriptUtils.executeSqlScript(connection,resource,false,false,"--","@@","/*","*/");
        else ScriptUtils.executeSqlScript(connection,resource);
    }
    static String setting(Properties settings,String name,String env,String fallback) {
        String value=settings.getProperty(name,System.getenv(env));
        if(value==null || value.startsWith("${")) value=System.getenv(env);
        return value==null?fallback:value;
    }
    public static void main(String[] args) throws Exception {
        var local=new Properties();
        Path file=Path.of("backend/application-local.properties");
        if(Files.exists(file)) try(var reader=Files.newBufferedReader(file)){local.load(reader);}
        String url=setting(local,"spring.datasource.url","DB_URL","jdbc:postgresql://qldapm-261-hcmut-ltw.e.aivencloud.com:28028/defaultdb?sslmode=require");
        String user=setting(local,"spring.datasource.username","DB_USERNAME","avnadmin");
        String password=setting(local,"spring.datasource.password","DB_PASSWORD","");
        if(password.isBlank()) throw new IllegalStateException("Database credentials are not configured; no database actions performed");
        var settings=new Properties();settings.setProperty("user",user);settings.setProperty("password",password);
        settings.setProperty("connectTimeout","10");settings.setProperty("socketTimeout","30");
        settings.setProperty("ApplicationName","ShopFlow-isolated-migration-verification");
        try(Connection connection=DriverManager.getConnection(url,settings)) {
            connection.setAutoCommit(false);
            if(args.length>0 && args[0].equals("--preflight")) {
                connection.setReadOnly(true);
                var jdbc=new JdbcTemplate(new SingleConnectionDataSource(connection,true));
                long badOrders=jdbc.queryForObject("SELECT COUNT(*) FROM public.orders WHERE status NOT IN ('PENDING_PAYMENT','PAID','PAYMENT_FAILED','CANCELLED')",Long.class);
                long badReturns=jdbc.queryForObject("SELECT COUNT(*) FROM public.return_requests WHERE status NOT IN ('REQUESTED','APPROVED','RESTOCKED','REJECTED','RETURNING','COMPLETED')",Long.class);
                if(badOrders!=0 || badReturns!=0) throw new IllegalStateException("Existing records need explicit status reconciliation before deployment");
                connection.rollback();
                System.out.println("PASS: read-only production preflight; existing order and return states are compatible with the upgrade.");
                return;
            }
            String schema="integration_test_"+UUID.randomUUID().toString().replace("-","");
            try {
                var jdbc=new JdbcTemplate(new SingleConnectionDataSource(connection,true));
                extensionSchema=jdbc.queryForObject("SELECT quote_ident(n.nspname) FROM pg_extension e JOIN pg_namespace n ON n.oid=e.extnamespace WHERE e.extname='pg_trgm'",String.class);
                try(var statement=connection.createStatement()) {
                    statement.execute("CREATE SCHEMA "+schema);
                    // public is intentionally absent: no application tables or sequences can resolve there.
                    statement.execute("SET LOCAL search_path TO "+schema);
                }
                if(!schema.equals(jdbc.queryForObject("SELECT current_schema()",String.class))) throw new IllegalStateException("Isolation guard failed");
                for(String script:BASE) script(connection,script);
                stage="synthetic fixture";
                jdbc.update("INSERT INTO users(id,email,password_hash,display_name) VALUES(1,'migration@example.invalid','not-a-login-password','Synthetic buyer')");
                jdbc.update("INSERT INTO categories(id,name,slug) VALUES(1,'Migration category','migration-category')");
                jdbc.update("INSERT INTO products(id,category_id,sku,name,slug,list_price) VALUES(1,1,'MIGRATION-TEST','Integration guitar','migration-guitar',25000)");
                jdbc.update("INSERT INTO orders(id,order_ref,customer_id,customer_name,receiver_name,receiver_phone,address_line,city,total_amount,status,delivery_status) VALUES(1,?,1,'Synthetic buyer','Receiver','0900000000','Test address','Test city',25000,'PAID','DELIVERED')",UUID.randomUUID());
                var production=new Properties();
                try(var reader=Files.newBufferedReader(Path.of("backend/src/main/resources/application-production.properties"))){production.load(reader);}
                String[] upgrades=production.getProperty("app.schema.initializer.scripts").split(",");
                for(String script:upgrades) script(connection,script.trim());
                jdbc.update("INSERT INTO support_rooms(id,customer_id,subject) VALUES(1,1,'Migration test room')");
                jdbc.update("INSERT INTO support_messages(room_id,sender_id,body) VALUES(1,1,'Preserve this test message')");
                for(String script:upgrades) script(connection,script.trim());
                stage="verification";
                if(!"PAID".equals(jdbc.queryForObject("SELECT status FROM orders WHERE id=1",String.class))) throw new IllegalStateException("Payment state was altered");
                if(!"DELIVERED".equals(jdbc.queryForObject("SELECT status FROM integrated_tracking_orders WHERE id=1",String.class))) throw new IllegalStateException("Tracking projection failed");
                if(!"Preserve this test message".equals(jdbc.queryForObject("SELECT body FROM support_messages",String.class))) throw new IllegalStateException("Message was altered");
                var search=new SearchRepository(jdbc);
                if(search.search("Integration",10).totalProducts()!=1) throw new IllegalStateException("Full-text search failed");
                if(search.autocomplete("Integ",5).suggestions().isEmpty()) throw new IllegalStateException("Autocomplete failed");
                if(search.findProductsAdvanced(10,0,List.of(1L),null,0L,30000L,null,null,null,"newest").totalItems()!=1) throw new IllegalStateException("Multiple filters failed");
                jdbc.update("UPDATE products SET name='Renamed melody' WHERE id=1");
                if(search.search("Renamed",10).totalProducts()!=1) throw new IllegalStateException("Search-vector update trigger failed");
                System.out.println("PASS: PostgreSQL migrations run twice, preserve payment/chat, project tracking, and support search/autocomplete/filters and update triggers.");
            } catch(Exception failure) {
                System.err.println("FAIL during "+stage+" ("+failure.getClass().getSimpleName()+"). No public data was modified.");
                // SQL exceptions contain only synthetic data here; preserve the cause for diagnosis.
                throw failure;
            } finally {
                connection.rollback();
                System.out.println("Rolled back the isolated schema and all synthetic fixtures.");
            }
        }
    }
}
