package com.modernshopflow.catalog.workspace;

import com.modernshopflow.catalog.domain.CatalogNotFoundException;
import com.shopflow.backend.entity.User;
import com.shopflow.backend.service.AccountService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/chat/rooms")
public class ChatController {
    private final JdbcTemplate jdbc;
    private final AccountService accounts;
    public ChatController(JdbcTemplate jdbc, AccountService accounts) { this.jdbc=jdbc; this.accounts=accounts; }
    public record Room(long id,long customerId,String customerName,String subject,OffsetDateTime updatedAt,String lastMessage) {}
    public record Message(long id,long roomId,long senderId,String senderName,String body,OffsetDateTime createdAt,String attachmentUrl) {}
    public record RoomInput(@NotBlank @Size(max=255) String subject) {}
    public record MessageInput(@NotBlank @Size(max=2000) String body) {}
    private static final String ROOMS = """
        SELECT r.*,u.display_name,
            (SELECT m.body FROM support_messages m WHERE m.room_id=r.id ORDER BY m.id DESC LIMIT 1) AS last_message
        FROM support_rooms r JOIN users u ON u.id=r.customer_id
        """;
    private User actor(Authentication auth) {
        User user=accounts.requireUser(auth);
        if (!Set.of("CUSTOMER","SHOP_OWNER","SALES_STAFF").contains(user.getRole())) throw new AccessDeniedException("Không có quyền truy cập hỗ trợ.");
        return user;
    }
    private boolean support(User user) { return !"CUSTOMER".equals(user.getRole()); }
    private Room room(long id) {
        var result=jdbc.query(ROOMS+" WHERE r.id=?",(rs,row)->new Room(rs.getLong("id"),rs.getLong("customer_id"),
            rs.getString("display_name"),rs.getString("subject"),rs.getObject("updated_at",OffsetDateTime.class),rs.getString("last_message")),id);
        if (result.isEmpty()) throw new CatalogNotFoundException("Không tìm thấy cuộc trò chuyện.");
        return result.getFirst();
    }
    private Room authorize(long id,User actor) {
        Room room=room(id);
        if (!support(actor) && room.customerId()!=actor.getId()) throw new AccessDeniedException("Không có quyền truy cập cuộc trò chuyện.");
        return room;
    }
    @GetMapping public List<Room> list(Authentication auth) {
        User user=actor(auth);
        return jdbc.query(ROOMS+(support(user)?"":" WHERE r.customer_id=?")+" ORDER BY r.updated_at DESC,r.id DESC",
            (rs,row)->new Room(rs.getLong("id"),rs.getLong("customer_id"),rs.getString("display_name"),rs.getString("subject"),
                rs.getObject("updated_at",OffsetDateTime.class),rs.getString("last_message")),support(user)?new Object[]{}:new Object[]{user.getId()});
    }
    @PostMapping @Transactional public Room create(Authentication auth,@Valid @RequestBody RoomInput input) {
        User user=actor(auth);
        if (support(user)) throw new AccessDeniedException("Khách hàng mở cuộc trò chuyện hỗ trợ.");
        // Lock the customer so simultaneous opens reuse the same conversation.
        jdbc.queryForObject("SELECT id FROM users WHERE id=? FOR UPDATE",Long.class,user.getId());
        var existing=jdbc.queryForList("SELECT id FROM support_rooms WHERE customer_id=?",Long.class,user.getId());
        if (!existing.isEmpty()) return room(existing.getFirst());
        var key=new GeneratedKeyHolder();
        jdbc.update(connection->{var statement=connection.prepareStatement("INSERT INTO support_rooms(customer_id,subject) VALUES(?,?)",new String[]{"id"});
            statement.setLong(1,user.getId());statement.setString(2,input.subject().trim());return statement;},key);
        if (key.getKey()==null) throw new IllegalStateException("Room ID was not returned");
        return room(key.getKey().longValue());
    }
    @GetMapping("/{id}/messages") public List<Message> messages(Authentication auth,@PathVariable long id,
            @RequestParam(defaultValue="0") long afterId,@RequestParam(defaultValue="0") long beforeId) {
        authorize(id,actor(auth));
        if (afterId<0 || beforeId<0 || (afterId>0 && beforeId>0)) throw new IllegalArgumentException("Invalid message cursor");
        boolean newest=afterId==0;
        List<Message> result=new ArrayList<>(jdbc.query("SELECT m.*,u.display_name,(SELECT a.id FROM support_message_media a WHERE a.message_id=m.id) AS attachment_id FROM support_messages m JOIN users u ON u.id=m.sender_id WHERE m.room_id=? AND m.id>?"
            +(beforeId>0?" AND m.id<?":"")+" ORDER BY m.id "+(newest?"DESC":"ASC")+" LIMIT 100",
            (rs,row)->new Message(rs.getLong("id"),rs.getLong("room_id"),rs.getLong("sender_id"),rs.getString("display_name"),
                rs.getString("body"),rs.getObject("created_at",OffsetDateTime.class),rs.getObject("attachment_id") == null ? rs.getString("link_attachment_url") : "/api/chat/rooms/"+id+"/media/"+rs.getLong("attachment_id")),beforeId>0?new Object[]{id,afterId,beforeId}:new Object[]{id,afterId}));
        if (newest) Collections.reverse(result);
        return result;
    }
    @PostMapping("/{id}/messages") @Transactional public Message send(Authentication auth,@PathVariable long id,@Valid @RequestBody MessageInput input) {
        User user=actor(auth);authorize(id,user);
        jdbc.queryForObject("SELECT id FROM support_rooms WHERE id=? FOR UPDATE",Long.class,id);
        var key=new GeneratedKeyHolder();
        jdbc.update(connection->{var statement=connection.prepareStatement("INSERT INTO support_messages(room_id,sender_id,body) VALUES(?,?,?)",new String[]{"id"});
            statement.setLong(1,id);statement.setLong(2,user.getId());statement.setString(3,input.body().trim());return statement;},key);
        if (key.getKey()==null) throw new IllegalStateException("Message ID was not returned");
        jdbc.update("UPDATE support_rooms SET resolved=FALSE,updated_at=CURRENT_TIMESTAMP WHERE id=?",id);
        return jdbc.queryForObject("SELECT created_at FROM support_messages WHERE id=?",(rs,row)->new Message(key.getKey().longValue(),id,user.getId(),user.getDisplayName(),input.body().trim(),rs.getObject("created_at",OffsetDateTime.class),null),key.getKey().longValue());
    }
}
