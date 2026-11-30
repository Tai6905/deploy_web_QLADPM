package com.modernshopflow.catalog.workspace;

import com.shopflow.backend.service.AccountService;
import jakarta.annotation.PreDestroy;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.ObjectMapper;

/** Uses the same rooms and messages as the REST interface, including across app instances. */
@Component
public class SupportSocketHandler extends TextWebSocketHandler {
    private final ChatController chat;
    private final AccountService accounts;
    private final SessionRegistry sessions;
    private final SupportSocketTickets tickets;
    private final ObjectMapper json;
    private final Semaphore capacity = new Semaphore(100);
    private final java.util.Set<String> permits = ConcurrentHashMap.newKeySet();
    private final ConcurrentHashMap<String, Client> clients = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Pending> pending = new ConcurrentHashMap<>();
    private final java.util.concurrent.ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(4, task -> {
        var thread = new Thread(task, "support-websocket"); thread.setDaemon(true); return thread;
    });

    public SupportSocketHandler(ChatController chat, AccountService accounts, SessionRegistry sessions, ObjectMapper json, SupportSocketTickets tickets) {
        this.chat = chat; this.accounts = accounts; this.sessions = sessions; this.json = json; this.tickets = tickets;
    }

    @Override public void afterConnectionEstablished(WebSocketSession socket) throws Exception {
        if (!capacity.tryAcquire()) { socket.close(CloseStatus.SERVICE_OVERLOAD); return; }
        permits.add(socket.getId());
        boolean registered = false;
        try {
            var params = UriComponentsBuilder.fromUri(socket.getUri()).build().getQueryParams();
            long room = Long.parseLong(params.getFirst("roomId"));
            long after = params.getFirst("afterId") == null ? 0 : Long.parseLong(params.getFirst("afterId"));
            if (room <= 0 || after < 0) throw new IllegalArgumentException();
            if (socket.getPrincipal() instanceof Authentication auth) {
                activate(socket, (HttpSession) socket.getAttributes().get("httpSession"), auth, room, after, false);
            } else {
                var waiting = new Pending(socket, room, after);
                pending.put(socket.getId(), waiting);
                waiting.future = scheduler.schedule(() -> expirePending(waiting), 10, TimeUnit.SECONDS);
                if (!pending.containsKey(socket.getId())) waiting.future.cancel(false);
            }
            registered = true;
        } catch (RuntimeException error) { socket.close(CloseStatus.POLICY_VIOLATION); }
        finally { if (!registered) { cleanup(socket); releasePermit(socket); } }
    }

    @Override protected void handleTextMessage(WebSocketSession socket, TextMessage frame) throws Exception {
        var client = clients.get(socket.getId());
        if (client == null) { authenticate(socket, frame); return; }
        if (!valid(client)) { socket.close(CloseStatus.POLICY_VIOLATION); return; }
        if (frame.getPayloadLength() > 16384) { socket.close(CloseStatus.TOO_BIG_TO_PROCESS); return; }
        try {
            var input = json.readValue(frame.getPayload(), Incoming.class);
            if (!"send".equals(input.type()) || input.body() == null || input.body().isBlank() || input.body().length() > 2000)
                throw new IllegalArgumentException();
            chat.send(client.auth, client.roomId, new ChatController.MessageInput(input.body()));
        } catch (RuntimeException error) { send(client, new Event("error", null, "Không gửi được tin nhắn.")); }
    }

    private void activate(WebSocketSession socket, HttpSession session, Authentication auth, long room, long after, boolean sendReady) throws IOException {
        var user = accounts.requireUser(auth);
        if (session == null || !(session.getAttribute("userId") instanceof Number id) || id.longValue() != user.getId())
            throw new IllegalArgumentException();
        var info = sessions.getSessionInformation(session.getId());
        if (info != null && info.isExpired()) throw new IllegalArgumentException();
        chat.messages(auth, room, after, 0); // checks room access before any message is sent
        var client = new Client(socket, session, auth, user.getId(), user.getRole(), room, after);
        clients.put(socket.getId(), client);
        if (sendReady) send(client, new Event("ready", null, null));
        client.future = scheduler.scheduleWithFixedDelay(() -> poll(client), 0, 1, TimeUnit.SECONDS);
        if (!socket.isOpen() || !clients.containsKey(socket.getId())) { client.future.cancel(false); cleanup(socket); }
    }

