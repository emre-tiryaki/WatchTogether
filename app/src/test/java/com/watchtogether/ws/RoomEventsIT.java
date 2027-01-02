package com.watchtogether.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.watchtogether.domain.RoomStatus;
import com.watchtogether.room.RoomEvent;
import com.watchtogether.room.RoomEventPublisher;
import com.watchtogether.room.RoomService;
import com.watchtogether.room.RoomView;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.socket.messaging.WebSocketStompClient;

import java.lang.reflect.Type;
import java.net.CookieManager;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Live updates end to end: real server, real login sessions and a real STOMP client. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:room-events;DB_CLOSE_DELAY=-1", "tmdb.api-key="})
class RoomEventsIT {

    private static final int TIMEOUT_SECONDS = 10;
    private static final String PASSWORD = "secret1";
    private static final AtomicInteger SEQUENCE = new AtomicInteger();

    @LocalServerPort
    private int port;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private RoomService rooms;
    @Autowired
    private RoomEventPublisher publisher;
    @Autowired
    private TransactionTemplate transaction;

    private final ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
    private final WebSocketStompClient stomp = new WebSocketStompClient(new StandardWebSocketClient());
    private final List<Socket> sockets = new ArrayList<>();

    @BeforeEach
    void startClient() {
        scheduler.initialize();
        stomp.setTaskScheduler(scheduler);
        MappingJackson2MessageConverter converter = new MappingJackson2MessageConverter();
        converter.setObjectMapper(json);
        stomp.setMessageConverter(converter);
    }

    @AfterEach
    void stopClient() {
        sockets.stream().filter(s -> s.session.isConnected()).forEach(s -> s.session.disconnect());
        scheduler.shutdown();
    }

    @Test
    void membersReceiveEveryEventOfTheirRoom() throws Exception {
        Browser alice = new Browser("alice");
        Browser bob = new Browser("bob");
        Browser carol = new Browser("carol");
        String code = alice.createRoom();
        String room = "/api/rooms/" + code;
        bob.post(room + "/join", "");
        Socket aliceSocket = connect(alice).subscribe(code);
        Socket bobSocket = connect(bob).subscribe(code);

        carol.post(room + "/join", "");
        alice.post(room + "/start", "");
        JsonNode deck = alice.get(room + "/deck");
        for (JsonNode movie : deck) {
            String vote = "{\"movieId\":" + movie.get("id") + ",\"choice\":\"WANT\"}";
            alice.post(room + "/swipe", vote);
            bob.post(room + "/swipe", vote);
            carol.post(room + "/swipe", vote);
        }

        for (Socket socket : List.of(aliceSocket, bobSocket)) {
            JsonNode joined = socket.nextEvent("MEMBER_JOINED");
            assertThat(joined.fieldNames()).toIterable().containsExactly("type", "code", "room");
            assertThat(joined.get("code").asText()).isEqualTo(code);
            assertThat(joined.get("room").get("members").findValuesAsText("username"))
                    .containsExactly(alice.username, bob.username, carol.username);
            assertThat(socket.nextEvent("STARTED").get("room").get("status").asText()).isEqualTo("SWIPING");
            assertThat(socket.nextEvent("PROGRESS").get("room").get("members").findValuesAsText("swipes"))
                    .containsExactly("1", "0", "0");
            assertThat(socket.nextEvent("PROGRESS").get("room").get("members").findValuesAsText("swipes"))
                    .containsExactly("1", "1", "0");
            for (int vote = 3; vote < 3 * deck.size(); vote++) {
                socket.nextEvent("PROGRESS");
            }
            assertThat(socket.nextEvent("FINISHED").get("room")).isEqualTo(alice.get(room));
        }
    }

    /** Many events at once, because the outbound threads only swap events that wait at the same time. */
    @Test
    void aBurstOfEventsArrivesInOrder() throws Exception {
        Browser alice = new Browser("alice");
        String code = alice.createRoom();
        Socket socket = connect(alice).subscribe(code);

        for (int i = 0; i < 200; i++) {
            publisher.publish(new RoomEvent(RoomEvent.Type.PROGRESS, code,
                    new RoomView(code, RoomStatus.SWIPING, alice.username, List.of(), i, null, false, i)));
        }

        for (int i = 0; i < 200; i++) {
            assertThat(socket.nextEvent("PROGRESS").get("room").get("deckSize").asInt()).isEqualTo(i);
        }
    }

    @Test
    void theServerOffersHeartbeats() throws Exception {
        assertThat(connect(new Browser("alice")).connected.get().getHeartbeat()).containsExactly(10_000, 10_000);
    }

