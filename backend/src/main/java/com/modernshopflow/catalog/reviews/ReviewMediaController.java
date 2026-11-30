package com.modernshopflow.catalog.reviews;

import com.modernshopflow.catalog.domain.CatalogConflictException;
import com.modernshopflow.catalog.domain.CatalogNotFoundException;
import com.shopflow.backend.service.AccountService;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/** Bounded image/video attachments for the review author. */
@RestController
@RequestMapping("/products/{productId}/reviews/{reviewId}/media")
public class ReviewMediaController {
    private static final int MAX_BYTES = 5 * 1024 * 1024;
    private static final int MAX_FILES = 3;
    private final JdbcTemplate jdbc;
    private final AccountService accounts;
    public ReviewMediaController(JdbcTemplate jdbc, AccountService accounts) { this.jdbc = jdbc; this.accounts = accounts; }

    @GetMapping
    public List<MediaInfo> list(@PathVariable long productId, @PathVariable long reviewId) {
        requireReview(productId, reviewId);
        return jdbc.query("SELECT id,content_type FROM product_review_media WHERE review_id=? ORDER BY id",
                (rs, row) -> info(productId, reviewId, rs.getLong("id"), rs.getString("content_type")), reviewId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public MediaInfo upload(@PathVariable long productId, @PathVariable long reviewId,
            Authentication auth, HttpServletRequest request) throws IOException {
        long userId = accounts.requireUser(auth).getId();
        Long owner = jdbc.query("SELECT user_id FROM product_reviews WHERE id=? AND product_id=? FOR UPDATE",
                rs -> rs.next() ? rs.getLong(1) : null, reviewId, productId);
        if (owner == null || owner != userId) throw new CatalogNotFoundException("Review was not found");
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM product_review_media WHERE review_id=?", Long.class, reviewId);
        if (count != null && count >= MAX_FILES) throw new CatalogConflictException("Maximum 3 attachments per review");
        if (request.getContentLengthLong() > MAX_BYTES) throw new IllegalArgumentException("Attachment exceeds 5 MiB");
        String type = request.getContentType();
        byte[] content = request.getInputStream().readNBytes(MAX_BYTES + 1);
        if (content.length > MAX_BYTES || !matches(type, content)) throw new IllegalArgumentException("Invalid attachment type or size");
        var key = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement("INSERT INTO product_review_media(review_id,content_type,content) VALUES (?,?,?)", new String[]{"id"});
            statement.setLong(1, reviewId); statement.setString(2, type); statement.setBytes(3, content);
            return statement;
        }, key);
        return info(productId, reviewId, key.getKey().longValue(), type);
    }

    @GetMapping("/{mediaId}")
    public ResponseEntity<byte[]> get(@PathVariable long productId, @PathVariable long reviewId, @PathVariable long mediaId) {
        var rows = jdbc.query("""
                SELECT m.content_type,m.content FROM product_review_media m JOIN product_reviews r ON r.id=m.review_id
                WHERE m.id=? AND r.id=? AND r.product_id=?
                """, (rs, row) -> new MediaBytes(rs.getString("content_type"), rs.getBytes("content")), mediaId, reviewId, productId);
        if (rows.isEmpty()) throw new CatalogNotFoundException("Attachment was not found");
        var media = rows.getFirst();
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(media.type()))
                .header("X-Content-Type-Options", "nosniff").header(HttpHeaders.CACHE_CONTROL, "public, max-age=3600")
                .body(media.content());
    }

    @DeleteMapping("/{mediaId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void delete(@PathVariable long productId, @PathVariable long reviewId, @PathVariable long mediaId, Authentication auth) {
        long userId = accounts.requireUser(auth).getId();
        int deleted = jdbc.update("""
                DELETE FROM product_review_media WHERE id=? AND review_id IN
                  (SELECT id FROM product_reviews WHERE id=? AND product_id=? AND user_id=?)
                """, mediaId, reviewId, productId, userId);
        if (deleted == 0) throw new CatalogNotFoundException("Attachment was not found");
    }

    private void requireReview(long productId, long reviewId) {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM product_reviews WHERE id=? AND product_id=?", Long.class, reviewId, productId);
        if (count == null || count == 0) throw new CatalogNotFoundException("Review was not found");
    }
    private MediaInfo info(long product, long review, long id, String type) {
        return new MediaInfo(id, type, "/products/" + product + "/reviews/" + review + "/media/" + id);
    }
    private boolean matches(String type, byte[] bytes) {
        if (type == null || bytes.length < 12) return false;
        return switch (type) {
            case "image/jpeg" -> (bytes[0] & 255) == 255 && (bytes[1] & 255) == 216 && (bytes[2] & 255) == 255;
            case "image/png" -> Arrays.equals(Arrays.copyOf(bytes, 8), new byte[]{(byte) 137, 80, 78, 71, 13, 10, 26, 10});
            case "image/webp" -> ascii(bytes, 0, "RIFF") && ascii(bytes, 8, "WEBP");
            case "video/mp4" -> ascii(bytes, 4, "ftyp");
            case "video/webm" -> (bytes[0] & 255) == 26 && (bytes[1] & 255) == 69 && (bytes[2] & 255) == 223 && (bytes[3] & 255) == 163;
            default -> false;
        };
    }
    private boolean ascii(byte[] data, int offset, String value) {
        return new String(data, offset, value.length(), java.nio.charset.StandardCharsets.US_ASCII).equals(value);
    }
    public record MediaInfo(long id, String contentType, String url) {}
    private record MediaBytes(String type, byte[] content) {}
}
