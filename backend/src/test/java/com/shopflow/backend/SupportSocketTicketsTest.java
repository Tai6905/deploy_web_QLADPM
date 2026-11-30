package com.shopflow.backend;

import com.modernshopflow.catalog.workspace.SupportSocketTickets;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import static org.junit.jupiter.api.Assertions.*;

class SupportSocketTicketsTest {
    @Test void ticketIsBoundToRoomAndSingleUse() {
        var tickets = new SupportSocketTickets();
        var session = new MockHttpSession(); session.setAttribute("userId", 1L);
        var auth = UsernamePasswordAuthenticationToken.authenticated("test", null, java.util.List.of());
        String token = tickets.issue(session, auth, 12);
        assertNull(tickets.consume(token, 13));
        assertNull(tickets.consume(token, 12));
        token = tickets.issue(session, auth, 12);
        assertNotNull(tickets.consume(token, 12));
        assertNull(tickets.consume(token, 12));
    }

    @Test void invalidatedSessionCannotUseTicket() {
        var tickets = new SupportSocketTickets();
        var session = new MockHttpSession(); session.setAttribute("userId", 1L);
        var auth = UsernamePasswordAuthenticationToken.authenticated("test", null, java.util.List.of());
        String token = tickets.issue(session, auth, 12);
        session.invalidate();
        assertNull(tickets.consume(token, 12));
    }
}
