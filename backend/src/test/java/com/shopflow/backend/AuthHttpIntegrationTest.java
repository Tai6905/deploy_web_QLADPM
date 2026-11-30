package com.shopflow.backend;

import static org.junit.jupiter.api.Assertions.*;
import com.modernshopflow.catalog.CatalogApplication;
import com.shopflow.backend.service.AuthService;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(classes = CatalogApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.jpa.hibernate.ddl-auto=create-drop", "spring.datasource.url=jdbc:h2:mem:auth-http;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE", "debug=false"})
class AuthHttpIntegrationTest {
    @Value("${local.server.port}") int port;
    @Autowired AuthService auth;
    @Autowired tools.jackson.databind.ObjectMapper json;
    @Autowired com.shopflow.backend.repository.UserRepository users;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
    static final java.util.concurrent.atomic.AtomicLong orderIds = new java.util.concurrent.atomic.AtomicLong(1000);
    final String password = "Regression-test-2026!";

    @BeforeEach void historySchema() {
        new org.springframework.jdbc.datasource.init.ResourceDatabasePopulator(
                new org.springframework.core.io.ClassPathResource("db/migration/create_support_chat.sql")).execute(jdbc.getDataSource());
        new org.springframework.jdbc.datasource.init.ResourceDatabasePopulator(
                new org.springframework.core.io.ClassPathResource("db/migration/create_support_chat_media.sql")).execute(jdbc.getDataSource());
        new org.springframework.jdbc.datasource.init.ResourceDatabasePopulator(
                new org.springframework.core.io.ClassPathResource("db/migration/create_support_chat_reads.sql")).execute(jdbc.getDataSource());
        new org.springframework.jdbc.datasource.init.ResourceDatabasePopulator(
                new org.springframework.core.io.ClassPathResource("account-history-schema.sql")).execute(jdbc.getDataSource());
        new org.springframework.jdbc.datasource.init.ResourceDatabasePopulator(
                new org.springframework.core.io.ClassPathResource("storefront-schema.sql")).execute(jdbc.getDataSource());
        new org.springframework.jdbc.datasource.init.ResourceDatabasePopulator(
                new org.springframework.core.io.ClassPathResource("checkout-schema.sql")).execute(jdbc.getDataSource());
        new org.springframework.jdbc.datasource.init.ResourceDatabasePopulator(
                new org.springframework.core.io.ClassPathResource("db/migration/add_order_cancellations.sql")).execute(jdbc.getDataSource());
        new org.springframework.jdbc.datasource.init.ResourceDatabasePopulator(
                new org.springframework.core.io.ClassPathResource("db/migration/create_review_order_items_and_media.sql")).execute(jdbc.getDataSource());
        new org.springframework.jdbc.datasource.init.ResourceDatabasePopulator(
                new org.springframework.core.io.ClassPathResource("db/migration/create_user_profile_tables.sql"),
                new org.springframework.core.io.ClassPathResource("db/migration/integrate_backend_features.sql")).execute(jdbc.getDataSource());
    }
    com.shopflow.backend.entity.User user(String role) {
        var result = auth.registerUser(UUID.randomUUID() + "@example.invalid", password, "Regression " + role);
        result.setRole(role);
        return users.save(result);
    }
    long seedOrder(long customerId) {
        long id = orderIds.incrementAndGet();
        jdbc.update("INSERT INTO orders(id, order_ref, customer_id, customer_name, receiver_name, receiver_phone, address_line, city) VALUES (?, ?, ?, 'Test Customer', 'Receiver', '0900000000', 'Private address', 'Test city')",
                id, UUID.randomUUID(), customerId);
        jdbc.update("INSERT INTO order_items(order_id, product_id, variant_id, product_name, unit_price, quantity) VALUES (?, 1, 1, 'Regression Cup', 25000, 2)", id);
        jdbc.update("INSERT INTO payment_attempts(order_id, status) VALUES (?, 'SUCCESS')", id);
        return id;
    }

    HttpClient client() {
        return HttpClient.newBuilder().cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL)).build();
    }
    HttpResponse<String> request(HttpClient client, String path, String method, String body, String csrf) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Accept", "application/json").header("Content-Type", "application/json");
        if (csrf != null) builder.header("X-XSRF-TOKEN", csrf);
        return client.send(builder.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body)).build(),
                HttpResponse.BodyHandlers.ofString());
    }
    String csrf(HttpClient client) throws Exception {
        var response = request(client, "/api/auth/session", "GET", null, null);
        assertEquals(200, response.statusCode());
        var matcher = Pattern.compile("\"csrfToken\":\"([^\"]+)\"").matcher(response.body());
        assertTrue(matcher.find(), response.body());
        return matcher.group(1);
    }
    void login(HttpClient client, String email) throws Exception {
        var response = request(client, "/api/auth/login", "POST", "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}", null);
        assertEquals(200, response.statusCode(), response.body());
    }

    @Test void unifiedProfileUsesSessionIdentityAndCanonicalAccountFields() throws Exception {
        var customer=user("CUSTOMER"); var other=user("CUSTOMER");var buyer=client();login(buyer,customer.getEmail());
        String path="/users/"+customer.getId()+"/profile";
        assertEquals(403,request(buyer,"/users/"+other.getId()+"/profile","GET",null,null).statusCode());
        var saved=request(buyer,path,"PATCH","{\"displayName\":\"Updated buyer\",\"phone\":\"0901234567\",\"dateOfBirth\":\"2000-02-29\",\"avatarUrl\":\"https://example.invalid/avatar.png\"}",csrf(buyer));
        assertEquals(200,saved.statusCode(),saved.body());
        assertEquals("2000-02-29",json.readTree(saved.body()).get("dateOfBirth").asText());
        assertEquals("Updated buyer",json.readTree(request(buyer,"/api/account","GET",null,null).body()).get("displayName").asText());
        assertEquals(customer.getEmail(),json.readTree(saved.body()).get("email").asText());
        assertEquals(400,request(buyer,path,"PATCH","{\"dateOfBirth\":\"2099-01-01\"}",csrf(buyer)).statusCode());
        assertEquals(400,request(buyer,path,"PATCH","{\"avatarUrl\":\"javascript:alert(1)\"}",csrf(buyer)).statusCode());
        assertEquals(400,request(buyer,"/users/"+customer.getId()+"/change-password","POST","{\"currentPassword\":\"incorrect\",\"newPassword\":\"ValidPass123\",\"confirmPassword\":\"ValidPass123\"}",csrf(buyer)).statusCode());
    }

    @Test void unifiedSearchKeepsAdvancedFiltersAndPaginationPublic() throws Exception {
        long product=checkoutProduct();
        long category=jdbc.queryForObject("SELECT category_id FROM products WHERE id=?",Long.class,product);
        var guest=client();
        var suggestions=request(guest,"/search/autocomplete?q=Product&limit=5","GET",null,null);
        assertEquals(200,suggestions.statusCode(),suggestions.body());
        assertEquals(400,request(guest,"/search/autocomplete?q=Product&limit=-1","GET",null,null).statusCode());
        String filter="/products/filter?categoryIds="+category+"&minPrice=0&maxPrice=30000&inStock=true&size=1";
        var response=request(guest,filter,"GET",null,null);
        assertEquals(200,response.statusCode(),response.body());
        assertEquals(product,json.readTree(response.body()).get("items").get(0).get("id").asLong());
        var empty=request(guest,filter+"&page=99","GET",null,null);
        assertEquals(200,empty.statusCode(),empty.body());
        assertEquals(1,json.readTree(empty.body()).get("totalItems").asLong());
    }

    @Test void unifiedConversationsShareRoomsMessagesAndReadCursors() throws Exception {
        var customer=user("CUSTOMER");var outsider=user("CUSTOMER");var seller=user("SALES_STAFF");var warehouse=user("WAREHOUSE");
        var buyer=client();login(buyer,customer.getEmail());var other=client();login(other,outsider.getEmail());
        var support=client();login(support,seller.getEmail());var stock=client();login(stock,warehouse.getEmail());
        long foreign=seedOrder(outsider.getId());
        assertEquals(404,request(buyer,"/conversations","POST","{\"relatedOrderId\":"+foreign+"}",csrf(buyer)).statusCode());
        var opened=request(buyer,"/conversations","POST","{\"subject\":\"Support\",\"firstMessage\":{\"messageType\":\"TEXT\",\"content\":\"New shared chat\"}}",csrf(buyer));
        assertEquals(201,opened.statusCode(),opened.body());long room=json.readTree(opened.body()).get("id").asLong();
        String thread="/conversations/"+room+"/messages";
        assertEquals(403,request(other,thread,"GET",null,null).statusCode());
        assertEquals(403,request(buyer,"/conversations?isAdmin=true","GET",null,null).statusCode());
        assertEquals(403,request(stock,"/conversations","GET",null,null).statusCode());
        assertEquals(403,request(buyer,"/conversations/"+room+"/assign?adminId="+seller.getId(),"PATCH","{}",csrf(buyer)).statusCode());
        assertEquals(204,request(support,"/conversations/"+room+"/assign?adminId="+seller.getId(),"PATCH","{}",csrf(support)).statusCode());
        assertEquals(201,request(support,thread,"POST","{\"messageType\":\"TEXT\",\"content\":\"Staff reply\"}",csrf(support)).statusCode());
        var canonical=json.readTree(request(buyer,"/api/chat/rooms/"+room+"/messages","GET",null,null).body());
        assertEquals("Staff reply",canonical.get(canonical.size()-1).get("body").asText());
        assertEquals(1,json.readTree(request(buyer,"/api/chat/unread","GET",null,null).body()).get("count").asLong());
        assertEquals(200,request(buyer,thread,"GET",null,null).statusCode());
        assertEquals(0,json.readTree(request(buyer,"/api/chat/unread","GET",null,null).body()).get("count").asLong());
        assertEquals(204,request(support,"/conversations/"+room+"/resolve","PATCH","{}",csrf(support)).statusCode());
        assertEquals(200,request(buyer,"/api/chat/rooms/"+room+"/messages","POST","{\"body\":\"Reopen shared room\"}",csrf(buyer)).statusCode());
        assertFalse(jdbc.queryForObject("SELECT resolved FROM support_rooms WHERE id=?",Boolean.class,room));
    }

    @Test void unifiedReturnsUseExistingLineAccountingAndEnforceOwnership() throws Exception {
        var customer=user("CUSTOMER");var outsider=user("CUSTOMER");var owner=user("SHOP_OWNER");
        var buyer=client();login(buyer,customer.getEmail());var admin=client();login(admin,owner.getEmail());
        long order=seedOrder(customer.getId()),foreign=seedOrder(outsider.getId());
        jdbc.update("UPDATE orders SET delivery_status='DELIVERED' WHERE id IN (?,?)",order,foreign);
        assertEquals(404,request(buyer,"/return-requests","POST","{\"orderId\":"+foreign+",\"requestType\":\"RETURN\",\"reason\":\"Wrong item\"}",csrf(buyer)).statusCode());
        String payload="{\"orderId\":"+order+",\"requestType\":\"RETURN\",\"reason\":\"Wrong item\",\"attachmentUrls\":[\"https://example.invalid/proof.png\"]}";
        var created=request(buyer,"/return-requests","POST",payload,csrf(buyer));
        assertEquals(201,created.statusCode(),created.body());long id=json.readTree(created.body()).get("id").asLong();
        assertEquals("REQUESTED",jdbc.queryForObject("SELECT status FROM return_requests WHERE id=?",String.class,id));
        assertEquals(2,jdbc.queryForObject("SELECT quantity FROM return_request_items WHERE return_id=?",Integer.class,id));
        assertEquals(409,request(buyer,"/return-requests","POST",payload,csrf(buyer)).statusCode());
        String review="/admin/return-requests/"+id+"/review";
        assertEquals(403,request(buyer,review,"PATCH","{\"newStatus\":\"APPROVED\",\"restockable\":true}",csrf(buyer)).statusCode());
        assertEquals(200,request(admin,review,"PATCH","{\"newStatus\":\"APPROVED\",\"restockable\":true}",csrf(admin)).statusCode());
        assertEquals(200,request(admin,review,"PATCH","{\"newStatus\":\"RETURNING\"}",csrf(admin)).statusCode());
        assertEquals(400,request(admin,review,"PATCH","{\"newStatus\":\"COMPLETED\",\"refundAmount\":50001,\"refundMethod\":\"COD\"}",csrf(admin)).statusCode());
        assertEquals(200,request(admin,review,"PATCH","{\"newStatus\":\"COMPLETED\",\"refundAmount\":50000,\"refundMethod\":\"COD\"}",csrf(admin)).statusCode());
        assertEquals(409,request(buyer,"/return-requests","POST",payload,csrf(buyer)).statusCode());
        var detail=request(buyer,"/api/account/orders/"+order,"GET",null,null);
        assertEquals(0,json.readTree(detail.body()).get("returnableItems").get(0).get("returnableQuantity").asInt());
        assertEquals("SUCCESS",jdbc.queryForObject("SELECT status FROM payment_attempts WHERE order_id=?",String.class,order));
        long expired=seedOrder(customer.getId());
        jdbc.update("UPDATE orders SET delivery_status='DELIVERED',updated_at=? WHERE id=?",java.time.OffsetDateTime.now().minusDays(8),expired);
        assertEquals(409,request(buyer,"/return-requests","POST",payload.replace("\"orderId\":"+order,"\"orderId\":"+expired),csrf(buyer)).statusCode());
    }

    @Test void unifiedTrackingKeepsPaymentStateAndProtectsCustomerHistory() throws Exception {
        var customer=user("CUSTOMER");var outsider=user("CUSTOMER");var seller=user("SALES_STAFF");
        var buyer=client();login(buyer,customer.getEmail());var support=client();login(support,seller.getEmail());
        long order=seedOrder(customer.getId()),foreign=seedOrder(outsider.getId());
        var list=request(buyer,"/api/account/tracking-orders","GET",null,null);
        assertEquals(200,list.statusCode(),list.body());
        assertEquals(order,json.readTree(list.body()).get("items").get(0).get("id").asLong());
        assertEquals("CONFIRMED",json.readTree(list.body()).get("items").get(0).get("status").asText());
        assertEquals(404,request(buyer,"/api/account/tracking-orders/"+foreign,"GET",null,null).statusCode());
        assertEquals(403,request(buyer,"/api/tracking/orders/"+foreign,"GET",null,null).statusCode());
        var detail=request(support,"/api/tracking/orders/"+order,"GET",null,null);
        assertEquals(200,detail.statusCode(),detail.body());
        assertEquals("PAID",jdbc.queryForObject("SELECT status FROM orders WHERE id=?",String.class,order));
        assertEquals(403,request(buyer,"/notifications?userId="+outsider.getId(),"GET",null,null).statusCode());
    }

    @Test void instrumentFiltersApplyBeforePaginationAndRejectIncompatibleSpecifications() throws Exception {
        long first = checkoutProduct(), second = checkoutProduct(), third = checkoutProduct();
        long category = jdbc.queryForObject("SELECT category_id FROM products WHERE id=?", Long.class, first);
        jdbc.update("UPDATE products SET category_id=? WHERE id IN (?,?)", category, second, third);
        for (long product : new long[] { first, second, third }) {
            jdbc.update("INSERT INTO product_specifications VALUES(?,'instrumentType','guitar')", product);
            jdbc.update("INSERT INTO product_specifications VALUES(?,'stringCount',?)", product, product == third ? "12" : "6");
        }
        var guest = client();
        String query = "/products?size=1&categoryId=" + category + "&instrumentType=guitar&spec.stringCount=6";
        var response = request(guest, query, "GET", null, null);
        assertEquals(200, response.statusCode(), response.body());
        var body = json.readTree(response.body());
        assertEquals(2, body.get("totalItems").asInt());
        assertEquals(1, body.get("items").size());
        assertEquals("6", body.get("items").get(0).get("specifications").get("stringCount").asText());
        var emptyPage = request(guest, query + "&page=99", "GET", null, null);
        assertEquals(2, json.readTree(emptyPage.body()).get("totalItems").asInt());
        assertEquals(0, json.readTree(emptyPage.body()).get("items").size());
        assertEquals(400, request(guest, "/products?instrumentType=piano&spec.stringCount=6", "GET", null, null).statusCode());
        assertEquals(400, request(guest, "/products?instrumentType=guitar&spec.stringCount=999", "GET", null, null).statusCode());
        assertEquals(400, request(guest, "/products?spec.stringCount=6", "GET", null, null).statusCode());
        jdbc.update("UPDATE products SET is_deleted=true WHERE id=?", first);
        assertEquals(1, json.readTree(request(guest, query, "GET", null, null).body()).get("totalItems").asInt());
    }

    @Test void deliveredOrderReviewSupportsAttachmentsAndAverageRating() throws Exception {
        var customer = user("CUSTOMER"); var buyer = client(); login(buyer, customer.getEmail());
        var stranger = user("CUSTOMER"); var other = client(); login(other, stranger.getEmail());
        long product = checkoutProduct(); long order = seedOrder(customer.getId());
        jdbc.update("UPDATE order_items SET product_id=? WHERE order_id=?", product, order);
        long item = jdbc.queryForObject("SELECT id FROM order_items WHERE order_id=?", Long.class, order);
        String path = "/products/" + product + "/reviews";
        String body = "{\"orderItemId\":" + item + ",\"rating\":5,\"comment\":\"Âm thanh hay\"}";
        assertEquals(409, request(buyer, path, "POST", body, csrf(buyer)).statusCode());
        jdbc.update("UPDATE orders SET delivery_status='DELIVERED' WHERE id=?", order);
        assertEquals(409, request(other, path, "POST", body, csrf(other)).statusCode());
        assertEquals(400, request(buyer, path, "POST", body.replace("\"rating\":5", "\"rating\":0"), csrf(buyer)).statusCode());
        var created = request(buyer, path, "POST", body, csrf(buyer));
        assertEquals(201, created.statusCode(), created.body());
        long review = json.readTree(created.body()).get("id").asLong();
        var duplicate = request(buyer, path, "POST", body, csrf(buyer));
        assertEquals(409, duplicate.statusCode());
        assertEquals("REVIEW_ALREADY_EXISTS", json.readTree(duplicate.body()).get("code").asText());
        var detail = request(client(), "/products/" + product, "GET", null, null);
        assertEquals(5.0, json.readTree(detail.body()).get("averageRating").asDouble());
        assertEquals(200, request(buyer, path, "PUT", "{\"rating\":4,\"comment\":\"Cập nhật\"}", csrf(buyer)).statusCode());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM product_reviews WHERE product_id=? AND user_id=?", Integer.class, product, customer.getId()));
        assertEquals(4.0, json.readTree(request(client(), "/products/" + product, "GET", null, null).body()).get("averageRating").asDouble());
        String mediaPath = path + "/" + review + "/media";
        byte[] png = java.util.Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jRZkAAAAASUVORK5CYII=");
        var invalid = HttpRequest.newBuilder(URI.create("http://localhost:" + port + mediaPath))
                .header("Content-Type", "image/png").header("X-XSRF-TOKEN", csrf(buyer))
                .POST(HttpRequest.BodyPublishers.ofByteArray(new byte[20])).build();
        assertEquals(400, buyer.send(invalid, HttpResponse.BodyHandlers.ofString()).statusCode());
        var unauthorizedUpload = HttpRequest.newBuilder(URI.create("http://localhost:" + port + mediaPath))
                .header("Content-Type", "image/png").header("X-XSRF-TOKEN", csrf(other))
                .POST(HttpRequest.BodyPublishers.ofByteArray(png)).build();
        assertEquals(404, other.send(unauthorizedUpload, HttpResponse.BodyHandlers.ofString()).statusCode());
        var upload = HttpRequest.newBuilder(URI.create("http://localhost:" + port + mediaPath))
                .header("Content-Type", "image/png").header("X-XSRF-TOKEN", csrf(buyer))
                .POST(HttpRequest.BodyPublishers.ofByteArray(png)).build();
        var uploaded = buyer.send(upload, HttpResponse.BodyHandlers.ofString());
        assertEquals(201, uploaded.statusCode(), uploaded.body());
        assertEquals(201, buyer.send(upload, HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(201, buyer.send(upload, HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(409, buyer.send(upload, HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(3, json.readTree(request(client(), mediaPath, "GET", null, null).body()).size());
        String url = json.readTree(uploaded.body()).get("url").asText();
        var download = HttpRequest.newBuilder(URI.create("http://localhost:" + port + url)).GET().build();
        var file = client().send(download, HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200, file.statusCode()); assertArrayEquals(png, file.body());
        assertEquals(404, request(other, url, "DELETE", null, csrf(other)).statusCode());
        assertEquals(204, request(buyer, url, "DELETE", null, csrf(buyer)).statusCode());
        assertEquals(404, client().send(download, HttpResponse.BodyHandlers.discarding()).statusCode());
    }

    @Test void ownerCanSaveInstrumentSpecificationsButCustomerCannotAndOlderClientsPreserveThem() throws Exception {
        long product = checkoutProduct();
        var owner = user("SHOP_OWNER"); var ownerClient = client(); login(ownerClient, owner.getEmail());
        String token = csrf(ownerClient), path = "/products/" + product + "/content";
        String valid = "{\"description\":\"Violin\",\"imageUrls\":[],\"specifications\":{\"instrumentType\":\"violin\",\"violinSize\":\"1/2\"}}";
        var response = request(ownerClient, path, "PUT", valid, token);
        assertEquals(200, response.statusCode(), response.body());
        assertEquals("1/2", json.readTree(response.body()).get("specifications").get("violinSize").asText());
        assertFalse(json.readTree(response.body()).has("costPrice"));
        assertEquals(200, request(ownerClient, path, "PUT", "{\"description\":\"Updated\",\"imageUrls\":[]}", token).statusCode());
        assertEquals("1/2", json.readTree(request(client(), "/products/" + product, "GET", null, null).body()).get("specifications").get("violinSize").asText());
        assertEquals(400, request(ownerClient, path, "PUT", valid.replace("1/2", "invalid"), token).statusCode());
        assertEquals("Updated", jdbc.queryForObject("SELECT description FROM products WHERE id=?", String.class, product));
        var customer = user("CUSTOMER"); var customerClient = client(); login(customerClient, customer.getEmail());
        assertEquals(403, request(customerClient, path, "PUT", valid, csrf(customerClient)).statusCode());
        assertEquals(200, request(ownerClient, path, "PUT", "{\"imageUrls\":[],\"specifications\":{}}", token).statusCode());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM product_specifications WHERE product_id=?", Integer.class, product));
    }
    @Test void ownerManagesCustomersAndRevokesBlockedSessions() throws Exception {
        var owner = user("SHOP_OWNER"); var customer = user("CUSTOMER"); var staff = user("WAREHOUSE");
        var admin = client(); var buyer = client(); var warehouse = client();
        login(admin, owner.getEmail()); login(buyer, customer.getEmail()); login(warehouse, staff.getEmail());
        String url = "/admin/customers/" + customer.getId();
        assertEquals(401, request(client(), "/admin/customers", "GET", null, null).statusCode());
        assertEquals(403, request(warehouse, "/admin/customers", "GET", null, null).statusCode());
        var list = request(admin, "/admin/customers?q=" + customer.getEmail(), "GET", null, null);
        assertEquals(200, list.statusCode(), list.body());
        assertEquals(customer.getId().longValue(), json.readTree(list.body()).get("items").get(0).get("userId").asLong());
        assertFalse(list.body().contains("password"));
        long customerOrder = seedOrder(customer.getId());
        var detail = request(admin, url, "GET", null, null);
        assertEquals(200, detail.statusCode(), detail.body());
        assertEquals(50000, json.readTree(detail.body()).get("metrics").get("totalSpent").asLong());
        assertEquals(customerOrder, json.readTree(detail.body()).get("recentOrders").get(0).get("orderId").asLong());
        assertEquals(404, request(admin, "/admin/customers/" + owner.getId(), "GET", null, null).statusCode());
        assertEquals(400, request(admin, url + "/status", "PATCH", "{}", csrf(admin)).statusCode());
        assertEquals(200, request(admin, url + "/status", "PATCH", "{\"active\":false}", csrf(admin)).statusCode());
        assertEquals(401, request(buyer, "/api/auth/session", "GET", null, null).statusCode());
        assertNotEquals(200, request(client(), "/api/auth/login", "POST", "{\"email\":\"" + customer.getEmail() + "\",\"password\":\"" + password + "\"}", null).statusCode());
        assertEquals(200, request(admin, url + "/status", "PATCH", "{\"active\":true}", csrf(admin)).statusCode());
        login(client(), customer.getEmail());
    }


    long checkoutProduct() {
        String tag=UUID.randomUUID().toString();
        jdbc.update("INSERT INTO categories(name,slug) VALUES('Checkout',?)",tag);
        long category=jdbc.queryForObject("SELECT id FROM categories WHERE slug=?",Long.class,tag);
        jdbc.update("INSERT INTO products(category_id,sku,name,slug,list_price) VALUES(?,?,'Checkout cup',?,25000)",category,tag,tag);
        long product=jdbc.queryForObject("SELECT id FROM products WHERE sku=?",Long.class,tag);
        jdbc.update("INSERT INTO product_variants(product_id) VALUES(?)",product);
        long variant=jdbc.queryForObject("SELECT id FROM product_variants WHERE product_id=?",Long.class,product);
        jdbc.update("INSERT INTO inventory_items(variant_id,quantity) VALUES(?,10)",variant);
        return product;
    }
    String checkoutVoucher(String type,int value,int maximum,int minimum) {
        String code="TEST-"+UUID.randomUUID();
        jdbc.update("INSERT INTO vouchers(code,title,discount_type,discount_value,max_discount_amount,min_order_value,max_usages_total,max_usages_per_user,valid_from,valid_to) VALUES(?,'Test offer',?,?,?,?,10,1,?,?)",code,type,value,maximum,minimum,java.time.OffsetDateTime.now().minusDays(1),java.time.OffsetDateTime.now().plusDays(1));
        return code;
    }
    String checkoutBody(long product,String code,String key,String method,long expected) throws Exception {
        return json.writeValueAsString(java.util.Map.of("shippingAddress",java.util.Map.of("receiverName","Test receiver","phone","0901234567","addressLine","12 Test street","district","Test district","city","Test city"),"paymentMethod",method,"items",java.util.List.of(java.util.Map.of("productId",product,"quantity",2)),"voucherCode",code,"checkoutKey",key,"saveAddress",true,"makeDefault",true,"expectedTotal",expected));
    }
    long cancellationOrder(HttpClient browser,long product,String method,String voucher,long total) throws Exception {
        var response=request(browser,"/api/checkout/orders","POST",checkoutBody(product,voucher,UUID.randomUUID().toString(),method,total),csrf(browser));
        assertEquals(200,response.statusCode(),response.body());
        return json.readTree(response.body()).get("id").asLong();
    }
    HttpResponse<String> cancelMine(HttpClient browser,long id,String reason) throws Exception {
        return request(browser,"/api/account/orders/"+id+"/cancel","POST",json.writeValueAsString(java.util.Map.of("reason",reason)),csrf(browser));
    }
    long reservation(long product) {
        return jdbc.queryForObject("SELECT reserved_quantity FROM inventory_items WHERE variant_id=(SELECT id FROM product_variants WHERE product_id=?)",Long.class,product);
    }
    @Test void cancellationReleasesCardHoldAndVoucherOnlyOnceAndKeepsOriginalAudit() throws Exception {
        var customer=user("CUSTOMER");var browser=client();login(browser,customer.getEmail());
        long product=checkoutProduct();String voucher=checkoutVoucher("FIXED_AMOUNT",5000,5000,0);
        long order=cancellationOrder(browser,product,"CARD",voucher,45000);
        assertEquals(400,cancelMine(browser,order,"  ").statusCode());
        var cancelled=cancelMine(browser,order,"Ordered twice");assertEquals(200,cancelled.statusCode(),cancelled.body());
        var body=json.readTree(cancelled.body());assertEquals("CANCELLED",body.get("status").asText());
        assertEquals("NOT_CHARGED",body.get("cancellation").get("paymentOutcome").asText());
        var repeated=cancelMine(browser,order,"Different reason");assertEquals(200,repeated.statusCode());
        assertEquals(body.get("cancellation"),json.readTree(repeated.body()).get("cancellation"));
        assertEquals("RELEASED",jdbc.queryForObject("SELECT status FROM stock_holds WHERE order_id=?",String.class,order));
        assertEquals("CANCELLED",jdbc.queryForObject("SELECT status FROM payment_attempts WHERE order_id=?",String.class,order));
        assertEquals(0,reservation(product));
        assertEquals(0,jdbc.queryForObject("SELECT current_usage_count FROM vouchers WHERE code=?",Integer.class,voucher));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM voucher_usages WHERE order_id=?",Integer.class,order));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM stock_movements WHERE reference_id=? AND movement_type='ORDER_CANCELLED_RELEASE'",Integer.class,order));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM order_cancellations WHERE order_id=?",Integer.class,order));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE order_id=?",Integer.class,order));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM order_status_history WHERE order_id=? AND new_status='CANCELLED'",Integer.class,order));
        String reference=body.get("orderRef").asText();
        assertEquals(409,request(browser,"/orders/"+reference+"/payments","POST","{\"result\":\"SUCCESS\"}",csrf(browser)).statusCode());
    }
    @Test void cancellingPreparingCodReleasesReservedStockAndPreventsFurtherDelivery() throws Exception {
        var customer=user("CUSTOMER");var browser=client();login(browser,customer.getEmail());
        var staff=user("SALES_STAFF");var operator=client();login(operator,staff.getEmail());
        long product=checkoutProduct(),order=cancellationOrder(browser,product,"COD","",50000);
        assertEquals(2,reservation(product));
        assertEquals(200,request(operator,"/orders/"+order+"/delivery","PATCH","{\"toStatus\":\"PREPARING\"}",csrf(operator)).statusCode());
        var response=cancelMine(browser,order,"Changed my mind");assertEquals(200,response.statusCode(),response.body());
        assertEquals(0,reservation(product));
        assertEquals(10,jdbc.queryForObject("SELECT quantity FROM inventory_items WHERE variant_id=(SELECT id FROM product_variants WHERE product_id=?)",Integer.class,product));
        assertEquals(409,request(operator,"/orders/"+order+"/delivery","PATCH","{\"toStatus\":\"SHIPPED\"}",csrf(operator)).statusCode());
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM orders WHERE id=? AND (status='PAID' OR (status='PENDING_PAYMENT' AND payment_method='COD'))",Integer.class,order));
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE order_id=?",Integer.class,order));
    }
    @Test void paidCardAndBankOrdersGetSimulatedRefundWithoutChangingOriginalChargeTimestamp() throws Exception {
        var customer=user("CUSTOMER");var browser=client();login(browser,customer.getEmail());
        for(String method:java.util.List.of("CARD","BANK_TRANSFER")) {
            long product=checkoutProduct(),order=cancellationOrder(browser,product,method,"",50000);
            String reference=jdbc.queryForObject("SELECT order_ref FROM orders WHERE id=?",String.class,order);
            var paid=request(browser,"/orders/"+reference+"/payments","POST","{\"result\":\"SUCCESS\"}",csrf(browser));assertEquals(200,paid.statusCode(),paid.body());
            var charged=jdbc.queryForObject("SELECT paid_at FROM payment_attempts WHERE order_id=?",java.time.OffsetDateTime.class,order);
            assertEquals(2,reservation(product));
            var response=cancelMine(browser,order,"Choose another instrument");assertEquals(200,response.statusCode(),response.body());
            assertEquals(50000,json.readTree(response.body()).get("cancellation").get("refundAmount").asLong());
            assertEquals("SIMULATED_REFUND",json.readTree(response.body()).get("cancellation").get("paymentOutcome").asText());
            assertEquals("REFUNDED",jdbc.queryForObject("SELECT status FROM payment_attempts WHERE order_id=?",String.class,order));
            assertEquals(charged,jdbc.queryForObject("SELECT paid_at FROM payment_attempts WHERE order_id=?",java.time.OffsetDateTime.class,order));
            assertEquals(0,reservation(product));
            assertEquals(200,cancelMine(browser,order,"Retry cancellation").statusCode());
        }
    }
    @Test void cancellationEnforcesOwnershipAndStaffPermissions() throws Exception {
        var customer=user("CUSTOMER");var browser=client();login(browser,customer.getEmail());
        long product=checkoutProduct(),order=cancellationOrder(browser,product,"COD","",50000);
        var other=user("CUSTOMER");var stranger=client();login(stranger,other.getEmail());
        assertEquals(404,cancelMine(stranger,order,"Not my order").statusCode());
        assertEquals(403,request(stranger,"/orders/"+order+"/cancel","POST","{\"reason\":\"No\"}",csrf(stranger)).statusCode());
        var warehouse=user("WAREHOUSE");var warehouseBrowser=client();login(warehouseBrowser,warehouse.getEmail());
        assertEquals(403,request(warehouseBrowser,"/orders/"+order+"/cancel","POST","{\"reason\":\"No\"}",csrf(warehouseBrowser)).statusCode());
        var guest=client();assertEquals(401,request(guest,"/api/account/orders/"+order+"/cancel","POST","{\"reason\":\"No\"}",csrf(guest)).statusCode());
        assertEquals(2,reservation(product));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM order_cancellations WHERE order_id=?",Integer.class,order));
    }
    @Test void shippedAndDeliveredOrdersCannotBeCancelled() throws Exception {
        var customer=user("CUSTOMER");var browser=client();login(browser,customer.getEmail());
        var owner=user("SHOP_OWNER");var operator=client();login(operator,owner.getEmail());
        long product=checkoutProduct(),order=cancellationOrder(browser,product,"COD","",50000);
        for(String status:java.util.List.of("PREPARING","SHIPPED","DELIVERED")) {
            assertEquals(200,request(operator,"/orders/"+order+"/delivery","PATCH","{\"toStatus\":\""+status+"\"}",csrf(operator)).statusCode());
            if(!status.equals("PREPARING")) assertEquals(409,cancelMine(browser,order,"Too late").statusCode());
        }
        assertEquals("PAID",jdbc.queryForObject("SELECT status FROM orders WHERE id=?",String.class,order));
        assertEquals("SUCCESS",jdbc.queryForObject("SELECT status FROM payment_attempts WHERE order_id=?",String.class,order));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM order_cancellations WHERE order_id=?",Integer.class,order));
        assertEquals(8,jdbc.queryForObject("SELECT quantity FROM inventory_items WHERE variant_id=(SELECT id FROM product_variants WHERE product_id=?)",Integer.class,product));
    }
    @Test void staffCanCancelAndCancelledHistoryIsFilteredAndPrivate() throws Exception {
        var customer=user("CUSTOMER");var browser=client();login(browser,customer.getEmail());
        long product=checkoutProduct(),order=cancellationOrder(browser,product,"COD","",50000);
        var staff=user("SALES_STAFF");var operator=client();login(operator,staff.getEmail());
        var response=request(operator,"/orders/"+order+"/cancel","POST","{\"reason\":\"Customer requested by phone\"}",csrf(operator));
        assertEquals(200,response.statusCode(),response.body());assertEquals("STAFF",json.readTree(response.body()).get("cancellation").get("actorKind").asText());
        String filter="?status=CANCELLED&q=SF-"+order+"&size=1";
        var history=request(operator,"/orders"+filter,"GET",null,null);assertEquals(200,history.statusCode(),history.body());
        assertEquals(1,json.readTree(history.body()).get("totalItems").asInt());
        assertEquals("Customer requested by phone",json.readTree(history.body()).get("items").get(0).get("cancellation").get("reason").asText());
        assertEquals(1,json.readTree(request(browser,"/api/account/orders"+filter,"GET",null,null).body()).get("totalItems").asInt());
        var other=user("CUSTOMER");var stranger=client();login(stranger,other.getEmail());
        assertEquals(0,json.readTree(request(stranger,"/api/account/orders"+filter,"GET",null,null).body()).get("totalItems").asInt());
        assertEquals(403,request(stranger,"/orders/"+order,"GET",null,null).statusCode());
        assertEquals(400,request(operator,"/orders?status=unknown","GET",null,null).statusCode());
    }
    @Test void concurrentCancellationRequestsReleaseCommittedStockExactlyOnce() throws Exception {
        var customer=user("CUSTOMER");var browser=client();login(browser,customer.getEmail());
        long product=checkoutProduct(),order=cancellationOrder(browser,product,"COD","",50000);
        var input=HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/api/account/orders/"+order+"/cancel"))
                .header("Content-Type","application/json").header("X-XSRF-TOKEN",csrf(browser)).POST(HttpRequest.BodyPublishers.ofString("{\"reason\":\"Ordered twice\"}")).build();
        var first=browser.sendAsync(input,HttpResponse.BodyHandlers.ofString());var second=browser.sendAsync(input,HttpResponse.BodyHandlers.ofString());
        var a=first.get();var b=second.get();assertEquals(200,a.statusCode(),a.body());assertEquals(200,b.statusCode(),b.body());
        assertEquals(0,reservation(product));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM order_cancellations WHERE order_id=?",Integer.class,order));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM stock_movements WHERE reference_id=? AND movement_type='ORDER_CANCELLED_RELEASE'",Integer.class,order));
    }

    @Test void failedInventoryReleaseRollsBackEarlierVariantUpdatesAndCancellationAudit() throws Exception {
        var customer=user("CUSTOMER");var browser=client();login(browser,customer.getEmail());
        long first=checkoutProduct(),second=checkoutProduct();
        String input="""
                {"shippingAddress":{"receiverName":"Test receiver","phone":"0901234567","addressLine":"12 Test street","city":"Test city"},
                "paymentMethod":"COD","items":[{"productId":%d,"quantity":2},{"productId":%d,"quantity":2}],
                "checkoutKey":"%s","expectedTotal":100000,"saveAddress":false,"makeDefault":false}
                """.formatted(first,second,UUID.randomUUID());
        var placed=request(browser,"/api/checkout/orders","POST",input,csrf(browser));assertEquals(200,placed.statusCode(),placed.body());
        long order=json.readTree(placed.body()).get("id").asLong();
        jdbc.update("UPDATE inventory_items SET reserved_quantity=0 WHERE variant_id=(SELECT id FROM product_variants WHERE product_id=?)",second);
        assertEquals(409,cancelMine(browser,order,"Test atomic cancellation").statusCode());
        assertEquals(2,reservation(first));
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM stock_holds WHERE order_id=? AND status='COMMITTED'",Integer.class,order));
        assertEquals("PENDING_PAYMENT",jdbc.queryForObject("SELECT status FROM orders WHERE id=?",String.class,order));
        assertEquals("PENDING",jdbc.queryForObject("SELECT status FROM payment_attempts WHERE order_id=?",String.class,order));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM order_cancellations WHERE order_id=?",Integer.class,order));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM stock_movements WHERE reference_id=? AND movement_type='ORDER_CANCELLED_RELEASE'",Integer.class,order));
    }

    @Test void missingCommittedHoldCannotSilentlyLeaveReservedInventoryAfterCancellation() throws Exception {
        var customer=user("CUSTOMER");var browser=client();login(browser,customer.getEmail());
        long product=checkoutProduct(),order=cancellationOrder(browser,product,"COD","",50000);
        jdbc.update("UPDATE stock_holds SET status='RELEASED' WHERE order_id=?",order);
        assertEquals(409,cancelMine(browser,order,"Try cancellation").statusCode());
        assertEquals(2,reservation(product));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM order_cancellations WHERE order_id=?",Integer.class,order));
    }
    @Test void explicitlyCancellingFailedPaymentPreservesTheOriginalFailureAndDoesNotReleaseTwice() throws Exception {
        var customer=user("CUSTOMER");var browser=client();login(browser,customer.getEmail());
        long product=checkoutProduct(),order=cancellationOrder(browser,product,"CARD","",50000);
        String reference=jdbc.queryForObject("SELECT order_ref FROM orders WHERE id=?",String.class,order);
        assertEquals(200,request(browser,"/orders/"+reference+"/payments","POST","{\"result\":\"FAILED\",\"failureReason\":\"Declined\"}",csrf(browser)).statusCode());
        var response=cancelMine(browser,order,"Do not retry this order");assertEquals(200,response.statusCode(),response.body());
        assertEquals("CANCELLED",json.readTree(response.body()).get("status").asText());
        assertEquals("FAILED",jdbc.queryForObject("SELECT status FROM payment_attempts WHERE order_id=?",String.class,order));
        assertEquals("Declined",jdbc.queryForObject("SELECT failure_reason FROM payment_attempts WHERE order_id=?",String.class,order));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM stock_movements WHERE reference_id=? AND movement_type='ORDER_CANCELLED_RELEASE'",Integer.class,order));
        assertEquals(0,reservation(product));
    }

    @Test void savedAddressesArePrivateAndHaveOneDefault() throws Exception {
        var first=user("CUSTOMER");var second=user("CUSTOMER");var a=client();var b=client();login(a,first.getEmail());login(b,second.getEmail());
        String input="{\"shippingAddress\":{\"receiverName\":\"Receiver\",\"phone\":\"0901234567\",\"addressLine\":\"12 Test street\",\"city\":\"Test city\"},\"makeDefault\":true}";
        var added=request(a,"/api/account/addresses","POST",input,csrf(a));assertEquals(200,added.statusCode(),added.body());
        long id=json.readTree(added.body()).get("id").asLong();
        assertEquals("[]",request(b,"/api/account/addresses","GET",null,null).body());
        assertEquals(404,request(b,"/api/account/addresses/"+id,"PUT",input,csrf(b)).statusCode());
        assertEquals(404,request(b,"/api/account/addresses/"+id,"DELETE",null,csrf(b)).statusCode());
        var newer=request(a,"/api/account/addresses","POST",input.replace("12 Test street","34 Other street"),csrf(a));assertEquals(200,newer.statusCode());
        long next=json.readTree(newer.body()).get("id").asLong();
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM user_addresses WHERE user_id=? AND is_default=TRUE",Integer.class,first.getId()));
        assertEquals(200,request(a,"/api/account/addresses/"+next,"DELETE",null,csrf(a)).statusCode());
        assertTrue(jdbc.queryForObject("SELECT is_default FROM user_addresses WHERE id=?",Boolean.class,id));
    }
    @Test void checkoutValidatesVoucherPreventsDuplicatesAndCollectsCodOnlyAtDelivery() throws Exception {
        var customer=user("CUSTOMER");var browser=client();login(browser,customer.getEmail());
        long product=checkoutProduct();String voucher=checkoutVoucher("PERCENTAGE",10,3000,40000),key=UUID.randomUUID().toString();
        String quote=json.writeValueAsString(java.util.Map.of("items",java.util.List.of(java.util.Map.of("productId",product,"quantity",2)),"voucherCode",voucher));
        var price=request(browser,"/api/checkout/quote","POST",quote,csrf(browser));assertEquals(200,price.statusCode(),price.body());assertTrue(price.body().contains("\"totalAmount\":47000"));
        assertEquals(409,request(browser,"/api/checkout/orders","POST",checkoutBody(product,voucher,key,"COD",1),csrf(browser)).statusCode());
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM orders WHERE checkout_key=?",Integer.class,UUID.fromString(key)));
        String body=checkoutBody(product,voucher,key,"COD",47000);
        var placed=request(browser,"/api/checkout/orders","POST",body,csrf(browser));assertEquals(200,placed.statusCode(),placed.body());
        var result=json.readTree(placed.body());long order=result.get("id").asLong();String reference=result.get("orderRef").asText();
        assertEquals("PENDING_PAYMENT",result.get("status").asText());
        assertEquals(placed.body(),request(browser,"/api/checkout/orders","POST",body,csrf(browser)).body());
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM user_addresses WHERE user_id=?",Integer.class,customer.getId()));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM voucher_usages WHERE order_id=?",Integer.class,order));
        assertEquals(2,jdbc.queryForObject("SELECT reserved_quantity FROM inventory_items WHERE variant_id IN (SELECT id FROM product_variants WHERE product_id=?)",Integer.class,product));
        assertEquals(409,request(browser,"/orders/"+reference+"/payments","POST","{\"result\":\"SUCCESS\"}",csrf(browser)).statusCode());
        assertEquals(409,request(browser,"/api/checkout/orders","POST",body.replace("12 Test street","Different address"),csrf(browser)).statusCode());
        assertEquals(400,request(browser,"/api/checkout/orders","POST",checkoutBody(product,voucher,UUID.randomUUID().toString(),"COD",47000),csrf(browser)).statusCode());
        var warehouse=user("WAREHOUSE");var staff=client();login(staff,warehouse.getEmail());
        for(String state:java.util.List.of("PREPARING","SHIPPED","DELIVERED")) {var delivery=request(staff,"/orders/"+order+"/delivery","PATCH","{\"toStatus\":\""+state+"\"}",csrf(staff));assertEquals(200,delivery.statusCode(),delivery.body());}
        assertEquals("PAID",jdbc.queryForObject("SELECT status FROM orders WHERE id=?",String.class,order));
        assertEquals("SUCCESS",jdbc.queryForObject("SELECT status FROM payment_attempts WHERE order_id=?",String.class,order));
        assertEquals(8,jdbc.queryForObject("SELECT quantity FROM inventory_items WHERE variant_id IN (SELECT id FROM product_variants WHERE product_id=?)",Integer.class,product));
        assertEquals(409,request(staff,"/orders/"+order+"/delivery","PATCH","{\"toStatus\":\"DELIVERED\"}",csrf(staff)).statusCode());
    }
    @Test void failedTransferReleasesVoucherButKeepsOrderDiscountSnapshot() throws Exception {
        var customer=user("CUSTOMER");var browser=client();login(browser,customer.getEmail());
        long product=checkoutProduct();String voucher=checkoutVoucher("FIXED_AMOUNT",1000,1000,0);
        var placed=request(browser,"/api/checkout/orders","POST",checkoutBody(product,voucher,UUID.randomUUID().toString(),"BANK_TRANSFER",49000),csrf(browser));assertEquals(200,placed.statusCode(),placed.body());
        var result=json.readTree(placed.body());long order=result.get("id").asLong();
        var failed=request(browser,"/orders/"+result.get("orderRef").asText()+"/payments","POST","{\"result\":\"FAILED\",\"failureReason\":\"Simulation failed\"}",csrf(browser));assertEquals(200,failed.statusCode(),failed.body());
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM voucher_usages WHERE order_id=?",Integer.class,order));
        assertEquals(0,jdbc.queryForObject("SELECT current_usage_count FROM vouchers WHERE code=?",Integer.class,voucher));
        assertEquals(1000,jdbc.queryForObject("SELECT discount_amount FROM orders WHERE id=?",Integer.class,order));
        assertEquals(200,request(browser,"/api/checkout/orders","POST",checkoutBody(product,voucher,UUID.randomUUID().toString(),"CARD",49000),csrf(browser)).statusCode());
    }
    @Test void registrationLoginSessionAndRawCsrfLogout() throws Exception {
        var client = client();
        String email = UUID.randomUUID() + "@example.invalid";
        var registered = request(client, "/api/auth/register", "POST", "{\"email\":\"" + email + "\",\"password\":\"" + password + "\",\"displayName\":\"Regression\"}", null);
        assertEquals(201, registered.statusCode());
        login(client, email);
        assertTrue(request(client, "/api/auth/session", "GET", null, null).body().contains("\"authenticated\":true"));
        assertEquals(403, request(client, "/api/auth/logout", "POST", null, null).statusCode());
        assertEquals(204, request(client, "/api/auth/logout", "POST", null, csrf(client)).statusCode());
        assertTrue(request(client, "/api/auth/session", "GET", null, null).body().contains("\"authenticated\":false"));
    }
    @Test void secondLoginExpiresFirstSession() throws Exception {
        String email = UUID.randomUUID() + "@example.invalid";
        auth.registerUser(email, password, "Concurrent test");
        var first = client(); var second = client();
        login(first, email); login(second, email);
        assertEquals(401, request(first, "/api/auth/session", "GET", null, null).statusCode());
        assertTrue(request(second, "/api/auth/session", "GET", null, null).body().contains("\"authenticated\":true"));
    }
    @Test void warehouseCannotReadOwnerOnlyEligibleOrders() throws Exception {
        String email = UUID.randomUUID() + "@example.invalid";
        auth.createWarehouseEmployee(email, password, "Warehouse test");
        var client = client(); login(client, email);
        assertEquals(403, request(client, "/returns/orders", "GET", null, null).statusCode());
        assertEquals(403, request(client, "/api/employees", "POST", "{}", csrf(client)).statusCode());
    }
    @Test void corsAllowsConfiguredOriginAndRejectsUnknownOrigin() throws Exception {
        for (String origin : new String[]{"http://localhost:5173", "https://deploy-web-qladpm.vercel.app", "https://untrusted.invalid"}) {
            var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/products"))
                    .header("Origin", origin).header("Access-Control-Request-Method", "GET").method("OPTIONS", HttpRequest.BodyPublishers.noBody()).build();
            var response = client().send(request, HttpResponse.BodyHandlers.ofString());
            assertEquals(origin.equals("https://untrusted.invalid") ? 403 : 200, response.statusCode());
            if (response.statusCode() == 200) assertEquals(origin, response.headers().firstValue("Access-Control-Allow-Origin").orElseThrow());
        }
    }
    @Test void registrationAllowsFrontendOriginAndBlocksAnUntrustedOrigin() throws Exception {
        String origin = "https://deploy-web-qladpm.vercel.app";
        var endpoint = URI.create("http://localhost:" + port + "/api/auth/register");
        var preflight = HttpRequest.newBuilder(endpoint).header("Origin", origin)
                .header("Access-Control-Request-Method", "POST").header("Access-Control-Request-Headers", "content-type")
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody()).build();
        var allowed = client().send(preflight, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, allowed.statusCode(), allowed.body());
        assertEquals(origin, allowed.headers().firstValue("Access-Control-Allow-Origin").orElseThrow());
        assertEquals("true", allowed.headers().firstValue("Access-Control-Allow-Credentials").orElseThrow());
        String email = UUID.randomUUID() + "@example.invalid";
        String body = "{\"email\":\"" + email + "\",\"password\":\"" + password + "\",\"displayName\":\"CORS regression\"}";
        for (String source : new String[]{"https://untrusted.invalid", origin}) {
            var request = HttpRequest.newBuilder(endpoint).header("Origin", source).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            var response = client().send(request, HttpResponse.BodyHandlers.ofString());
            assertEquals(source.equals(origin) ? 201 : 403, response.statusCode(), response.body());
            if (!source.equals(origin)) assertTrue(users.findByEmail(email).isEmpty());
            else assertEquals(origin, response.headers().firstValue("Access-Control-Allow-Origin").orElseThrow());
        }
    }
    @Test void swaggerAndAnonymousSessionArePublic() throws Exception {
        assertEquals(200, request(client(), "/swagger-ui/index.html", "GET", null, null).statusCode());
        assertEquals(401, request(client(), "/orders", "GET", null, null).statusCode());
        assertEquals(200, request(client(), "/api/auth/session", "GET", null, null).statusCode());
    }
    @Test void storefrontSupportsGalleryReviewsAndServerFilters() throws Exception {
        var owner = user("SHOP_OWNER"); var ownerClient = client(); login(ownerClient, owner.getEmail());
        String tag = UUID.randomUUID().toString();
        var category = request(ownerClient, "/categories", "POST", "{\"name\":\"Test\",\"slug\":\"" + tag + "\"}", csrf(ownerClient));
        assertEquals(201, category.statusCode(), category.body());
        long categoryId = jdbc.queryForObject("SELECT id FROM categories WHERE slug=?", Long.class, tag);
        String content = "{\"categoryId\":" + categoryId + ",\"sku\":\"" + tag + "\",\"name\":\"Bình mộc " + tag + "\",\"description\":\"Product introduction\",\"costPrice\":10000,\"listPrice\":25000,\"usageInstructions\":\"Wash by hand\",\"imageUrls\":[\"https://example.invalid/one.jpg\",\"https://example.invalid/two.jpg\"]}";
        var created = request(ownerClient, "/products", "POST", content, csrf(ownerClient));
        assertEquals(201, created.statusCode(), created.body());
        assertTrue(created.body().contains("Wash by hand")); assertTrue(created.body().contains("two.jpg"));
        assertFalse(created.body().contains("costPrice"));
        long productId = jdbc.queryForObject("SELECT id FROM products WHERE sku=?", Long.class, tag.toUpperCase());
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM product_images WHERE product_id=?", Integer.class, productId));
        var customer = user("CUSTOMER"); var customerClient = client(); login(customerClient, customer.getEmail());
        String contentPath = "/products/" + productId + "/content";
        String replacement = "{\"description\":\"Updated description\",\"usageInstructions\":\"Dry after washing\",\"imageUrls\":[\"https://example.invalid/replaced.jpg\"]}";
        assertEquals(403, request(customerClient, contentPath, "PUT", replacement, csrf(customerClient)).statusCode());
        var edited = request(ownerClient, contentPath, "PUT", replacement, csrf(ownerClient));
        assertEquals(200, edited.statusCode(), edited.body());
        assertTrue(edited.body().contains("Dry after washing"));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM product_images WHERE product_id=?", Integer.class, productId));
        assertEquals(400, request(ownerClient, contentPath, "PUT", replacement.replace("https://example.invalid/replaced.jpg", "javascript:alert(1)"), csrf(ownerClient)).statusCode());
        assertEquals("https://example.invalid/replaced.jpg", jdbc.queryForObject("SELECT image_url FROM product_images WHERE product_id=?", String.class, productId));
        String reviewPath = "/products/" + productId + "/reviews";
        var anonymous = client();
        assertEquals(401, request(anonymous, reviewPath, "PUT", "{\"rating\":5,\"comment\":\"Nice\"}", csrf(anonymous)).statusCode());
        assertEquals(403, request(customerClient, reviewPath, "PUT", "{\"rating\":5,\"comment\":\"Nice\"}", csrf(customerClient)).statusCode());
        long orderId = seedOrder(customer.getId());
        jdbc.update("UPDATE order_items SET product_id=? WHERE order_id=?", productId, orderId);
        jdbc.update("UPDATE orders SET delivery_status='DELIVERED' WHERE id=?", orderId);
        assertEquals(200, request(customerClient, reviewPath, "PUT", "{\"rating\":4,\"comment\":\"Good\"}", csrf(customerClient)).statusCode());
        assertEquals(200, request(customerClient, reviewPath, "PUT", "{\"rating\":5,\"comment\":\"Updated review\"}", csrf(customerClient)).statusCode());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM product_reviews WHERE product_id=?", Integer.class, productId));
        var reviews = request(client(), reviewPath, "GET", null, null);
        assertEquals(200, reviews.statusCode()); assertTrue(reviews.body().contains("Updated review")); assertFalse(reviews.body().contains(customer.getEmail()));
        String query = java.net.URLEncoder.encode("binh moc " + tag, java.nio.charset.StandardCharsets.UTF_8);
        var found = request(client(), "/products?q=" + query + "&rating=4&minPrice=20000&maxPrice=30000&sort=rating", "GET", null, null);
        assertEquals(200, found.statusCode(), found.body()); assertTrue(found.body().contains("\"totalItems\":1"), found.body());
        var unavailable = request(client(), "/products?q=" + query + "&inStock=true", "GET", null, null);
        assertEquals(200, unavailable.statusCode(), unavailable.body()); assertTrue(unavailable.body().contains("\"totalItems\":0"));
        jdbc.update("UPDATE inventory_items SET quantity=4 WHERE variant_id IN (SELECT id FROM product_variants WHERE product_id=?)", productId);
        var available = request(client(), "/products?q=" + query + "&inStock=true", "GET", null, null);
        assertEquals(200, available.statusCode(), available.body()); assertTrue(available.body().contains("\"totalItems\":1"));
    }
    @Test void productJsonNeverExposesCostPrice() throws Exception {
        var now = java.time.OffsetDateTime.now();
        var product = new com.modernshopflow.catalog.api.ProductDetailResponse(
                1L, 1L, "Test", "TEST", "Product", "product", null, 12345, 25000, now, now, java.util.List.of(), java.util.List.of());
        var body = json.writeValueAsString(product);
        assertFalse(body.contains("costPrice"), body);
        assertTrue(body.contains("\"listPrice\":25000"), body);
    }

    @Test void ownerCreatesBothEmployeeRolesAndCannotGrantOwnerThroughEmployeeApi() throws Exception {
        var owner = user("SHOP_OWNER"); var ownerClient = client(); login(ownerClient, owner.getEmail());
        for (String role : new String[]{"SALES_STAFF", "WAREHOUSE"}) {
            String email = UUID.randomUUID() + "@example.invalid";
            var created = request(ownerClient, "/api/employees", "POST", json.writeValueAsString(java.util.Map.of(
                    "email", email, "password", password, "displayName", "New staff", "role", role)), csrf(ownerClient));
            assertEquals(201, created.statusCode(), created.body());
            assertEquals(role, users.findByEmail(email).orElseThrow().getRole());
        }
        var denied = request(ownerClient, "/api/employees", "POST", json.writeValueAsString(java.util.Map.of(
                "email", UUID.randomUUID() + "@example.invalid", "password", password, "displayName", "Invalid owner", "role", "SHOP_OWNER")), csrf(ownerClient));
        assertEquals(400, denied.statusCode());
        var list = request(ownerClient, "/api/employees?page=0&size=10", "GET", null, null);
        assertEquals(200, list.statusCode()); assertFalse(list.body().contains("passwordHash"));
    }
    @Test void employeeRolesAreEnforcedAndLockingRevokesTheirSessions() throws Exception {
        var owner = user("SHOP_OWNER"); var staff = user("SALES_STAFF");
        var ownerClient = client(); var staffClient = client();
        login(ownerClient, owner.getEmail()); login(staffClient, staff.getEmail());
        assertEquals(200, request(staffClient, "/orders", "GET", null, null).statusCode());
        assertEquals(403, request(staffClient, "/inventory", "GET", null, null).statusCode());
        assertEquals(403, request(staffClient, "/api/employees", "GET", null, null).statusCode());
        var locked = request(ownerClient, "/api/employees/" + staff.getId(), "PATCH", json.writeValueAsString(java.util.Map.of(
                "displayName", staff.getDisplayName(), "role", "SALES_STAFF", "active", false)), csrf(ownerClient));
        assertEquals(200, locked.statusCode(), locked.body());
        assertEquals(401, request(staffClient, "/api/account", "GET", null, null).statusCode());
        assertEquals(401, request(client(), "/api/auth/login", "POST", json.writeValueAsString(java.util.Map.of(
                "email", staff.getEmail(), "password", password)), null).statusCode());
    }
    @Test void profileCannotEscalateRoleAndPasswordChangeRequiresCurrentPassword() throws Exception {
        var customer = user("CUSTOMER"); var client = client(); login(client, customer.getEmail());
        var updated = request(client, "/api/account", "PUT", "{\"displayName\":\"Updated name\",\"phone\":\"0901234567\",\"role\":\"SHOP_OWNER\"}", csrf(client));
        assertEquals(200, updated.statusCode(), updated.body());
        assertEquals("CUSTOMER", users.findById(customer.getId()).orElseThrow().getRole());
        assertEquals("0901234567", users.findById(customer.getId()).orElseThrow().getPhone());
        assertFalse(updated.body().contains("password"));
        var wrong = request(client, "/api/account/password", "PUT", "{\"currentPassword\":\"incorrect\",\"newPassword\":\"Updated-password-2026!\"}", csrf(client));
        assertEquals(400, wrong.statusCode());
        var changed = request(client, "/api/account/password", "PUT", json.writeValueAsString(java.util.Map.of(
                "currentPassword", password, "newPassword", "Updated-password-2026!")), csrf(client));
        assertEquals(204, changed.statusCode(), changed.body());
        assertEquals(401, request(client(), "/api/auth/login", "POST", json.writeValueAsString(java.util.Map.of(
                "email", customer.getEmail(), "password", password)), null).statusCode());
        assertEquals(200, request(client(), "/api/auth/login", "POST", json.writeValueAsString(java.util.Map.of(
                "email", customer.getEmail(), "password", "Updated-password-2026!")), null).statusCode());
    }
    @Test void customerHistoryAndTrackingNeverExposeOtherCustomersOrders() throws Exception {
        var first = user("CUSTOMER"); var other = user("CUSTOMER");
        long mine = seedOrder(first.getId()), theirs = seedOrder(other.getId());
        var customer = client(); login(customer, first.getEmail());
        var history = request(customer, "/api/account/orders?page=0&size=10", "GET", null, null);
        assertEquals(200, history.statusCode(), history.body());
        var items = json.readTree(history.body()).get("items");
        assertEquals(1, items.size()); assertEquals(mine, items.get(0).get("id").asLong());
        assertEquals(200, request(customer, "/api/account/orders/" + mine, "GET", null, null).statusCode());
        assertEquals(404, request(customer, "/api/account/orders/" + theirs, "GET", null, null).statusCode());
        assertEquals(404, request(customer, "/api/account/orders/" + theirs + "/returns", "POST",
                "{\"reason\":\"Test\",\"items\":[{\"orderItemId\":1,\"quantity\":1}]}", csrf(customer)).statusCode());
        assertEquals(401, request(client(), "/api/account/orders", "GET", null, null).statusCode());
        UUID reference = jdbc.queryForObject("SELECT order_ref FROM orders WHERE id = ?", UUID.class, theirs);
        assertEquals(404, request(customer, "/orders/reference/" + reference, "GET", null, null).statusCode());
        assertEquals(404, request(client(), "/orders/reference/" + reference, "GET", null, null).statusCode());
    }

    String managedVoucher(String code, String status, int discount) throws Exception {
        return json.writeValueAsString(java.util.Map.ofEntries(
            java.util.Map.entry("code",code),java.util.Map.entry("title","Sprint 4 offer"),
            java.util.Map.entry("discountType","PERCENTAGE"),java.util.Map.entry("discountValue",discount),
            java.util.Map.entry("minOrderValue",0),java.util.Map.entry("maxUsagesTotal",10),java.util.Map.entry("maxUsagesPerUser",1),
            java.util.Map.entry("validFrom",java.time.OffsetDateTime.now().minusHours(1).toString()),
            java.util.Map.entry("validTo",java.time.OffsetDateTime.now().plusDays(1).toString()),java.util.Map.entry("status",status)));
    }
    @Test void voucherManagementIsOwnerOnlyAndValidatesDatesDiscountsDuplicatesAndUsedCodes() throws Exception {
        var owner=user("SHOP_OWNER");var manager=client();login(manager,owner.getEmail());String token=csrf(manager);
        String code="MANAGED-"+UUID.randomUUID();String input=managedVoucher(code,"ACTIVE",20);
        assertEquals(403,request(manager,"/api/vouchers","POST",input,null).statusCode());
        var created=request(manager,"/api/vouchers","POST",input,token);assertEquals(200,created.statusCode(),created.body());
        long id=json.readTree(created.body()).get("id").asLong();
        assertEquals(400,request(manager,"/api/vouchers","POST",managedVoucher("BAD-"+UUID.randomUUID(),"ACTIVE",101),token).statusCode());
        assertEquals(409,request(manager,"/api/vouchers","POST",managedVoucher(code.toLowerCase(),"ACTIVE",10),token).statusCode());
        var invalid=json.readTree(input).deepCopy();((tools.jackson.databind.node.ObjectNode)invalid).put("validTo","2000-01-01T00:00:00Z");
        assertEquals(400,request(manager,"/api/vouchers/"+id,"PUT",json.writeValueAsString(invalid),token).statusCode());
        assertEquals(401,request(client(),"/api/vouchers","GET",null,null).statusCode());
        for(String role:new String[]{"CUSTOMER","SALES_STAFF","WAREHOUSE"}) {
            var actor=user(role);var browser=client();login(browser,actor.getEmail());
            assertEquals(403,request(browser,"/api/vouchers","GET",null,null).statusCode());
            assertEquals(403,request(browser,"/api/vouchers/"+id,"PUT",input,csrf(browser)).statusCode());
        }
        jdbc.update("UPDATE vouchers SET current_usage_count=1 WHERE id=?",id);
        assertEquals(409,request(manager,"/api/vouchers/"+id,"PUT",managedVoucher("RENAMED-"+UUID.randomUUID(),"ACTIVE",20),token).statusCode());
        assertEquals(200,request(manager,"/api/vouchers/"+id,"PUT",managedVoucher(code,"INACTIVE",20),token).statusCode());
        assertEquals("INACTIVE",jdbc.queryForObject("SELECT status FROM vouchers WHERE id=?",String.class,id));
    }
    @Test void ownerVoucherIsImmediatelyUsableAtCheckoutAndDisablingItBlocksNewQuotes() throws Exception {
        var owner=user("SHOP_OWNER");var manager=client();login(manager,owner.getEmail());
        String code="CHECKOUT-"+UUID.randomUUID();
        var created=request(manager,"/api/vouchers","POST",managedVoucher(code,"ACTIVE",20),csrf(manager));
        assertEquals(200,created.statusCode(),created.body());long voucher=json.readTree(created.body()).get("id").asLong();
        long product=checkoutProduct();var buyer=user("CUSTOMER");var browser=client();login(browser,buyer.getEmail());
        String quote=json.writeValueAsString(java.util.Map.of("items",java.util.List.of(java.util.Map.of("productId",product,"quantity",2)),"voucherCode",code));
        var response=request(browser,"/api/checkout/quote","POST",quote,csrf(browser));assertEquals(200,response.statusCode(),response.body());
        assertEquals(40000,json.readTree(response.body()).get("totalAmount").asLong());
        assertEquals(200,request(manager,"/api/vouchers/"+voucher,"PUT",managedVoucher(code,"INACTIVE",20),csrf(manager)).statusCode());
        assertEquals(400,request(browser,"/api/checkout/quote","POST",quote,csrf(browser)).statusCode());
    }
    @Test void deployedApiContractIncludesChatRoutes() throws Exception {
        var response = request(client(), "/v3/api-docs", "GET", null, null);
        assertEquals(200, response.statusCode());
        var paths = json.readTree(response.body()).get("paths");
        for (String path : java.util.List.of("/api/chat/rooms", "/api/chat/rooms/{id}/messages")) {
            assertTrue(paths.has(path), "Missing deployed endpoint: " + path);
            assertTrue(paths.get(path).has("get"));
            assertTrue(paths.get(path).has("post"));
        }
    }

    @Test void supportWebSocketSharesHistoryWithRestAndRejectsOtherCustomers() throws Exception {
        var buyer = user("CUSTOMER"); var customer = client(); login(customer, buyer.getEmail());
        var agent = user("SHOP_OWNER"); var staff = client(); login(staff, agent.getEmail());
        var created = request(customer, "/api/chat/rooms", "POST", "{\"subject\":\"Help\"}", csrf(customer));
        long room = json.readTree(created.body()).get("id").asLong();
        String uri = "ws://localhost:" + port + "/ws/support?roomId=" + room;
        var received = new java.util.concurrent.LinkedBlockingQueue<String>();
        var listener = new java.net.http.WebSocket.Listener() {
            @Override public java.util.concurrent.CompletionStage<?> onText(java.net.http.WebSocket ws, CharSequence data, boolean last) {
                received.add(data.toString()); ws.request(1); return null;
            }
        };
        var socket = customer.newWebSocketBuilder().header("Origin", "http://localhost:5173")
                .buildAsync(URI.create(uri), listener).get(10, java.util.concurrent.TimeUnit.SECONDS);
        try {
            String path = "/api/chat/rooms/" + room + "/messages";
            assertEquals(200, request(staff, path, "POST", "{\"body\":\"Hello buyer\"}", csrf(staff)).statusCode());
            String event = received.poll(10, java.util.concurrent.TimeUnit.SECONDS);
            assertNotNull(event);
            assertEquals("Hello buyer", json.readTree(event).get("message").get("body").asText());
            long messageId = json.readTree(event).get("message").get("id").asLong();
            assertEquals(1, json.readTree(request(customer, "/api/chat/unread", "GET", null, null).body()).get("count").asLong());
            assertEquals(200, request(customer, "/api/chat/rooms/" + room + "/read", "POST", "{\"lastMessageId\":" + messageId + "}", csrf(customer)).statusCode());
            assertEquals(0, json.readTree(request(customer, "/api/chat/unread", "GET", null, null).body()).get("count").asLong());
            socket.sendText("{\"type\":\"send\",\"body\":\"Hello shop\"}", true).join();
            String reply = received.poll(10, java.util.concurrent.TimeUnit.SECONDS);
            assertNotNull(reply);
            assertEquals("Hello shop", json.readTree(reply).get("message").get("body").asText());
            assertTrue(request(staff, path, "GET", null, null).body().contains("Hello shop"));
            byte[] image = java.util.Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jRZkAAAAASUVORK5CYII=");
            String media = "/api/chat/rooms/" + room + "/media";
            var upload = HttpRequest.newBuilder(URI.create("http://localhost:" + port + media))
                    .header("Content-Type", "image/png").header("X-XSRF-TOKEN", csrf(staff))
                    .POST(HttpRequest.BodyPublishers.ofByteArray(image)).build();
            var invalidImage = HttpRequest.newBuilder(URI.create("http://localhost:" + port + media))
                    .header("Content-Type", "image/png").header("X-XSRF-TOKEN", csrf(staff))
                    .POST(HttpRequest.BodyPublishers.ofByteArray(new byte[20])).build();
            assertEquals(400, staff.send(invalidImage, HttpResponse.BodyHandlers.discarding()).statusCode());
            var tooLarge = HttpRequest.newBuilder(URI.create("http://localhost:" + port + media))
                    .header("Content-Type", "image/png").header("X-XSRF-TOKEN", csrf(staff))
                    .POST(HttpRequest.BodyPublishers.ofByteArray(new byte[3 * 1024 * 1024 + 1])).build();
            assertEquals(400, staff.send(tooLarge, HttpResponse.BodyHandlers.discarding()).statusCode());
            var uploaded = staff.send(upload, HttpResponse.BodyHandlers.ofString());
            assertEquals(201, uploaded.statusCode(), uploaded.body());
            String imageUrl = json.readTree(uploaded.body()).get("attachmentUrl").asText();
            String imageEvent = received.poll(10, java.util.concurrent.TimeUnit.SECONDS);
            assertNotNull(imageEvent);
            assertEquals(imageUrl, json.readTree(imageEvent).get("message").get("attachmentUrl").asText());
            var imageRequest = HttpRequest.newBuilder(URI.create("http://localhost:" + port + imageUrl)).GET().build();
            assertArrayEquals(image, customer.send(imageRequest, HttpResponse.BodyHandlers.ofByteArray()).body());
            var otherUser = user("CUSTOMER"); var other = client(); login(other, otherUser.getEmail());
            assertEquals(403, other.send(imageRequest, HttpResponse.BodyHandlers.discarding()).statusCode());
            var closed = new java.util.concurrent.CompletableFuture<Integer>();
            var otherSocket = other.newWebSocketBuilder().header("Origin", "http://localhost:5173")
                    .buildAsync(URI.create(uri), new java.net.http.WebSocket.Listener() {
                        @Override public java.util.concurrent.CompletionStage<?> onClose(java.net.http.WebSocket ws, int status, String reason) {
                            closed.complete(status); return null;
                        }
                    }).get(10, java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(1008, closed.get(10, java.util.concurrent.TimeUnit.SECONDS));
            otherSocket.abort();
        } finally { socket.abort(); }
    }

    @Test void directSocketTicketRequiresRoomAccessAndCannotBeReplayed() throws Exception {
        var buyer = user("CUSTOMER"); var customer = client(); login(customer, buyer.getEmail());
        var otherUser = user("CUSTOMER"); var other = client(); login(other, otherUser.getEmail());
        var created = request(customer, "/api/chat/rooms", "POST", "{\"subject\":\"Ticket test\"}", csrf(customer));
        long room = json.readTree(created.body()).get("id").asLong();
        String path = "/api/chat/rooms/" + room + "/socket-ticket";
        assertEquals(403, request(other, path, "POST", "{}", csrf(other)).statusCode());
        assertNotEquals(200, request(client(), path, "POST", "{}", null).statusCode());
        var issued = request(customer, path, "POST", "{}", csrf(customer));
        assertEquals(200, issued.statusCode(), issued.body());
        String ticket = json.readTree(issued.body()).get("ticket").asText();
        String uri = "ws://localhost:" + port + "/ws/support?roomId=" + room;
        var direct = client();
        var received = new java.util.concurrent.LinkedBlockingQueue<String>();
        var activeClosed = new java.util.concurrent.CompletableFuture<Integer>();
        var socket = direct.newWebSocketBuilder().header("Origin", "http://localhost:5173")
                .buildAsync(URI.create(uri), new java.net.http.WebSocket.Listener() {
                    @Override public java.util.concurrent.CompletionStage<?> onText(java.net.http.WebSocket ws, CharSequence data, boolean last) {
                        received.add(data.toString()); ws.request(1); return null;
                    }
                    @Override public java.util.concurrent.CompletionStage<?> onClose(java.net.http.WebSocket ws, int status, String reason) {
                        activeClosed.complete(status); return null;
                    }
                }).get(10, java.util.concurrent.TimeUnit.SECONDS);
        try {
            socket.sendText(json.writeValueAsString(java.util.Map.of("type", "authenticate", "ticket", ticket)), true).join();
            var ready = received.poll(10, java.util.concurrent.TimeUnit.SECONDS);
            assertNotNull(ready);
            assertEquals("ready", json.readTree(ready).get("type").asText());
            var agent = user("SHOP_OWNER"); var staff = client(); login(staff, agent.getEmail());
            assertEquals(200, request(staff, "/api/chat/rooms/" + room + "/messages", "POST", "{\"body\":\"Direct socket works\"}", csrf(staff)).statusCode());
            String event = received.poll(10, java.util.concurrent.TimeUnit.SECONDS);
            assertNotNull(event);
            assertEquals("Direct socket works", json.readTree(event).get("message").get("body").asText());
            var closed = new java.util.concurrent.CompletableFuture<Integer>();
            var replay = direct.newWebSocketBuilder().header("Origin", "http://localhost:5173")
                    .buildAsync(URI.create(uri), new java.net.http.WebSocket.Listener() {
                        @Override public java.util.concurrent.CompletionStage<?> onClose(java.net.http.WebSocket ws, int status, String reason) {
                            closed.complete(status); return null;
                        }
                    }).get(10, java.util.concurrent.TimeUnit.SECONDS);
            replay.sendText(json.writeValueAsString(java.util.Map.of("type", "authenticate", "ticket", ticket)), true).join();
            assertEquals(1008, closed.get(10, java.util.concurrent.TimeUnit.SECONDS));
            replay.abort();
            assertThrows(java.util.concurrent.ExecutionException.class, () -> direct.newWebSocketBuilder()
                    .header("Origin", "https://untrusted.example")
                    .buildAsync(URI.create(uri), new java.net.http.WebSocket.Listener() {}).get(10, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(204, request(customer, "/api/auth/logout", "POST", "{}", csrf(customer)).statusCode());
            assertEquals(1008, activeClosed.get(10, java.util.concurrent.TimeUnit.SECONDS));
        } finally { socket.abort(); }
    }

    @Test void unauthenticatedDirectSocketClosesAfterTimeout() throws Exception {
        var closed = new java.util.concurrent.CompletableFuture<Integer>();
        String uri = "ws://localhost:" + port + "/ws/support?roomId=1";
        var socket = client().newWebSocketBuilder().header("Origin", "http://localhost:5173")
                .buildAsync(URI.create(uri), new java.net.http.WebSocket.Listener() {
                    @Override public java.util.concurrent.CompletionStage<?> onClose(java.net.http.WebSocket ws, int status, String reason) {
                        closed.complete(status); return null;
                    }
                }).get(10, java.util.concurrent.TimeUnit.SECONDS);
        try { assertEquals(1008, closed.get(15, java.util.concurrent.TimeUnit.SECONDS)); }
        finally { socket.abort(); }
    }

    @Test void chatIsPrivatePersistsRepliesAndSupportsOlderAndIncrementalMessageCursors() throws Exception {
        var buyer=user("CUSTOMER");var customer=client();login(customer,buyer.getEmail());String token=csrf(customer);
        var created=request(customer,"/api/chat/rooms","POST","{\"subject\":\"Order support\"}",token);
        assertEquals(200,created.statusCode(),created.body());long room=json.readTree(created.body()).get("id").asLong();
        var repeated=request(customer,"/api/chat/rooms","POST","{\"subject\":\"Another click\"}",token);
        assertEquals(room,json.readTree(repeated.body()).get("id").asLong());
        String path="/api/chat/rooms/"+room+"/messages";
        assertEquals(403,request(customer,path,"POST","{\"body\":\"hello\"}",null).statusCode());
        assertEquals(400,request(customer,path,"POST","{\"body\":\"   \"}",token).statusCode());
        for(int index=0;index<105;index++) jdbc.update("INSERT INTO support_messages(room_id,sender_id,body) VALUES(?,?,?)",room,buyer.getId(),"Message "+index);
        var allIds=jdbc.queryForList("SELECT id FROM support_messages WHERE room_id=? ORDER BY id",Long.class,room);
        var latest=json.readTree(request(customer,path,"GET",null,null).body());assertEquals(100,latest.size());
        assertEquals(allIds.get(5).longValue(),latest.get(0).get("id").asLong());
        var older=json.readTree(request(customer,path+"?beforeId="+allIds.get(5),"GET",null,null).body());assertEquals(5,older.size());
        var incremental=json.readTree(request(customer,path+"?afterId="+allIds.get(102),"GET",null,null).body());assertEquals(2,incremental.size());
        assertEquals(400,request(customer,path+"?afterId=1&beforeId=2","GET",null,null).statusCode());
        var agent=user("SALES_STAFF");var staff=client();login(staff,agent.getEmail());
        var reply=request(staff,path,"POST","{\"body\":\"  We can help  \"}",csrf(staff));assertEquals(200,reply.statusCode(),reply.body());
        assertEquals("We can help",json.readTree(reply.body()).get("body").asText());
        assertEquals(agent.getId().longValue(),json.readTree(reply.body()).get("senderId").asLong());
        var inbox=json.readTree(request(customer,"/api/chat/rooms","GET",null,null).body());assertEquals("We can help",inbox.get(0).get("lastMessage").asText());
        var stranger=user("CUSTOMER");var other=client();login(other,stranger.getEmail());
        assertEquals(0,json.readTree(request(other,"/api/chat/rooms","GET",null,null).body()).size());
        assertEquals(403,request(other,path,"GET",null,null).statusCode());
        assertEquals(403,request(other,path,"POST","{\"body\":\"intrusion\"}",csrf(other)).statusCode());
        var warehouse=user("WAREHOUSE");var warehouseClient=client();login(warehouseClient,warehouse.getEmail());
        assertEquals(403,request(warehouseClient,"/api/chat/rooms","GET",null,null).statusCode());
        assertEquals(401,request(client(),path,"GET",null,null).statusCode());
    }

}
