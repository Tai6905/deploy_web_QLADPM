package com.modernshopflow.catalog.workspace;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SupportSocketTicketController {
    private final ChatController chat;
    private final SupportSocketTickets tickets;

    public SupportSocketTicketController(ChatController chat, SupportSocketTickets tickets) {
        this.chat = chat;
        this.tickets = tickets;
    }

    @PostMapping("/api/chat/rooms/{roomId}/socket-ticket")
    public ResponseEntity<TicketResponse> issue(@PathVariable long roomId, Authentication auth, HttpServletRequest request) {
        chat.messages(auth, roomId, 0, 0);
        var session = request.getSession(false);
        if (session == null) return ResponseEntity.status(401).build();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new TicketResponse(tickets.issue(session, auth, roomId)));
    }

    public record TicketResponse(String ticket) {}
}