    @Test
    void aNonMemberCannotSubscribe() throws Exception {
        String code = new Browser("alice").createRoom();

        assertSubscriptionRejected(new Browser("mallory"), "/topic/rooms/" + code);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/topic/rooms/*", "/topic/**", "/topic/rooms/??????", "/topic/rooms/ZZZZZZ",
            "/topic/rooms/nope", "/topic/other", "/user/queue/x"})
    void evenAMemberCannotSubscribeToAnythingElse(String destination) throws Exception {
        Browser alice = new Browser("alice");
        alice.createRoom();

        assertSubscriptionRejected(alice, destination);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/topic/rooms/", "/app/rooms/"})
    void aMemberCannotSend(String prefix) throws Exception {
        Browser alice = new Browser("alice");
        Browser bob = new Browser("bob");
        String code = alice.createRoom();
        Socket aliceSocket = connect(alice).subscribe(code);
        bob.post("/api/rooms/" + code + "/join", "");
        aliceSocket.nextEvent("MEMBER_JOINED");
        Socket bobSocket = connect(bob).subscribe(code);

        bobSocket.session.send(prefix + code, json.createObjectNode().put("type", "FORGED"));

        bobSocket.assertRejected();
        alice.post("/api/rooms/" + code + "/start", "");
        aliceSocket.nextEvent("STARTED");
    }

    @Test
    void anAnonymousClientCannotConnect() {
        assertHandshakeRejected(new WebSocketHttpHeaders(), 401);
    }

    @Test
    void anotherSiteCannotConnectWithTheSessionOfTheUser() throws Exception {
        WebSocketHttpHeaders headers = new Browser("alice").handshakeHeaders();
        headers.setOrigin("https://evil.example");

        assertHandshakeRejected(headers, 403);
    }

    @Test
    void theOwnSiteCanConnect() throws Exception {
        WebSocketHttpHeaders headers = new Browser("alice").handshakeHeaders();
        headers.setOrigin("http://localhost:" + port);

        assertThat(connect(headers).session.isConnected()).isTrue();
    }

    @Test
    void aRemovedMemberIsToldAndThenHearsNothingMore() throws Exception {
        Browser alice = new Browser("alice");
        Browser bob = new Browser("bob");
        String code = alice.createRoom();
        bob.post("/api/rooms/" + code + "/join", "");
        Socket aliceSocket = connect(alice).subscribe(code);
        Socket bobSocket = connect(bob).subscribe(code);

        rooms.removeMember(code, alice.id, bob.username);
        new Browser("carol").post("/api/rooms/" + code + "/join", "");

        for (Socket socket : List.of(aliceSocket, bobSocket)) {
            assertThat(socket.nextEvent("MEMBER_LEFT").get("room").get("members").findValuesAsText("username"))
                    .containsExactly(alice.username);
        }
        aliceSocket.nextEvent("MEMBER_JOINED");
        assertThat(bobSocket.events.poll(500, TimeUnit.MILLISECONDS)).isNull();
    }

    @Test
    void aRolledBackChangeIsNotPublished() throws Exception {
        Browser alice = new Browser("alice");
        Browser bob = new Browser("bob");
        Browser carol = new Browser("carol");
        String code = alice.createRoom();
        Socket socket = connect(alice).subscribe(code);

        transaction.executeWithoutResult(status -> {
            rooms.join(code, bob.id);
            status.setRollbackOnly();
        });
        carol.post("/api/rooms/" + code + "/join", "");

        assertThat(socket.nextEvent("MEMBER_JOINED").get("room").get("members").findValuesAsText("username"))
                .containsExactly(alice.username, carol.username);
    }

    @Test
    void logoutClosesTheSocket() throws Exception {
        Browser alice = new Browser("alice");
        CompletableFuture<CloseStatus> closed = openRawSocket(alice);

        alice.post("/api/auth/logout", "");

        assertThat(await(closed).getCode()).isEqualTo(CloseStatus.POLICY_VIOLATION.getCode());
    }

    /** A login in the same browser changes the session id, so a later logout would no longer find the socket. */
    @Test
    void anotherLoginInTheSameSessionClosesTheSocket() throws Exception {
        Browser alice = new Browser("alice");
        CompletableFuture<CloseStatus> closed = openRawSocket(alice);

        alice.post("/api/auth/login", alice.credentials());

        assertThat(await(closed).getCode()).isEqualTo(CloseStatus.POLICY_VIOLATION.getCode());
    }

    private void assertSubscriptionRejected(Browser browser, String destination) throws Exception {
        Socket socket = connect(browser);
        socket.session.subscribe(destination, socket);
        socket.assertRejected();
    }

    private void assertHandshakeRejected(WebSocketHttpHeaders headers, int status) {
        assertThatThrownBy(() -> connect(headers)).rootCause().hasMessageContaining("[" + status + "]");
    }

    private Socket connect(Browser browser) throws Exception {
        return connect(browser.handshakeHeaders());
    }

    private Socket connect(WebSocketHttpHeaders headers) throws Exception {
        Socket socket = new Socket();
        socket.session = await(stomp.connectAsync(url("ws", "/ws"), headers, new StompHeaders(), socket));
        sockets.add(socket);
        return socket;
    }

    /** The STOMP client hides the close status. */
    private CompletableFuture<CloseStatus> openRawSocket(Browser browser) throws Exception {
        CompletableFuture<CloseStatus> closed = new CompletableFuture<>();
        await(new StandardWebSocketClient().execute(new TextWebSocketHandler() {
            @Override
            public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
                closed.complete(status);
            }
        }, browser.handshakeHeaders(), URI.create(url("ws", "/ws"))));
        return closed;
    }

