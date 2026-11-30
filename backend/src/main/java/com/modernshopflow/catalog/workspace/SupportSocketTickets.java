package com.modernshopflow.catalog.workspace;

import jakarta.servlet.http.HttpSession;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

/** Short-lived, single-use credentials, bound to the original authenticated session. */
@Component
public class SupportSocketTickets {
    private final SecureRandom random = new SecureRandom();
    private final ConcurrentHashMap<String, Ticket> tickets = new ConcurrentHashMap<>();

    public synchronized String issue(HttpSession session, Authentication auth, long roomId) {
        tickets.entrySet().removeIf(entry -> entry.getValue().expires().isBefore(Instant.now()));
        if (tickets.size() >= 10000) throw new IllegalStateException("Too many pending connection tickets");
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        tickets.put(token, new Ticket(session, auth, roomId, Instant.now().plusSeconds(30)));
        return token;
    }

    public Ticket consume(String token, long roomId) {
        if (token == null || token.length() != 43) return null;
        Ticket ticket = tickets.remove(token);
        if (ticket == null || ticket.roomId() != roomId || !Instant.now().isBefore(ticket.expires())) return null;
        try {
            return ticket.session().getAttribute("userId") == null ? null : ticket;
        } catch (IllegalStateException invalidated) { return null; }
    }

    public record Ticket(HttpSession session, Authentication auth, long roomId, Instant expires) {}
}
