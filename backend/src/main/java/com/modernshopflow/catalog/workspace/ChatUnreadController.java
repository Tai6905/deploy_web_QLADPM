package com.modernshopflow.catalog.workspace;

import com.shopflow.backend.service.AccountService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/** Read cursors belong to each user, so one staff member cannot clear another's badge. */
@RestController
@RequestMapping("/api/chat")
public class ChatUnreadController {
    private final AccountService accounts;
    private final ChatController chat;
    private final JdbcTemplate jdbc;
    public ChatUnreadController(AccountService accounts, ChatController chat, JdbcTemplate jdbc) {
        this.accounts = accounts; this.chat = chat; this.jdbc = jdbc;
    }
    @GetMapping("/unread")
    public Unread count(Authentication auth) {
        var user = accounts.requireUser(auth);
        boolean customer = "CUSTOMER".equals(user.getRole());
        Long total = jdbc.queryForObject("""
            SELECT COUNT(*) FROM support_messages m JOIN support_rooms r ON r.id=m.room_id
            LEFT JOIN support_room_reads x ON x.room_id=r.id AND x.user_id=?
            WHERE m.sender_id<>? AND m.id>COALESCE(x.last_message_id,0)
              AND (?=FALSE OR r.customer_id=?)
            """, Long.class, user.getId(), user.getId(), customer, user.getId());
        return new Unread(total == null ? 0 : total);
    }
    @PostMapping("/rooms/{roomId}/read")
    @Transactional
    public void read(Authentication auth, @PathVariable long roomId, @Valid @RequestBody Read input) {
        chat.messages(auth, roomId, 0, 0);
        long user = accounts.requireUser(auth).getId();
        jdbc.queryForObject("SELECT id FROM support_rooms WHERE id=? FOR UPDATE", Long.class, roomId);
        Long available = jdbc.queryForObject("SELECT COALESCE(MAX(id),0) FROM support_messages WHERE room_id=? AND id<=?", Long.class, roomId, input.lastMessageId());
        int updated = jdbc.update("UPDATE support_room_reads SET last_message_id=CASE WHEN last_message_id<? THEN ? ELSE last_message_id END WHERE room_id=? AND user_id=?",
                available, available, roomId, user);
        if (updated == 0) jdbc.update("INSERT INTO support_room_reads(room_id,user_id,last_message_id) VALUES (?,?,?)", roomId, user, available);
    }
    public record Unread(long count) {}
    public record Read(@Min(0) long lastMessageId) {}
}
