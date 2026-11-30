package com.modernshopflow.catalog.web;

import com.modernshopflow.catalog.api.*;
import com.modernshopflow.catalog.domain.CatalogNotFoundException;
import com.modernshopflow.catalog.workspace.ChatController;
import com.modernshopflow.catalog.workspace.ChatUnreadController;
import com.shopflow.backend.service.AccountService;
import jakarta.validation.Valid;
import java.time.OffsetDateTime;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/** USA-08 API shares support rooms, realtime messages, images and per-user read cursors. */
@RestController
@RequestMapping("/conversations")
public class ConversationController {
    private final ChatController chat;
    private final ChatUnreadController reads;
    private final AccountService accounts;
    private final JdbcTemplate jdbc;
    public ConversationController(ChatController chat,ChatUnreadController reads,AccountService accounts,JdbcTemplate jdbc) {
        this.chat=chat;this.reads=reads;this.accounts=accounts;this.jdbc=jdbc;
    }
    private long actor(Authentication auth,Long requested) {
        var user=accounts.requireUser(auth);
        if(requested!=null && requested!=user.getId()) throw new AccessDeniedException("Identity must match the session");
        if(!Set.of("CUSTOMER","SHOP_OWNER","SALES_STAFF").contains(user.getRole())) throw new AccessDeniedException("Chat access denied");
        return user.getId();
    }
    private void staff(Authentication auth) {
        if(!Set.of("SHOP_OWNER","SALES_STAFF").contains(accounts.requireUser(auth).getRole())) throw new AccessDeniedException("Support staff required");
    }
    private void page(int page,int size) {
        if(page<0 || size<1 || size>100 || page>Integer.MAX_VALUE/size) throw new IllegalArgumentException("Invalid pagination");
    }
    private long roomOwner(Authentication auth,long id) {
        chat.messages(auth,id,0,0);
        return jdbc.queryForObject("SELECT customer_id FROM support_rooms WHERE id=?",Long.class,id);
    }
    private void references(Long product,Long order,long owner) {
        if(product!=null && jdbc.queryForObject("SELECT COUNT(*) FROM products WHERE id=? AND is_deleted=FALSE",Long.class,product)!=1) throw new CatalogNotFoundException("Product was not found");
        if(order!=null && jdbc.queryForObject("SELECT COUNT(*) FROM orders WHERE id=? AND customer_id=?",Long.class,order,owner)!=1) throw new CatalogNotFoundException("Order was not found for this customer");
    }
    @PostMapping @ResponseStatus(org.springframework.http.HttpStatus.CREATED) @Transactional
    public ConversationListItem create(Authentication auth,@RequestParam(required=false) Long userId,@Valid @RequestBody CreateConversationRequest input) {
        long user=actor(auth,userId);
        references(input.relatedProductId(),input.relatedOrderId(),user);
        var room=chat.create(auth,new ChatController.RoomInput(input.subject()==null || input.subject().isBlank()?"Tư vấn và hỗ trợ":input.subject().trim()));
        jdbc.update("UPDATE support_rooms SET related_product_id=COALESCE(?,related_product_id),related_order_id=COALESCE(?,related_order_id),resolved=FALSE WHERE id=?",input.relatedProductId(),input.relatedOrderId(),room.id());
        if(input.firstMessage()!=null) send(auth,room.id(),userId,input.firstMessage());
        return view(room.id(),user);
    }
    @GetMapping
    public PageResponse<ConversationListItem> list(Authentication auth,@RequestParam(required=false) Long userId,@RequestParam(defaultValue="false") boolean isAdmin,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        long user=actor(auth,userId);
        if(isAdmin) staff(auth);
        page(page,size);
        var rooms=chat.list(auth);long total=rooms.size();
        var items=rooms.stream().skip((long)page*size).limit(size).map(room->view(room.id(),user)).toList();
        return new PageResponse<>(items,page,size,total,(int)(total/size+(total%size==0?0:1)));
    }
    @GetMapping("/{id}/messages") @Transactional
    public PageResponse<ChatMessageResponse> messages(Authentication auth,@PathVariable long id,@RequestParam(required=false) Long userId,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="50") int size) {
        actor(auth,userId);roomOwner(auth,id);page(page,size);
        long total=jdbc.queryForObject("SELECT COUNT(*) FROM support_messages WHERE room_id=?",Long.class,id);
        var items=jdbc.query("SELECT m.*,u.display_name,(SELECT a.id FROM support_message_media a WHERE a.message_id=m.id) AS media_id FROM support_messages m JOIN users u ON u.id=m.sender_id WHERE room_id=? ORDER BY m.id LIMIT ? OFFSET ?",(rs,n)->new ChatMessageResponse(rs.getLong("id"),id,rs.getLong("sender_id"),rs.getString("display_name"),rs.getString("message_type"),rs.getString("body"),rs.getObject("media_id")==null?rs.getString("link_attachment_url"):"/api/chat/rooms/"+id+"/media/"+rs.getLong("media_id"),rs.getObject("ref_product_id",Long.class),rs.getObject("ref_order_id",Long.class),false,rs.getObject("created_at",OffsetDateTime.class)),id,size,page*size);
        if(!items.isEmpty()) reads.read(auth,id,new ChatUnreadController.Read(items.getLast().id()));
        return new PageResponse<>(items,page,size,total,(int)(total/size+(total%size==0?0:1)));
    }
    @PostMapping("/{id}/messages") @ResponseStatus(org.springframework.http.HttpStatus.CREATED) @Transactional
    public ChatMessageResponse send(Authentication auth,@PathVariable long id,@RequestParam(required=false) Long userId,@Valid @RequestBody SendMessageRequest input) {
        long user=actor(auth,userId),owner=roomOwner(auth,id);
        String type=input.messageType().toUpperCase(java.util.Locale.ROOT);
        if(!Set.of("TEXT","IMAGE","PRODUCT_REF","ORDER_REF").contains(type)) throw new IllegalArgumentException("Invalid message type");
        if("PRODUCT_REF".equals(type) && input.refProductId()==null || "ORDER_REF".equals(type) && input.refOrderId()==null) throw new IllegalArgumentException("Missing message reference");
        references(input.refProductId(),input.refOrderId(),owner);
        if("IMAGE".equals(type)) UserProfileController.requireSafeUrl(input.attachmentUrl());
        else if(input.attachmentUrl()!=null) throw new IllegalArgumentException("Image URL requires IMAGE type");
        var result=chat.send(auth,id,new ChatController.MessageInput(input.content()));
        jdbc.update("UPDATE support_messages SET message_type=?,ref_product_id=?,ref_order_id=?,link_attachment_url=? WHERE id=?",type,input.refProductId(),input.refOrderId(),input.attachmentUrl(),result.id());
        return new ChatMessageResponse(result.id(),id,user,result.senderName(),type,result.body(),input.attachmentUrl(),input.refProductId(),input.refOrderId(),false,result.createdAt());
    }
    @PatchMapping("/{id}/assign") @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT) @Transactional
    public void assign(Authentication auth,@PathVariable long id,@RequestParam long adminId) {
        staff(auth);roomOwner(auth,id);
        if(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE id=? AND is_active=TRUE AND role IN ('SHOP_OWNER','SALES_STAFF')",Long.class,adminId)!=1) throw new CatalogNotFoundException("Active support staff was not found");
        jdbc.update("UPDATE support_rooms SET admin_id=?,updated_at=CURRENT_TIMESTAMP WHERE id=?",adminId,id);
    }
    @PatchMapping("/{id}/resolve") @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void resolve(Authentication auth,@PathVariable long id) {
        staff(auth);roomOwner(auth,id);jdbc.update("UPDATE support_rooms SET resolved=TRUE,updated_at=CURRENT_TIMESTAMP WHERE id=?",id);
    }
    private ConversationListItem view(long id,long user) {
        return jdbc.queryForObject("SELECT r.*,u.display_name,a.display_name AS admin_name,p.name AS product_name,CAST(o.order_ref AS VARCHAR) AS order_code,(SELECT body FROM support_messages WHERE room_id=r.id ORDER BY id DESC LIMIT 1) AS preview,EXISTS(SELECT 1 FROM support_messages m WHERE m.room_id=r.id AND m.sender_id<>? AND m.id>COALESCE((SELECT last_message_id FROM support_room_reads WHERE room_id=r.id AND user_id=?),0)) AS unread FROM support_rooms r JOIN users u ON u.id=r.customer_id LEFT JOIN users a ON a.id=r.admin_id LEFT JOIN products p ON p.id=r.related_product_id LEFT JOIN orders o ON o.id=r.related_order_id WHERE r.id=?",(rs,n)->new ConversationListItem(id,rs.getLong("customer_id"),rs.getString("display_name"),rs.getObject("admin_id",Long.class),rs.getString("admin_name"),rs.getString("subject"),rs.getObject("related_product_id",Long.class),rs.getString("product_name"),rs.getObject("related_order_id",Long.class),rs.getString("order_code"),rs.getBoolean("resolved"),rs.getBoolean("unread"),rs.getString("preview"),rs.getObject("updated_at",OffsetDateTime.class)),user,user,id);
    }
}
