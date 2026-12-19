package za.co.speedoh;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.websocket.ContainerProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.util.UriComponentsBuilder;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import za.co.speedoh.config.ChatProperties;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PresenceWebSocketIT {

    private static final int REDIS_PORT = 6379;
    private static final String ADMIN_EMAIL = "admin@speedoh.co.za";
    private static final String DRIVER_EMAIL = "thabo.mokoena@speedoh.co.za";
    private static final String CUSTOMER_EMAIL = "naledi.khumalo@example.co.za";
    private static final String PASSWORD = "Speedoh@123";
    private static final String ALLOWED_ORIGIN = "http://localhost:4200";
    private static final String PING_FRAME = "{\"type\":\"PING\"}";
    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final Pattern URL_SAFE_TICKET = Pattern.compile("^[A-Za-z0-9_-]{32,}$");
    private static final String ONLINE_KEY = "chat:presence:online";

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:6.2")
            .withExposedPorts(REDIS_PORT)
            .waitingFor(Wait.forListeningPort());

    @org.springframework.test.context.DynamicPropertySource
    static void registerDynamicProperties(org.springframework.test.context.DynamicPropertyRegistry registry) {
        registry.add("chat.redis.address", () -> "redis://" + REDIS.getHost() + ":" + REDIS.getMappedPort(REDIS_PORT));
    }

    private final TestRestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final RedissonClient redissonClient;
    private final ChatProperties chatProperties;
    private final int port;
    private final List<TestClient> clients = new CopyOnWriteArrayList<>();

    @Autowired
    PresenceWebSocketIT(TestRestTemplate restTemplate,
                        ObjectMapper objectMapper,
                        RedissonClient redissonClient,
                        ChatProperties chatProperties,
                        @org.springframework.boot.test.web.server.LocalServerPort int port) {
        this.restTemplate = restTemplate;
        this.objectMapper = objectMapper;
        this.redissonClient = redissonClient;
        this.chatProperties = chatProperties;
        this.port = port;
    }

    @BeforeEach
    void flushRedis() {
        redissonClient.getKeys()
                .deleteByPattern("chat:*");
    }

    @AfterEach
    void closeClients() {
        clients.forEach(TestClient::closeNormally);
        clients.clear();
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(
                redissonClient.getKeys()
                        .getKeysStreamByPattern("chat:presence:conn:*")
                        .toList()
        ).isEmpty());
        redissonClient.getKeys()
                .deleteByPattern("chat:*");
    }

    @Test
    void integrationTestsUseDedicatedRedisContainer() {
        assertThat(chatProperties.redisAddress())
                .isEqualTo("redis://" + REDIS.getHost() + ":" + REDIS.getMappedPort(REDIS_PORT));
    }

    @Test
    void ticketEndpointRequiresAdminOrDriverAndStoresSingleUseTicketWithTtl() throws Exception {
        var unauthorized = postPresenceTicket(null);
        assertProblem(unauthorized, HttpStatus.UNAUTHORIZED, "Unauthorized", "Authentication required");

        var customer = login(CUSTOMER_EMAIL);
        var forbidden = postPresenceTicket(customer.token());
        assertProblem(forbidden, HttpStatus.FORBIDDEN, "Forbidden", "Access denied");

        for (var email : List.of(ADMIN_EMAIL, DRIVER_EMAIL)) {
            var session = login(email);
            var response = postPresenceTicket(session.token());
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
            var body = readTree(response.getBody());
            var ticket = body.get("ticket").asText();
            assertThat(ticket).matches(URL_SAFE_TICKET);
            assertThat(body.get("expiresInSeconds").asLong()).isEqualTo(30L);
            var bucket = redissonClient.<String>getBucket("chat:presence-ticket:" + ticket);
            var payload = readTree(bucket.get());
            assertThat(payload.get("userId").asText()).isEqualTo(session.userId());
            assertThat(payload.size()).isEqualTo(1);
            assertThat(bucket.remainTimeToLive()).isGreaterThan(0L).isLessThanOrEqualTo(30_000L);
        }
    }

    @Test
    void connectMarksOnlineAndSendsSnapshotIncludingSelf() throws Exception {
        var admin = login(ADMIN_EMAIL);
        var client = connectAs(admin);

        awaitOnlineUsers(client, admin.userId());
        assertThat(client.frames().get(0)
                .get("type")
                .asText()).isEqualTo("ONLINE_USERS");
        var connections = redissonClient.getAtomicLong("chat:presence:conn:" + admin.userId());
        await().atMost(TIMEOUT).untilAsserted(() -> {
            assertThat(connections.get()).isEqualTo(1L);
            assertThat(connections.remainTimeToLive()).isGreaterThan(0L);
        });
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(
                redissonClient.<String>getSetCache(ONLINE_KEY)
                        .readAll()
        ).contains(admin.userId()));
    }

    @Test
    void globalPresenceEventsReachAnotherUsersSocket() throws Exception {
        var admin = login(ADMIN_EMAIL);
        var driver = login(DRIVER_EMAIL);
        var adminClient = connectAs(admin);
        awaitOnlineUsers(adminClient, admin.userId());
        var driverClient = connectAs(driver);
        awaitOnlineUsers(driverClient, admin.userId(), driver.userId());

        awaitPresence(adminClient, "ONLINE", driver.userId());

        driverClient.closeNormally();
        driverClient.awaitClosed();
        awaitPresence(adminClient, "OFFLINE", driver.userId());
    }

    @Test
    void twoTabsKeepUserOnlineUntilLastClose() throws Exception {
        var admin = login(ADMIN_EMAIL);
        var driver = login(DRIVER_EMAIL);
        var observer = connectAs(driver);
        awaitOnlineUsers(observer, driver.userId());
        var tabOne = connectAs(admin);
        awaitOnlineUsers(tabOne, admin.userId(), driver.userId());
        awaitPresence(observer, "ONLINE", admin.userId());
        var tabTwo = connectAs(admin);
        awaitOnlineUsers(tabTwo, admin.userId(), driver.userId());
        var connectionCount = redissonClient.getAtomicLong("chat:presence:conn:" + admin.userId());
        await().atMost(TIMEOUT).untilAsserted(() ->
                assertThat(connectionCount.get()).isEqualTo(2L));
        assertThat(countPresence(observer, "ONLINE", admin.userId()))
                .as("observer frames: %s", observer.frames())
                .isEqualTo(1L);
        await().during(Duration.ofMillis(300)).atMost(TIMEOUT).until(() ->
                countPresence(observer, "ONLINE", admin.userId()) == 1L);

        tabOne.closeNormally();
        tabOne.awaitClosed();
        await().atMost(TIMEOUT).untilAsserted(() ->
                assertThat(connectionCount.get()).isEqualTo(1L));
        await().during(Duration.ofMillis(300)).atMost(TIMEOUT).until(() ->
                countPresence(observer, "ONLINE", admin.userId()) == 1L
                        && countPresence(observer, "OFFLINE", admin.userId()) == 0L);

        tabTwo.closeNormally();
        tabTwo.awaitClosed();
        awaitPresence(observer, "OFFLINE", admin.userId());
        assertThat(countPresence(observer, "OFFLINE", admin.userId())).isEqualTo(1L);
        await().atMost(TIMEOUT).untilAsserted(() -> {
            assertThat(redissonClient.<String>getSetCache(ONLINE_KEY)
                    .readAll()).doesNotContain(admin.userId());
            assertThat(connectionCount.isExists()).isFalse();
        });
        await().during(Duration.ofMillis(200)).atMost(TIMEOUT).until(() ->
                countPresence(observer, "OFFLINE", admin.userId()) == 1L);
    }

    @Test
    void pingRefreshesConnectionTtlWithoutReply() throws Exception {
        var admin = login(ADMIN_EMAIL);
        var client = connectAs(admin);
        awaitOnlineUsers(client, admin.userId());
        awaitPresence(client, "ONLINE", admin.userId());
        var connections = redissonClient.getAtomicLong("chat:presence:conn:" + admin.userId());
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(connections.isExists()).isTrue());
        connections.expire(Duration.ofSeconds(2));
        var framesBeforePing = client.frames().size();

        client.send(PING_FRAME);

        await().atMost(TIMEOUT).untilAsserted(() ->
                assertThat(connections.remainTimeToLive()).isGreaterThan(10_000L));
        assertThat(client.closeStatus()).isNull();
        assertThat(client.framesOfType("ERROR")).isEmpty();
        await().during(Duration.ofMillis(300)).atMost(TIMEOUT).untilAsserted(() ->
                assertThat(client.frames()).hasSize(framesBeforePing));
    }

    @Test
    void pingResurrectsExpiredConnectionKey() throws Exception {
        var admin = login(ADMIN_EMAIL);
        var client = connectAs(admin);
        awaitOnlineUsers(client, admin.userId());
        var connections = redissonClient.getAtomicLong("chat:presence:conn:" + admin.userId());
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(connections.isExists()).isTrue());
        connections.delete();
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(connections.isExists()).isFalse());

        client.send(PING_FRAME);

        await().atMost(TIMEOUT).untilAsserted(() -> {
            assertThat(connections.isExists()).isTrue();
            assertThat(connections.get()).isEqualTo(1L);
            assertThat(connections.remainTimeToLive()).isGreaterThan(10_000L);
        });
        assertThat(client.closeStatus()).isNull();
    }

    @Test
    void expiredOnlineEntryIsExcludedFromSnapshot() throws Exception {
        redissonClient.<String>getSetCache(ONLINE_KEY)
                .add("999", 150, TimeUnit.MILLISECONDS);
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(
                redissonClient.<String>getSetCache(ONLINE_KEY)
                        .readAll()
        ).doesNotContain("999"));

        var admin = login(ADMIN_EMAIL);
        var client = connectAs(admin);

        awaitOnlineUsers(client, admin.userId());
        var snapshot = client.framesOfType("ONLINE_USERS")
                .get(0);
        var userIds = StreamSupport.stream(snapshot.get("userIds")
                        .spliterator(), false)
                .map(JsonNode::asText)
                .toList();
        assertThat(userIds).doesNotContain("999");
        assertThat(userIds).contains(admin.userId());
    }

    @Test
    void invalidExpiredAndReusedTicketsCloseWith4001WithoutSideEffects() throws Exception {
        var admin = login(ADMIN_EMAIL);

        var missing = connect(wsUri(null));
        assertRejected(missing, 4001);
        var malformed = connect(wsUri("short"));
        assertRejected(malformed, 4001);
        var unknown = connect(wsUri("x".repeat(43)));
        assertRejected(unknown, 4001);
        assertThat(redissonClient.<String>getSetCache(ONLINE_KEY)
                .readAll()).isEmpty();
        assertThat(redissonClient.getAtomicLong("chat:presence:conn:" + admin.userId())
                .isExists()).isFalse();

        var ticket = issuePresenceTicket(admin.token());
        var first = connect(wsUri(ticket));
        awaitOnlineUsers(first, admin.userId());
        var reused = connect(wsUri(ticket));
        assertRejected(reused, 4001);
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(first.closeStatus()).isNull());

        var expiredTicket = issuePresenceTicket(admin.token());
        var bucket = redissonClient.<String>getBucket("chat:presence-ticket:" + expiredTicket);
        bucket.expire(Duration.ofMillis(150));
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(bucket.isExists()).isFalse());
        var expired = connect(wsUri(expiredTicket));
        assertRejected(expired, 4001);
        assertThat(redissonClient.getAtomicLong("chat:presence:conn:" + admin.userId())
                .get()).isEqualTo(1L);
        assertThat(first.closeStatus()).isNull();
    }

    @Test
    void malformedFramesReturnError4000AndKeepConnectionOpen() throws Exception {
        var admin = login(ADMIN_EMAIL);
        var client = connectAs(admin);
        awaitOnlineUsers(client, admin.userId());

        for (var frame : List.of("{not json", "{\"type\":\"UNKNOWN\"}", "{}", "[]")) {
            client.send(frame);
        }

        await().atMost(TIMEOUT).untilAsserted(() -> {
            var errors = client.framesOfType("ERROR");
            assertThat(errors).hasSize(4);
            assertThat(errors).allSatisfy(error -> {
                assertThat(error.get("type").asText()).isEqualTo("ERROR");
                assertThat(error.get("code").asText()).isEqualTo("4000");
                assertThat(error.get("message").asText()).isEqualTo("Invalid message");
            });
        });
        client.send(PING_FRAME);
        await().during(Duration.ofMillis(300)).atMost(TIMEOUT).untilAsserted(() ->
                assertThat(client.framesOfType("ERROR")).hasSize(4));
        assertThat(client.closeStatus()).isNull();
    }

    private LoginSession login(String email) throws Exception {
        var response = restTemplate.postForEntity(
                "/api/auth/login",
                Map.of("email", email, "password", PASSWORD),
                String.class
        );
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        var body = readTree(response.getBody());
        return new LoginSession(
                body.get("token").asText(),
                body.get("user")
                        .get("id")
                        .asText()
        );
    }

    private ResponseEntity<String> postPresenceTicket(String token) {
        var headers = new HttpHeaders();
        if (Objects.nonNull(token)) {
            headers.setBearerAuth(token);
        }
        return restTemplate.postForEntity(
                "/api/presence/tickets",
                new HttpEntity<>(headers),
                String.class
        );
    }

    private String issuePresenceTicket(String token) {
        var response = postPresenceTicket(token);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return readTree(response.getBody()).get("ticket")
                .asText();
    }

    private void assertProblem(ResponseEntity<String> response,
                               HttpStatus status,
                               String title,
                               String detail) throws Exception {
        assertThat(response.getStatusCode()).isEqualTo(status);
        assertThat(response.getHeaders()
                .getContentType()).isNotNull();
        assertThat(response.getHeaders()
                .getContentType()
                .isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)).isTrue();
        var body = readTree(response.getBody());
        assertThat(body.get("title").asText()).isEqualTo(title);
        assertThat(body.get("status").asInt()).isEqualTo(status.value());
        assertThat(body.get("detail").asText()).isEqualTo(detail);
    }

    private TestClient connectAs(LoginSession session) throws Exception {
        var ticket = issuePresenceTicket(session.token());
        return connect(wsUri(ticket));
    }

    private TestClient connect(URI uri) throws Exception {
        var client = new TestClient(objectMapper);
        var container = ContainerProvider.getWebSocketContainer();
        container.setDefaultMaxTextMessageBufferSize(512 * 1024);
        container.setDefaultMaxBinaryMessageBufferSize(512 * 1024);
        var webSocketClient = new StandardWebSocketClient(container);
        var headers = new WebSocketHttpHeaders();
        headers.setOrigin(ALLOWED_ORIGIN);
        try {
            var session = webSocketClient.execute(client, headers, uri)
                    .get(10, TimeUnit.SECONDS);
            client.attach(session);
        } catch (java.util.concurrent.ExecutionException ex) {
            if (Objects.isNull(client.closeStatus())) {
                throw ex;
            }
        }
        clients.add(client);
        return client;
    }

    private URI wsUri(String ticket) {
        var builder = UriComponentsBuilder.fromUriString("ws://localhost:" + port + "/presence");
        if (Objects.nonNull(ticket)) {
            builder.queryParam("ticket", ticket);
        }
        return builder.build()
                .encode()
                .toUri();
    }

    private JsonNode readTree(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (Exception ex) {
            throw new IllegalStateException("Invalid JSON response", ex);
        }
    }

    private void assertRejected(TestClient client, int expectedCode) {
        var closeStatus = client.awaitClose();
        assertThat(closeStatus.getCode()).isEqualTo(expectedCode);
        assertThat(client.frames()).isEmpty();
    }

    private void awaitOnlineUsers(TestClient client, String... expectedUserIds) {
        await().atMost(TIMEOUT).untilAsserted(() -> {
            var frame = client.framesOfType("ONLINE_USERS")
                    .stream()
                    .findFirst();
            assertThat(frame).isPresent();
            var userIds = StreamSupport.stream(frame.get()
                            .get("userIds")
                            .spliterator(), false)
                    .map(JsonNode::asText)
                    .toList();
            assertThat(userIds).containsExactly(expectedUserIds);
        });
    }

    private void awaitPresence(TestClient client, String event, String userId) {
        client.awaitFrame("PRESENCE", frame -> event.equals(frame.path("event")
                .asText()) && userId.equals(frame.path("userId")
                .asText()));
    }

    private long countPresence(TestClient client, String event, String userId) {
        return client.framesOfType("PRESENCE")
                .stream()
                .filter(frame -> event.equals(frame.path("event")
                        .asText()))
                .filter(frame -> userId.equals(frame.path("userId")
                        .asText()))
                .count();
    }

    private record LoginSession(String token, String userId) {
    }

    private final class TestClient extends TextWebSocketHandler {

        private final ObjectMapper mapper;
        private final List<JsonNode> frames = new CopyOnWriteArrayList<>();
        private final AtomicReference<CloseStatus> closeStatus = new AtomicReference<>();
        private final AtomicReference<Throwable> transportFailure = new AtomicReference<>();
        private final CountDownLatch closed = new CountDownLatch(1);
        private volatile WebSocketSession session;

        private TestClient(ObjectMapper mapper) {
            this.mapper = mapper;
        }

        @Override
        public void afterConnectionEstablished(WebSocketSession session) {
            this.session = session;
        }

        @Override
        protected void handleTextMessage(WebSocketSession session, TextMessage message) {
            try {
                frames.add(mapper.readTree(message.getPayload()));
            } catch (Exception ex) {
                transportFailure.compareAndSet(null, ex);
            }
        }

        @Override
        public void handleTransportError(WebSocketSession session, Throwable exception) {
            transportFailure.compareAndSet(null, exception);
        }

        @Override
        public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
            closeStatus.set(status);
            closed.countDown();
        }

        private void attach(WebSocketSession session) {
            if (Objects.isNull(this.session)) {
                this.session = session;
            }
        }

        private void send(String payload) throws IOException {
            var current = session;
            if (Objects.isNull(current)) {
                throw new IllegalStateException("Presence test client is not connected");
            }
            current.sendMessage(new TextMessage(payload));
        }

        private List<JsonNode> frames() {
            return List.copyOf(frames);
        }

        private List<JsonNode> framesOfType(String type) {
            return frames.stream()
                    .filter(frame -> type.equals(frame.path("type")
                            .asText()))
                    .toList();
        }

        private void awaitFrame(String type, java.util.function.Predicate<JsonNode> predicate) {
            await().atMost(TIMEOUT).untilAsserted(() -> assertThat(frames.stream()
                    .filter(frame -> type.equals(frame.path("type")
                            .asText()))
                    .filter(predicate)
                    .findFirst()).isPresent());
        }

        private CloseStatus awaitClose() {
            await().atMost(TIMEOUT).untilAsserted(() -> assertThat(closeStatus.get()).isNotNull());
            return closeStatus.get();
        }

        private void awaitClosed() {
            await().atMost(TIMEOUT).untilAsserted(() -> assertThat(closed.getCount()).isZero());
        }

        private CloseStatus closeStatus() {
            return closeStatus.get();
        }

        private void closeNormally() {
            var current = session;
            if (Objects.nonNull(current) && current.isOpen()) {
                try {
                    current.close(CloseStatus.NORMAL);
                } catch (IOException ex) {
                    transportFailure.compareAndSet(null, ex);
                }
            }
        }
    }
}