    private void authenticate(WebSocketSession socket, TextMessage frame) throws IOException {
        var waiting = pending.remove(socket.getId());
        if (waiting == null) { socket.close(CloseStatus.POLICY_VIOLATION); return; }
        if (waiting.future != null) waiting.future.cancel(false);
        boolean activated = false;
        try {
            if (frame.getPayloadLength() > 1024) throw new IllegalArgumentException();
            var input = json.readValue(frame.getPayload(), TicketFrame.class);
            if (!"authenticate".equals(input.type())) throw new IllegalArgumentException();
            var ticket = tickets.consume(input.ticket(), waiting.room);
            if (ticket == null) throw new IllegalArgumentException();
            activate(socket, ticket.session(), ticket.auth(), waiting.room, waiting.cursor, true);
            activated = true;
        } catch (RuntimeException error) { socket.close(CloseStatus.POLICY_VIOLATION); }
        finally { if (!activated) cleanup(socket); }
    }

    private void expirePending(Pending waiting) {
        if (!pending.remove(waiting.socket.getId(), waiting)) return;
        try { waiting.socket.close(CloseStatus.POLICY_VIOLATION); } catch (IOException ignored) {}
        releasePermit(waiting.socket);
    }

    private void poll(Client client) {
        try {
            if (!valid(client)) { client.socket.close(CloseStatus.POLICY_VIOLATION); cleanup(client.socket); return; }
            for (var message : chat.messages(client.auth, client.roomId, client.cursor, 0)) {
                if (message.id() <= client.cursor) continue;
                send(client, new Event("message", message, null)); client.cursor = message.id();
            }
        } catch (Exception error) {
            try { client.socket.close(CloseStatus.SERVER_ERROR); } catch (IOException ignored) {}
            cleanup(client.socket);
        }
    }
    private boolean valid(Client client) {
        try {
            Object id = client.session.getAttribute("userId");
            var info = sessions.getSessionInformation(client.session.getId());
            var user = accounts.requireUser(client.auth);
            return id instanceof Number number && number.longValue() == client.userId && user.getId() == client.userId
                    && client.role.equals(user.getRole()) && (info == null || !info.isExpired());
        } catch (RuntimeException error) { return false; }
    }
    private void send(Client client, Event event) throws IOException {
        synchronized (client.socket) { if (client.socket.isOpen()) client.socket.sendMessage(new TextMessage(json.writeValueAsString(event))); }
    }
    @Override public void afterConnectionClosed(WebSocketSession socket, CloseStatus status) { cleanup(socket); }
    @Override public void handleTransportError(WebSocketSession socket, Throwable error) throws Exception { socket.close(CloseStatus.SERVER_ERROR); cleanup(socket); }
    private void cleanup(WebSocketSession socket) {
        var waiting = pending.remove(socket.getId());
        if (waiting != null && waiting.future != null) waiting.future.cancel(false);
        var client = clients.remove(socket.getId());
        if (client != null && client.future != null) client.future.cancel(false);
        releasePermit(socket);
    }
    private void releasePermit(WebSocketSession socket) { if (permits.remove(socket.getId())) capacity.release(); }
    @PreDestroy public void shutdown() { scheduler.shutdownNow(); }
    private record Incoming(String type, String body) {}
    private record TicketFrame(String type, String ticket) {}
    private record Event(String type, ChatController.Message message, String error) {}
    private static final class Pending {
        final WebSocketSession socket; final long room; final long cursor; volatile ScheduledFuture<?> future;
        Pending(WebSocketSession socket, long room, long cursor) { this.socket = socket; this.room = room; this.cursor = cursor; }
    }
    private static final class Client {
        final WebSocketSession socket; final HttpSession session; final Authentication auth; final long userId;
        final String role; final long roomId; volatile long cursor; volatile ScheduledFuture<?> future;
        Client(WebSocketSession socket, HttpSession session, Authentication auth, long userId, String role, long roomId, long cursor) {
            this.socket = socket; this.session = session; this.auth = auth; this.userId = userId;
            this.role = role; this.roomId = roomId; this.cursor = cursor;
        }
    }
}
