import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Live WSS check. Credentials stay in process environment; URLs/logs never contain cookies or tickets.
 * Sends exactly one labelled diagnostic message to the supplied test customer's existing room.
 */
class VerifyDeployedSupportSocket {
    static final ObjectMapper json=new ObjectMapper();
    static final String site=System.getenv().getOrDefault("SHOPFLOW_URL","https://deploy-web-qladpm.vercel.app");
    static final String endpoint=System.getenv().getOrDefault("CHAT_WS_URL","wss://deploywebqladpm-production.up.railway.app/ws/support");
    static final HttpClient rest=HttpClient.newBuilder().cookieHandler(new CookieManager(null,CookiePolicy.ACCEPT_ALL))
        .connectTimeout(Duration.ofSeconds(20)).build();
    // Deliberately no cookies on the direct WebSocket connection: browser cross-domain behavior.
    static final HttpClient direct=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();
    static final List<Channel> channels=new ArrayList<>();
    static String csrf;
    static JsonNode request(String path,String method,Object body) throws Exception {
        var builder=HttpRequest.newBuilder(URI.create(site+"/backend"+path)).timeout(Duration.ofSeconds(25))
            .header("Accept","application/json").header("Content-Type","application/json").header("Origin",site);
        if(csrf!=null && !method.equals("GET")) builder.header("X-XSRF-TOKEN",csrf);
        var response=rest.send(builder.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(),HttpResponse.BodyHandlers.ofString());
        if(response.statusCode()!=200 && response.statusCode()!=204) throw new IllegalStateException("HTTP "+response.statusCode()+" at "+path);
        var result=response.body().isBlank()?json.createObjectNode():json.readTree(response.body());
        if(result.has("csrfToken")) csrf=result.get("csrfToken").asText();
        return result;
    }
    static final class Channel implements WebSocket.Listener {
        final BlockingQueue<JsonNode> events=new LinkedBlockingQueue<>();
        final CompletableFuture<Integer> closed=new CompletableFuture<>();
        final StringBuilder text=new StringBuilder();
        WebSocket socket;
        @Override public void onOpen(WebSocket ws){ws.request(1);}
        @Override public CompletionStage<?> onText(WebSocket ws,CharSequence data,boolean last) {
            text.append(data);
            if(last){events.add(json.readTree(text.toString()));text.setLength(0);}
            ws.request(1);return null;
        }
        @Override public CompletionStage<?> onClose(WebSocket ws,int status,String reason){closed.complete(status);return null;}
        @Override public void onError(WebSocket ws,Throwable error){closed.completeExceptionally(error);}
        JsonNode message(String expected) throws Exception {
            long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(12);
            while(System.nanoTime()<until) {
                var value=events.poll(1,TimeUnit.SECONDS);
                if(value!=null && "message".equals(value.path("type").asText())
                        && expected.equals(value.path("message").path("body").asText())) return value.get("message");
            }
            throw new IllegalStateException("Timed out waiting for the labelled diagnostic message");
        }
        JsonNode event(String type) throws Exception {
            long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(12);
            while(System.nanoTime()<until) {
                var value=events.poll(1,TimeUnit.SECONDS);
                if(value!=null && type.equals(value.path("type").asText())) return value;
            }
            throw new IllegalStateException("Timed out waiting for WebSocket event: "+type);
        }
    }
    static Channel connect(String uri,String origin) throws Exception {
        var channel=new Channel();
        channel.socket=direct.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(20)).header("Origin",origin)
            .buildAsync(URI.create(uri),channel).get(25,TimeUnit.SECONDS);
        channels.add(channel);return channel;
    }
    static void authenticate(Channel channel,String ticket) {
        channel.socket.sendText(json.writeValueAsString(Map.of("type","authenticate","ticket",ticket)),true).join();
    }
    public static void main(String[] args) throws Exception {
        String email=System.getenv("WS_TEST_EMAIL"),password=System.getenv("WS_TEST_PASSWORD");
        if(email==null || password==null) throw new IllegalStateException("Set the authorized test account in WS_TEST_EMAIL and WS_TEST_PASSWORD");
        if(!URI.create(site).getScheme().equals("https") || !URI.create(endpoint).getScheme().equals("wss")) throw new IllegalArgumentException("Live test requires HTTPS and WSS");
        boolean signed=false;
        try {
            var user=request("/api/auth/login","POST",Map.of("email",email,"password",password));signed=true;
            if(!"CUSTOMER".equals(user.path("role").asText())) throw new IllegalStateException("A customer test account is required");
            if(!request("/api/auth/session","GET",null).path("authenticated").asBoolean()) throw new IllegalStateException("Session missing");
            var rooms=request("/api/chat/rooms","GET",null);
            if(rooms.isEmpty()) throw new IllegalStateException("Test account has no existing support room; no room was created");
            long room=rooms.get(0).get("id").asLong();
            var messages=request("/api/chat/rooms/"+room+"/messages","GET",null);
            long after=messages.isEmpty()?0:messages.get(messages.size()-1).get("id").asLong();
            String uri=endpoint+"?roomId="+room+"&afterId="+after;
            String path="/api/chat/rooms/"+room+"/socket-ticket";
            String ticketA=request(path,"POST",Map.of()).get("ticket").asText();
            Channel first=connect(uri,site);authenticate(first,ticketA);first.event("ready");
            String ticketB=request(path,"POST",Map.of()).get("ticket").asText();
            Channel second=connect(uri,site);authenticate(second,ticketB);second.event("ready");
            System.out.println("PASS: two direct WSS connections upgraded and authenticated without Railway cookies or URL credentials.");
            Channel replay=connect(uri,site);authenticate(replay,ticketA);
            if(replay.closed.get(12,TimeUnit.SECONDS)!=1008) throw new IllegalStateException("Ticket replay was not rejected");
            replay.socket.abort();
            boolean originRejected=false;
            try {Channel invalid=connect(uri,"https://untrusted.example");invalid.socket.abort();}
            catch(ExecutionException error) {
                if(error.getCause() instanceof WebSocketHandshakeException rejected && rejected.getResponse().statusCode()==403) originRejected=true;
                else throw error;
            }
            if(!originRejected) throw new IllegalStateException("Untrusted origin was not rejected");
            System.out.println("PASS: reused ticket closed with 1008; untrusted origin rejected with HTTP 403.");
            String marker=UUID.randomUUID().toString().substring(0,8);
            String body="[KIỂM THỬ WEBSOCKET "+marker+"] Xác nhận gửi/nhận trực tiếp qua WSS sau bản sửa deploy. Không cần xử lý tin này.";
            long started=System.nanoTime();
            first.socket.sendText(json.writeValueAsString(Map.of("type","send","body",body)),true).join();
            JsonNode own=first.message(body),received=second.message(body);
            if(!body.equals(own.path("body").asText()) || !body.equals(received.path("body").asText()) || own.path("id").asLong()!=received.path("id").asLong())
                throw new IllegalStateException("Live message did not match both WebSocket events");
            long elapsed=TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started);
            System.out.println("PASS: one labelled diagnostic message sent via WSS and received by both sockets in "+elapsed+" ms; no REST polling used.");
            request("/api/auth/logout","POST",Map.of());signed=false;
            if(first.closed.get(12,TimeUnit.SECONDS)!=1008 || second.closed.get(12,TimeUnit.SECONDS)!=1008) throw new IllegalStateException("Logout did not revoke active sockets");
            System.out.println("PASS: logout revoked both WebSocket connections. Test account signed out.");
        } finally {
            for(Channel channel:channels) if(channel.socket!=null) channel.socket.abort();
            if(signed) try {request("/api/auth/logout","POST",Map.of());} catch(Exception ignored) {}
        }
    }
}
