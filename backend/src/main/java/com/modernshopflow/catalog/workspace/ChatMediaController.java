package com.modernshopflow.catalog.workspace;

import com.modernshopflow.catalog.domain.CatalogNotFoundException;
import com.shopflow.backend.service.AccountService;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Arrays;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/** Stores a bounded image as a message in the existing support room. */
@RestController
@RequestMapping("/api/chat/rooms/{roomId}/media")
public class ChatMediaController {
    private static final int MAX_BYTES = 3 * 1024 * 1024;
    private final ChatController chat;
    private final AccountService accounts;
    private final JdbcTemplate jdbc;
    public ChatMediaController(ChatController chat, AccountService accounts, JdbcTemplate jdbc) {
        this.chat = chat; this.accounts = accounts; this.jdbc = jdbc;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public ChatController.Message upload(@PathVariable long roomId, Authentication auth, HttpServletRequest request) throws IOException {
        chat.messages(auth, roomId, 0, 0);
        if (request.getContentLengthLong() > MAX_BYTES) throw new IllegalArgumentException("Image exceeds 3 MiB");
        String type = request.getContentType();
        byte[] bytes = request.getInputStream().readNBytes(MAX_BYTES + 1);
        if (bytes.length > MAX_BYTES || !valid(type, bytes)) throw new IllegalArgumentException("Invalid image type or size");
        var user = accounts.requireUser(auth);
        jdbc.queryForObject("SELECT id FROM support_rooms WHERE id=? FOR UPDATE", Long.class, roomId);
        var message = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement("INSERT INTO support_messages(room_id,sender_id,body) VALUES(?,?,'[Ảnh]')", new String[]{"id"});
            statement.setLong(1, roomId); statement.setLong(2, user.getId()); return statement;
        }, message);
        long messageId = message.getKey().longValue();
        var media = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement("INSERT INTO support_message_media(message_id,content_type,content) VALUES(?,?,?)", new String[]{"id"});
            statement.setLong(1, messageId); statement.setString(2, type); statement.setBytes(3, bytes); return statement;
        }, media);
        jdbc.update("UPDATE support_rooms SET resolved=FALSE,updated_at=CURRENT_TIMESTAMP WHERE id=?", roomId);
        return jdbc.queryForObject("SELECT created_at FROM support_messages WHERE id=?", (rs, row) ->
                new ChatController.Message(messageId, roomId, user.getId(), user.getDisplayName(), "[Ảnh]",
                        rs.getObject("created_at", java.time.OffsetDateTime.class), "/api/chat/rooms/" + roomId + "/media/" + media.getKey().longValue()), messageId);
    }

    @GetMapping("/{mediaId}")
    public ResponseEntity<byte[]> get(@PathVariable long roomId, @PathVariable long mediaId, Authentication auth) {
        chat.messages(auth, roomId, 0, 0);
        var rows = jdbc.query("SELECT a.content_type,a.content FROM support_message_media a JOIN support_messages m ON m.id=a.message_id WHERE m.room_id=? AND a.id=?",
                (rs, row) -> new Content(rs.getString(1), rs.getBytes(2)), roomId, mediaId);
        if (rows.isEmpty()) throw new CatalogNotFoundException("Không tìm thấy ảnh.");
        var content = rows.getFirst();
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(content.type())).header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .header("X-Content-Type-Options", "nosniff").body(content.bytes());
    }
    private boolean valid(String type, byte[] bytes) {
        if (type == null || bytes.length < 12) return false;
        return switch (type) {
            case "image/jpeg" -> (bytes[0] & 255) == 255 && (bytes[1] & 255) == 216 && (bytes[2] & 255) == 255;
            case "image/png" -> Arrays.equals(Arrays.copyOf(bytes, 8), new byte[]{(byte)137,80,78,71,13,10,26,10});
            case "image/webp" -> new String(bytes,0,4,java.nio.charset.StandardCharsets.US_ASCII).equals("RIFF")
                    && new String(bytes,8,4,java.nio.charset.StandardCharsets.US_ASCII).equals("WEBP");
            default -> false;
        };
    }
    private record Content(String type, byte[] bytes) {}
}
