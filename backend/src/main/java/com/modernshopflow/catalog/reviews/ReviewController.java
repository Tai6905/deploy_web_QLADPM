package com.modernshopflow.catalog.reviews;

import com.modernshopflow.catalog.api.PageResponse;
import com.modernshopflow.catalog.domain.CatalogNotFoundException;
import com.modernshopflow.catalog.domain.CatalogConflictException;
import com.shopflow.backend.service.AccountService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/products/{productId}")
public class ReviewController {
    private final JdbcTemplate jdbc;
    private final AccountService accounts;
    public ReviewController(JdbcTemplate jdbc, AccountService accounts) {
        this.jdbc = jdbc; this.accounts = accounts;
    }
    @GetMapping("/reviews")
    public PageResponse<Review> list(@PathVariable long productId, @RequestParam(defaultValue="0") int page,
            @RequestParam(defaultValue="10") int size) {
        requireProduct(productId);
        if (page < 0 || size < 1 || size > 50 || page > Integer.MAX_VALUE / size) throw new IllegalArgumentException("Invalid review pagination");
        long total = jdbc.queryForObject("SELECT COUNT(*) FROM product_reviews WHERE product_id=?", Long.class, productId);
        List<Review> items = jdbc.query("SELECT r.*, u.display_name FROM product_reviews r JOIN users u ON u.id=r.user_id WHERE r.product_id=? ORDER BY r.updated_at DESC,r.id DESC LIMIT ? OFFSET ?",
                (rs,row) -> new Review(rs.getLong("id"), rs.getString("display_name"), rs.getInt("rating"), rs.getString("comment"), rs.getObject("updated_at", OffsetDateTime.class), true), productId, size, page*size);
        return new PageResponse<>(items, page, size, total, (int)((total+size-1)/size));
    }
    @GetMapping("/review-eligibility")
    public Eligibility eligibility(@PathVariable long productId, Authentication auth) {
        requireProduct(productId);
        var user = accounts.requireUser(auth);
        var own = jdbc.query("SELECT rating,comment FROM product_reviews WHERE product_id=? AND user_id=? ORDER BY updated_at DESC, id DESC LIMIT 1",
                (rs,row) -> new ReviewInput(rs.getInt("rating"),rs.getString("comment")), productId,user.getId());
        boolean eligible = "CUSTOMER".equals(user.getRole()) && purchased(productId, user.getId());
        return new Eligibility(eligible, own.isEmpty()?null:own.getFirst(), eligible?null:"Bạn có thể đánh giá sau khi mua và nhận sản phẩm này.");
    }
    @PutMapping("/reviews")
    @Transactional
    public SavedReview save(@PathVariable long productId, Authentication auth, @Valid @RequestBody ReviewInput input) {
        requireProduct(productId);
        var user = accounts.requireUser(auth);
        if (!"CUSTOMER".equals(user.getRole()) || !purchased(productId,user.getId())) throw new AccessDeniedException("Chỉ khách đã mua và nhận sản phẩm được đánh giá.");
        // Serialize edits by the same account; unique constraint also prevents duplicates.
        jdbc.queryForObject("SELECT id FROM users WHERE id=? FOR UPDATE", Long.class, user.getId());
        int updated = jdbc.update("""
                UPDATE product_reviews SET rating=?,comment=?,updated_at=CURRENT_TIMESTAMP
                WHERE id=(SELECT id FROM product_reviews WHERE product_id=? AND user_id=?
                          ORDER BY updated_at DESC,id DESC LIMIT 1)
                """, input.rating(),input.comment().trim(),productId,user.getId());
        if (updated == 0) jdbc.update("INSERT INTO product_reviews(product_id,user_id,rating,comment) VALUES (?,?,?,?)", productId,user.getId(),input.rating(),input.comment().trim());
        Long reviewId = jdbc.queryForObject("SELECT id FROM product_reviews WHERE product_id=? AND user_id=? ORDER BY updated_at DESC,id DESC LIMIT 1", Long.class, productId, user.getId());
        return new SavedReview(input.rating(),input.comment().trim(),reviewId);
    }
    /** Contract endpoint: one review for each delivered order item. */
    @PostMapping("/reviews")
    @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    @Transactional
    public CreatedReview create(@PathVariable long productId, Authentication auth, @Valid @RequestBody CreateReviewInput input) {
        requireProduct(productId);
        var user = accounts.requireUser(auth);
        if (!"CUSTOMER".equals(user.getRole())) throw new AccessDeniedException("Chỉ khách hàng được đánh giá.");
        jdbc.queryForObject("SELECT id FROM users WHERE id=? FOR UPDATE", Long.class, user.getId());
        Long eligible = jdbc.queryForObject("""
                SELECT COUNT(*) FROM orders o JOIN order_items oi ON oi.order_id=o.id
                WHERE oi.id=? AND oi.product_id=? AND o.customer_id=?
                  AND o.status='PAID' AND o.delivery_status='DELIVERED'
                """, Long.class, input.orderItemId(), productId, user.getId());
        if (eligible == null || eligible == 0) throw new CatalogConflictException("Order item is not eligible for review");
        Long existing = jdbc.queryForObject("SELECT COUNT(*) FROM product_reviews WHERE order_item_id=?", Long.class, input.orderItemId());
        if (existing != null && existing > 0) throw new ReviewAlreadyExistsException();
        Long legacy = jdbc.queryForObject("SELECT COUNT(*) FROM product_reviews WHERE product_id=? AND user_id=? AND order_item_id IS NULL", Long.class, productId, user.getId());
        if (legacy != null && legacy > 0) throw new CatalogConflictException("Legacy review exists for this product; use the existing review");
        var key = new org.springframework.jdbc.support.GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement("INSERT INTO product_reviews(product_id,user_id,order_item_id,rating,comment) VALUES (?,?,?,?,?)", new String[]{"id"});
            statement.setLong(1, productId); statement.setLong(2, user.getId()); statement.setLong(3, input.orderItemId());
            statement.setInt(4, input.rating()); statement.setString(5, input.comment().trim());
            return statement;
        }, key);
        long id = key.getKey().longValue();
        return jdbc.queryForObject("SELECT created_at FROM product_reviews WHERE id=?", (rs, row) ->
                new CreatedReview(id, productId, input.rating(), input.comment().trim(), "VISIBLE", null,
                        rs.getObject("created_at", OffsetDateTime.class)), id);
    }
    private boolean purchased(long productId, long userId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM orders o JOIN order_items oi ON oi.order_id=o.id WHERE o.customer_id=? AND oi.product_id=? AND o.status='PAID' AND o.delivery_status='DELIVERED'", Long.class, userId,productId) > 0;
    }
    private void requireProduct(long id) {
        if (jdbc.queryForObject("SELECT COUNT(*) FROM products p JOIN categories c ON c.id=p.category_id WHERE p.id=? AND p.is_deleted=FALSE AND c.is_deleted=FALSE", Long.class,id) == 0)
            throw new CatalogNotFoundException("Product was not found");
    }
    public record ReviewInput(@NotNull @Min(1) @Max(5) Integer rating, @NotBlank @Size(max=2000) String comment) {}
    public record SavedReview(Integer rating, String comment, Long reviewId) {}
    public record CreateReviewInput(@NotNull @Min(1) Long orderItemId, @NotNull @Min(1) @Max(5) Integer rating,
                                    @NotBlank @Size(max=2000) String comment) {}
    public record CreatedReview(long id, long productId, int rating, String comment, String status,
                                String adminReply, OffsetDateTime createdAt) {}
    public record Review(long id, String displayName, int rating, String comment, OffsetDateTime updatedAt, boolean verifiedPurchase) {}
    public record Eligibility(boolean canReview, ReviewInput myReview, String reason) {}
}
