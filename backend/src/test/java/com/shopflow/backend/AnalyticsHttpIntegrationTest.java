package com.shopflow.backend;

import static org.junit.jupiter.api.Assertions.*;
import com.modernshopflow.catalog.CatalogApplication;
import com.shopflow.backend.repository.UserRepository;
import com.shopflow.backend.service.AuthService;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.core.io.ClassPathResource;

@SpringBootTest(classes = CatalogApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.jpa.hibernate.ddl-auto=create-drop", "spring.datasource.url=jdbc:h2:mem:analytics-http;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE", "debug=false"})
class AnalyticsHttpIntegrationTest {
    @Value("${local.server.port}") int port;
    @Autowired AuthService auth;
    @Autowired UserRepository users;
    @Autowired JdbcTemplate jdbc;
    @Autowired tools.jackson.databind.ObjectMapper json;

    HttpClient browser(String role) throws Exception {
        String email = UUID.randomUUID() + "@example.invalid", password = "Regression-test-2026!";
        var user = auth.registerUser(email, password, "Report user"); user.setRole(role); users.save(user);
        var client = HttpClient.newBuilder().cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL)).build();
        var req = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/auth/login"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}")).build();
        assertEquals(200, client.send(req, HttpResponse.BodyHandlers.ofString()).statusCode());
        return client;
    }
    HttpResponse<String> get(HttpClient client, String path, String accept) throws Exception {
        var req = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).header("Accept", accept).GET().build();
        return client.send(req, HttpResponse.BodyHandlers.ofString());
    }
    @Test void analyticsReturnsDeterministicTotalsAndSecuresReports() throws Exception {
        new ResourceDatabasePopulator(new ClassPathResource("account-history-schema.sql")).execute(jdbc.getDataSource());
        jdbc.update("INSERT INTO orders(id,order_ref,customer_name,receiver_name,receiver_phone,address_line,city,status,total_amount,created_at) VALUES (1,?,'C','R','0','A','C','PAID',100000,?),(2,?,'C','R','0','A','C','PAID',200000,?),(3,?,'C','R','0','A','C','CANCELLED',50000,?)",
                UUID.randomUUID(), java.time.OffsetDateTime.parse("2042-02-01T10:00:00+07:00"), UUID.randomUUID(), java.time.OffsetDateTime.parse("2042-02-02T10:00:00+07:00"), UUID.randomUUID(), java.time.OffsetDateTime.parse("2042-02-02T10:00:00+07:00"));
        jdbc.update("INSERT INTO order_items(order_id,product_id,variant_id,product_name,unit_price,quantity) VALUES (1,7,1,'Guitar',50000,2),(2,7,1,'Guitar',100000,2),(3,7,1,'Guitar',50000,1)");
        var admin = browser("SHOP_OWNER"); var buyer = browser("CUSTOMER");
        String range = "?from=2042-02-01&to=2042-02-02";
        assertEquals(403, get(buyer, "/admin/dashboard" + range, "application/json").statusCode());
        var response = get(admin, "/admin/dashboard" + range, "application/json");
        assertEquals(200, response.statusCode(), response.body());
        var totals = json.readTree(response.body());
        assertEquals(300000, totals.get("revenue").asLong()); assertEquals(3, totals.get("orderCount").asLong());
        assertEquals(150000, totals.get("averageOrderValue").asLong()); assertEquals(1, totals.get("cancelledOrderCount").asLong());
        assertEquals(100.0 / 3, totals.get("cancellationRatePercent").asDouble(), 0.0001);
        var revenue = get(admin, "/admin/analytics/revenue" + range, "application/json");
        assertEquals(200, revenue.statusCode(), revenue.body());
        assertEquals(100000, json.readTree(revenue.body()).get("items").get(0).get("revenue").asLong());
        assertEquals(200000, json.readTree(revenue.body()).get("items").get(1).get("revenue").asLong());
        var top = get(admin, "/admin/analytics/top-products" + range, "application/json");
        assertEquals(200, top.statusCode(), top.body()); assertEquals(4, json.readTree(top.body()).get(0).get("quantity").asLong());
        var csv = get(admin, "/admin/analytics/revenue/export" + range, "text/csv");
        assertEquals(200, csv.statusCode()); assertTrue(csv.body().contains("2042-02-01,100000"));
        var raw = get(admin, "/admin/analytics/orders/export" + range, "text/csv");
        assertEquals(200, raw.statusCode());
        assertTrue(raw.body().contains("orderId,orderRef,createdAt,status,deliveryStatus,paymentMethod,totalVnd"));
        assertTrue(raw.body().contains(",\"PAID\",\"NONE\",\"CARD\",100000"));
        assertTrue(raw.body().contains(",\"CANCELLED\",\"NONE\",\"CARD\",50000"));
        assertEquals(403, get(buyer, "/admin/analytics/orders/export" + range, "text/csv").statusCode());
        assertEquals(400, get(admin, "/admin/analytics/orders/export?from=2042-02-03&to=2042-02-01", "text/csv").statusCode());
        assertEquals(400, get(admin, "/admin/analytics/revenue" + range + "&groupBy=bad", "application/json").statusCode());
        var openApi = get(admin, "/v3/api-docs", "application/json");
        assertEquals(200, openApi.statusCode(), openApi.body());
        assertTrue(json.readTree(openApi.body()).get("paths").has("/admin/analytics/revenue"));
        assertTrue(json.readTree(openApi.body()).get("paths").has("/admin/analytics/top-products"));
    }
}