    private String url(String scheme, String path) {
        return scheme + "://localhost:" + port + path;
    }

    private static <T> T await(CompletableFuture<T> future) throws Exception {
        return future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }

    /** One STOMP connection, with everything it received. */
    private static class Socket extends StompSessionHandlerAdapter implements StompFrameHandler {

        private final CompletableFuture<StompHeaders> connected = new CompletableFuture<>();
        private final CompletableFuture<String> error = new CompletableFuture<>();
        private final CompletableFuture<Throwable> connectionLost = new CompletableFuture<>();
        private final BlockingQueue<JsonNode> events = new LinkedBlockingQueue<>();
        private StompSession session;

        Socket subscribe(String code) throws Exception {
            StompHeaders headers = new StompHeaders();
            headers.setDestination("/topic/rooms/" + code);
            headers.setReceipt("subscribed");
            CompletableFuture<Void> active = new CompletableFuture<>();
            session.subscribe(headers, this).addReceiptTask(() -> active.complete(null));
            await(active);
            return this;
        }

        JsonNode nextEvent(String type) throws Exception {
            JsonNode event = events.poll(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            assertThat(event).as("event " + type).isNotNull();
            assertThat(event.get("type").asText()).isEqualTo(type);
            return event;
        }

        void assertRejected() throws Exception {
            assertThat(await(error)).isEqualTo("Not allowed");
            await(connectionLost);
            assertThat(session.isConnected()).isFalse();
        }

        @Override
        public void afterConnected(StompSession session, StompHeaders headers) {
            connected.complete(headers);
        }

        @Override
        public Type getPayloadType(StompHeaders headers) {
            return JsonNode.class;
        }

        /** Without a subscription header it is an ERROR frame. */
        @Override
        public void handleFrame(StompHeaders headers, Object payload) {
            if (headers.getSubscription() == null) {
                error.complete(headers.getFirst("message"));
            } else {
                events.add((JsonNode) payload);
            }
        }

        @Override
        public void handleTransportError(StompSession session, Throwable exception) {
            connectionLost.complete(exception);
        }
    }

    /** A registered user with its cookies. */
    private class Browser {

        private final CookieManager cookies = new CookieManager();
        private final HttpClient http = HttpClient.newBuilder().cookieHandler(cookies).build();
        private final String username;
        private final long id;

        Browser(String prefix) throws Exception {
            username = prefix + SEQUENCE.incrementAndGet();
            get("/api/auth/csrf");
            id = post("/api/auth/register", credentials()).get("id").asLong();
        }

        String credentials() {
            return "{\"username\":\"" + username + "\",\"password\":\"" + PASSWORD + "\"}";
        }

        String createRoom() throws Exception {
            return post("/api/rooms", "").get("code").asText();
        }

        JsonNode get(String path) throws Exception {
            return send(HttpRequest.newBuilder().GET(), path);
        }

        JsonNode post(String path, String body) throws Exception {
            return send(HttpRequest.newBuilder().POST(HttpRequest.BodyPublishers.ofString(body))
                    .header("Content-Type", "application/json")
                    .header("X-XSRF-TOKEN", cookies().filter(c -> c.getName().equals("XSRF-TOKEN"))
                            .findFirst().orElseThrow().getValue()), path);
        }

        WebSocketHttpHeaders handshakeHeaders() {
            WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
            headers.add("Cookie", cookies().map(c -> c.getName() + "=" + c.getValue())
                    .collect(Collectors.joining("; ")));
            return headers;
        }

        private Stream<HttpCookie> cookies() {
            return cookies.getCookieStore().getCookies().stream();
        }

        private JsonNode send(HttpRequest.Builder request, String path) throws Exception {
            HttpResponse<String> response = http.send(request.uri(URI.create(url("http", path))).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).as(path + " " + response.body()).isBetween(200, 299);
            return json.readTree(response.body());
        }
    }
}
