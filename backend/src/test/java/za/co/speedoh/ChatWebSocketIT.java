package za.co.speedoh;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.websocket.ContainerProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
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
import za.co.speedoh.chat.model.ChatMessage;
import za.co.speedoh.config.ChatProperties;
import za.co.speedoh.entity.OrderPaymentStatus;
import za.co.speedoh.repository.OrderRepository;
import za.co.speedoh.repository.UserRepository;
import za.co.speedoh.service.ChatService;
import za.co.speedoh.service.PresenceService;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ChatWebSocketIT {

    private static final int REDIS_PORT = 6379;
    private static final String ADMIN_EMAIL = "admin@speedoh.co.za";
    private static final String DRIVER_EMAIL = "thabo.mokoena@speedoh.co.za";
    private static final String OTHER_DRIVER_EMAIL = "pieter.vandermerwe@speedoh.co.za";
    private static final String CUSTOMER_EMAIL = "naledi.khumalo@example.co.za";
    private static final String PASSWORD = "Speedoh@123";
    private static final String ALLOWED_ORIGIN = "http://localhost:4200";
    private static final String PING_FRAME = "{\"type\":\"PING\"}";
    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final Pattern URL_SAFE_TICKET = Pattern.compile("^[A-Za-z0-9_-]{32,}$");
    private static final String CONTENT_TOO_LONG = "a".repeat(2001);
    private static final String HISTORY_LIMIT_MESSAGE = "Message exceeds 2000 characters";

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
    private final ChatService chatService;
    private final ChatProperties chatProperties;
    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    private final PresenceService presenceService;
    private final int port;
    private final List<TestClient> clients = new CopyOnWriteArrayList<>();

    @Autowired
    ChatWebSocketIT(TestRestTemplate restTemplate,
                    ObjectMapper objectMapper,
                    RedissonClient redissonClient,
                    ChatService chatService,
                    ChatProperties chatProperties,
                    OrderRepository orderRepository,
                    UserRepository userRepository,
                    PresenceService presenceService,
                    @org.springframework.boot.test.web.server.LocalServerPort int port) {
        this.restTemplate = restTemplate;
        this.objectMapper = objectMapper;
        this.redissonClient = redissonClient;
        this.chatService = chatService;
        this.chatProperties = chatProperties;
        this.orderRepository = orderRepository;
        this.userRepository = userRepository;
        this.presenceService = presenceService;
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
    }

    @Test
    void integrationTestsUseDedicatedRedisContainer() {
        assertThat(chatProperties.redisAddress())
                .isEqualTo("redis://" + REDIS.getHost() + ":" + REDIS.getMappedPort(REDIS_PORT));
    }

    @Test
    void ticketEndpointRequiresAuthentication() {
        var response = postTicket(null, "{\"roomId\":\"o1a1d2\"}");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getHeaders()
                .getContentType()).isNotNull();
        assertThat(response.getHeaders()
                .getContentType()
                .isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)).isTrue();
        assertThat(response.getHeaders()
                .getFirst(HttpHeaders.WWW_AUTHENTICATE)).isEqualTo("Bearer");
        var body = readTree(response.getBody());
        assertThat(body.get("title").asText()).isEqualTo("Unauthorized");
        assertThat(body.get("status").asInt()).isEqualTo(401);
        assertThat(body.get("detail").asText()).isEqualTo("Authentication required");
    }

    @Test
    void ticketEndpointRejectsCustomerRole() throws Exception {
        var customer = login(CUSTOMER_EMAIL);

        var response = postTicket(customer.token(), "{\"roomId\":\"o1a1d2\"}");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getHeaders()
                .getContentType()
                .isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)).isTrue();
        var body = readTree(response.getBody());
        assertThat(body.get("title").asText()).isEqualTo("Forbidden");
        assertThat(body.get("detail").asText()).isEqualTo("Access denied");
    }

    @Test
    void ticketEndpointIssuesTicketForParticipantAndRejectsUnknownNonMemberAndIneligibleRooms()
            throws Exception {
        var admin = login(ADMIN_EMAIL);
        var otherDriver = login(OTHER_DRIVER_EMAIL);
        var room = createRoom(admin.token(), 1L);

        var response = postTicket(admin.token(), objectMapper.writeValueAsString(Map.of("roomId", room)));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        var body = readTree(response.getBody());
        var ticket = body.get("ticket").asText();
        assertThat(ticket).matches(URL_SAFE_TICKET);
        assertThat(body.get("roomId").asText()).isEqualTo(room);
        assertThat(body.get("expiresInSeconds").asLong()).isEqualTo(30L);
        var bucket = redissonClient.<String>getBucket("chat:ticket:" + ticket);
        var payload = readTree(bucket.get());
        assertThat(payload.get("userId").asText()).isEqualTo(admin.userId());
        assertThat(payload.get("roomId").asText()).isEqualTo(room);
        assertThat(bucket.remainTimeToLive()).isGreaterThan(0L).isLessThanOrEqualTo(30_000L);

        assertTicketDenied(postTicket(admin.token(), "{\"roomId\":\"o999a1d2\"}"));
        assertTicketDenied(postTicket(otherDriver.token(),
                objectMapper.writeValueAsString(Map.of("roomId", room))));

        try {
            updateOrderStatus(1L, OrderPaymentStatus.CANCELLED);
            assertTicketDenied(postTicket(admin.token(),
                    objectMapper.writeValueAsString(Map.of("roomId", room))));
        } finally {
            updateOrderStatus(1L, OrderPaymentStatus.SUCCESSFUL);
        }

        try {
            updateOrderDriver(1L, 4L);
            assertTicketDenied(postTicket(admin.token(),
                    objectMapper.writeValueAsString(Map.of("roomId", room))));
        } finally {
            updateOrderDriver(1L, 2L);
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidTicketRequests")
    void ticketEndpointRejectsInvalidRoomIds(String scenario, String requestBody) throws Exception {
        var admin = login(ADMIN_EMAIL);
        var response = postTicket(admin.token(), requestBody);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getHeaders()
                .getContentType()).isNotNull();
        assertThat(response.getHeaders()
                .getContentType()
                .isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)).isTrue();
        var body = readTree(response.getBody());
        assertThat(body.get("title").asText()).isEqualTo("Bad Request");
        assertThat(body.get("status").asInt()).isEqualTo(400);
    }

    @Test
    void ticketEndpointRejectsMalformedJson() throws Exception {
        var admin = login(ADMIN_EMAIL);
        var response = postTicket(admin.token(), "{not json");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        var body = readTree(response.getBody());
        assertThat(body.get("title").asText()).isEqualTo("Bad Request");
        assertThat(body.get("detail").asText()).isEqualTo("Malformed or invalid request");
    }

    @Test
    void messagesAreDeliveredLiveToAllClientsIncludingSender() throws Exception {
        var admin = login(ADMIN_EMAIL);
        var driver = login(DRIVER_EMAIL);
        var room = createRoom(admin.token(), 1L);
        assertThat(room).isEqualTo("o1a1d2");

        var clientA = connect(admin, room);
        awaitOnlineUsers(clientA);
        clientA.awaitFrame("HISTORY", frame -> true);
        var clientB = connect(driver, room);
        awaitOnlineUsers(clientB);
        clientB.awaitFrame("HISTORY", frame -> true);
        await().during(Duration.ofMillis(300)).atMost(TIMEOUT).until(() ->
                countPresence(clientA, "ONLINE", driver.userId()) == 0L);

        clientA.send(objectMapper.writeValueAsString(Map.of(
                "type", "MESSAGE",
                "content", "hello from A",
                "userId", "999"
        )));
        var echo = awaitMessage(clientA, "hello from A");
        var received = awaitMessage(clientB, "hello from A");

        var echoMessage = echo.get("message");
        var receivedMessage = received.get("message");
        assertThat(receivedMessage.get("id")
                .asText()).isEqualTo(echoMessage.get("id")
                .asText());
        assertThat(UUID.fromString(echoMessage.get("id")
                .asText())).isNotNull();
        assertThat(echoMessage.get("roomId").asText()).isEqualTo(room);
        assertThat(echoMessage.get("senderId").asText()).isEqualTo(admin.userId());
        assertThat(echoMessage.get("content").asText()).isEqualTo("hello from A");
        var sentAt = echoMessage.get("sentAt")
                .asText();
        assertThat(sentAt).endsWith("Z");
        assertThat(Instant.parse(sentAt)).isNotNull();

        clientB.send(messageFrame("reply from B"));
        awaitMessage(clientA, "reply from B");
        var replyEcho = awaitMessage(clientB, "reply from B");
        assertThat(replyEcho.get("message")
                .get("senderId")
                .asText()).isEqualTo(driver.userId());
        assertThat(replyEcho.get("message")
                .get("roomId")
                .asText()).isEqualTo(room);
    }

    @Test
    void lateJoinerReceivesGlobalOnlineUsersThenHistoryOldestFirstThenLive() throws Exception {
        var admin = login(ADMIN_EMAIL);
        var driver = login(DRIVER_EMAIL);
        var room = createRoom(admin.token(), 1L);
        presenceService.markOnline(admin.userId());

        var clientA = connect(admin, room);
        awaitOnlineUsers(clientA, admin.userId());
        clientA.awaitFrame("HISTORY", frame -> true);
        clientA.send(messageFrame("first"));
        var first = awaitMessage(clientA, "first");
        clientA.send(messageFrame("second"));
        var second = awaitMessage(clientA, "second");
        var firstId = first.get("message")
                .get("id")
                .asText();
        var secondId = second.get("message")
                .get("id")
                .asText();

        var lateJoiner = connect(driver, room);
        awaitOrderedInitialFrames(lateJoiner);
        awaitOnlineUsers(lateJoiner, admin.userId());

        var lateFrames = lateJoiner.frames();
        var historyFrame = lateFrames.get(1);
        var historyMessages = StreamSupport.stream(historyFrame.get("messages")
                        .spliterator(), false)
                .toList();
        assertThat(historyMessages)
                .extracting(node -> node.get("content")
                        .asText())
                .containsExactly("first", "second");
        assertThat(historyMessages)
                .extracting(node -> node.get("id")
                        .asText())
                .containsExactly(firstId, secondId);

        clientA.send(messageFrame("third"));
        awaitMessage(clientA, "third");
        var liveForLateJoiner = awaitMessage(lateJoiner, "third");
        var thirdId = liveForLateJoiner.get("message")
                .get("id")
                .asText();
        assertThat(indexOfMessage(lateJoiner, firstId)).isEqualTo(-1);
        assertThat(indexOfMessage(lateJoiner, secondId)).isEqualTo(-1);
        assertThat(indexOfMessage(lateJoiner, thirdId)).isGreaterThan(1);
    }

    @Test
    void presenceFramesAndOnlineUsersReflectGlobalPresenceAndChatPingHasNoPresenceEffect()
            throws Exception {
        var admin = login(ADMIN_EMAIL);
        var driver = login(DRIVER_EMAIL);
        var room = createRoom(admin.token(), 1L);

        var adminClient = connect(admin, room);
        awaitOnlineUsers(adminClient);
        adminClient.awaitFrame("HISTORY", frame -> true);
        var driverClient = connect(driver, room);
        awaitOnlineUsers(driverClient);
        driverClient.awaitFrame("HISTORY", frame -> true);
        await().during(Duration.ofMillis(300)).atMost(TIMEOUT).until(() ->
                countPresence(adminClient, "ONLINE", driver.userId()) == 0L
                        && countPresence(driverClient, "ONLINE", admin.userId()) == 0L);

        presenceService.markOnline(admin.userId());
        awaitPresence(adminClient, "ONLINE", admin.userId());
        awaitPresence(driverClient, "ONLINE", admin.userId());
        presenceService.markOnline(driver.userId());
        awaitPresence(adminClient, "ONLINE", driver.userId());
        awaitPresence(driverClient, "ONLINE", driver.userId());

        adminClient.closeNormally();
        adminClient.awaitClosed();
        var reconnectedAdmin = connect(admin, room);
        awaitOrderedInitialFrames(reconnectedAdmin);
        awaitOnlineUsers(reconnectedAdmin, admin.userId(), driver.userId());
        await().during(Duration.ofMillis(300)).atMost(TIMEOUT).until(() ->
                countPresence(driverClient, "ONLINE", admin.userId()) == 1L);

        var globalConnection = redissonClient.getAtomicLong("chat:presence:conn:" + admin.userId());
        globalConnection.expire(Duration.ofSeconds(5));
        var driverOnlineBeforePing = countPresence(driverClient, "ONLINE", admin.userId());
        reconnectedAdmin.send(PING_FRAME);
        await().during(Duration.ofMillis(300)).atMost(TIMEOUT).untilAsserted(() -> {
            assertThat(globalConnection.remainTimeToLive()).isBetween(1L, 5_000L);
            assertThat(countPresence(driverClient, "ONLINE", admin.userId()))
                    .isEqualTo(driverOnlineBeforePing);
            assertThat(reconnectedAdmin.framesOfType("ERROR")).isEmpty();
        });
        assertThat(redissonClient.getKeys()
                .countExists(
                        "chat:room:" + room + ":presence",
                        "chat:room:" + room + ":conn:" + admin.userId(),
                        "chat:room:" + room + ":conn:" + driver.userId()
                )).isZero();
        assertThat(reconnectedAdmin.closeStatus()).isNull();

        presenceService.markOffline(admin.userId());
        awaitPresence(driverClient, "OFFLINE", admin.userId());
        awaitPresence(reconnectedAdmin, "OFFLINE", admin.userId());
        presenceService.markOffline(driver.userId());
        awaitPresence(reconnectedAdmin, "OFFLINE", driver.userId());
    }

    @Test
    void invalidOrMissingRoomClosesWith4002BeforeConsumingTicket() throws Exception {
        var admin = login(ADMIN_EMAIL);
        var room = createRoom(admin.token(), 1L);
        var ticket = issueTicket(admin.token(), room);

        var invalidRoom = connect(wsUri("bad room", ticket));
        assertRejected(invalidRoom, 4002);

        var missingRoom = connect(wsUri(null, ticket));
        assertRejected(missingRoom, 4002);

        var validConnection = connect(wsUri(room, ticket));
        awaitOnlineUsers(validConnection);
    }

    @Test
    void missingInvalidAndReusedTicketsCloseWith4001() throws Exception {
        var admin = login(ADMIN_EMAIL);
        var room = createRoom(admin.token(), 1L);

        var missingTicket = connect(wsUri(room, null));
        assertRejected(missingTicket, 4001);
        var malformedTicket = connect(wsUri(room, "short"));
        assertRejected(malformedTicket, 4001);
        var unknownTicket = connect(wsUri(room, "x".repeat(43)));
        assertRejected(unknownTicket, 4001);
        assertThat(redissonClient.<String>getList("chat:room:" + room + ":history")
                .readAll()).isEmpty();

        var ticket = issueTicket(admin.token(), room);
        var firstConnection = connect(wsUri(room, ticket));
        awaitOnlineUsers(firstConnection);
        var reusedTicket = connect(wsUri(room, ticket));
        assertRejected(reusedTicket, 4001);
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(firstConnection.closeStatus()).isNull());
    }

    @Test
    void roomMismatchAndExpiredTicketsCloseWith4001() throws Exception {
        var admin = login(ADMIN_EMAIL);
        var roomA = createRoom(admin.token(), 1L);
        var roomB = createRoom(admin.token(), 2L);
        var ticket = issueTicket(admin.token(), roomA);

        var mismatch = connect(wsUri(roomB, ticket));
        assertRejected(mismatch, 4001);
        var consumedAfterMismatch = connect(wsUri(roomA, ticket));
        assertRejected(consumedAfterMismatch, 4001);

        var expiredTicket = issueTicket(admin.token(), roomA);
        var bucket = redissonClient.<String>getBucket("chat:ticket:" + expiredTicket);
        assertThat(bucket.isExists()).isTrue();
        bucket.expire(Duration.ofMillis(150));
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(bucket.isExists()).isFalse());

        var expired = connect(wsUri(roomA, expiredTicket));
        assertRejected(expired, 4001);
    }

    @Test
    void oversizedContentReturnsError4003AndKeepsConnectionOpen() throws Exception {
        var admin = login(ADMIN_EMAIL);
        var room = createRoom(admin.token(), 1L);
        var client = connect(admin, room);
        awaitOnlineUsers(client);
        client.awaitFrame("HISTORY", frame -> true);

        client.send(messageFrame(CONTENT_TOO_LONG));

        await().atMost(TIMEOUT).untilAsserted(() -> {
            var errors = client.framesOfType("ERROR");
            assertThat(errors).hasSize(1);
            assertThat(errors.get(0)
                    .get("code")
                    .asText()).isEqualTo("4003");
            assertThat(errors.get(0)
                    .get("message")
                    .asText()).isEqualTo(HISTORY_LIMIT_MESSAGE);
        });
        assertThat(client.closeStatus()).isNull();

        client.send(messageFrame("after oversized"));
        awaitMessage(client, "after oversized");
        assertThat(client.closeStatus()).isNull();
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(chatService.getHistory(room))
                .extracting(ChatMessage::content)
                .containsExactly("after oversized"));
    }

    @Test
    void unknownBlankAndMalformedFramesReturnError4000AndKeepConnectionOpen() throws Exception {
        var admin = login(ADMIN_EMAIL);
        var room = createRoom(admin.token(), 1L);
        var client = connect(admin, room);
        awaitOnlineUsers(client);
        client.awaitFrame("HISTORY", frame -> true);

        var invalidFrames = List.of(
                "{not json",
                "{\"type\":\"UNKNOWN\"}",
                "{}",
                "{\"type\":\"MESSAGE\"}",
                "{\"type\":\"MESSAGE\",\"content\":\"   \"}",
                "{\"type\":\"MESSAGE\",\"content\":123}"
        );
        for (var frame : invalidFrames) {
            client.send(frame);
        }

        await().atMost(TIMEOUT).untilAsserted(() -> {
            var errors = client.framesOfType("ERROR");
            assertThat(errors).hasSize(6);
            assertThat(errors).allSatisfy(error -> {
                assertThat(error.get("code").asText()).isEqualTo("4000");
                assertThat(error.get("message").asText()).isEqualTo("Invalid message");
            });
        });

        client.send(PING_FRAME);
        client.send(messageFrame("still valid"));
        awaitMessage(client, "still valid");
        assertThat(client.framesOfType("ERROR")).hasSize(6);
        assertThat(client.closeStatus()).isNull();
    }

    @Test
    void historyIsTrimmedTo200AndReplayIsCapped() throws Exception {
        var admin = login(ADMIN_EMAIL);
        var room = createRoom(admin.token(), 1L);
        for (var index = 0; index < 205; index++) {
            chatService.sendMessage(room, admin.userId(), "m" + index);
        }

        var history = chatService.getHistory(room);
        assertThat(history).hasSize(200);
        assertThat(history.get(0).content()).isEqualTo("m5");
        assertThat(history.get(199).content()).isEqualTo("m204");
        var stored = redissonClient.<String>getList("chat:room:" + room + ":history");
        assertThat(stored.size()).isEqualTo(200);
        assertThat(stored.readAll()).hasSize(200);

        var lateJoiner = connect(admin, room);
        awaitOrderedInitialFrames(lateJoiner);
        var historyFrame = lateJoiner.frames()
                .get(1);
        var messages = historyFrame.get("messages");
        assertThat(messages.size()).isEqualTo(200);
        assertThat(messages.get(0)
                .get("content")
                .asText()).isEqualTo("m5");
        assertThat(messages.get(199)
                .get("content")
                .asText()).isEqualTo("m204");
    }

    @Test
    void sendAfterReassignmentOrCancellationReturnsError4004AndDoesNotPersist() throws Exception {
        var admin = login(ADMIN_EMAIL);
        var room = createRoom(admin.token(), 1L);
        var client = connect(admin, room);
        awaitOnlineUsers(client);
        client.awaitFrame("HISTORY", frame -> true);

        try {
            updateOrderDriver(1L, 4L);
            client.send(messageFrame("blocked by reassignment"));
            awaitError(client, "4004", "Chat room is no longer available");
            assertThat(client.closeStatus()).isNull();
            assertThat(chatService.getHistory(room)).isEmpty();
        } finally {
            updateOrderDriver(1L, 2L);
        }

        try {
            updateOrderStatus(1L, OrderPaymentStatus.CANCELLED);
            client.send(messageFrame("blocked by cancellation"));
            await().atMost(TIMEOUT).untilAsserted(() -> {
                var errors = client.framesOfType("ERROR");
                assertThat(errors).hasSize(2);
                assertThat(errors).allSatisfy(error -> {
                    assertThat(error.get("code").asText()).isEqualTo("4004");
                    assertThat(error.get("message")
                            .asText()).isEqualTo("Chat room is no longer available");
                });
            });
            assertThat(client.closeStatus()).isNull();
            assertThat(chatService.getHistory(room)).isEmpty();
        } finally {
            updateOrderStatus(1L, OrderPaymentStatus.SUCCESSFUL);
        }

        client.send(messageFrame("after restore"));
        awaitMessage(client, "after restore");
        assertThat(chatService.getHistory(room))
                .extracting(ChatMessage::content)
                .containsExactly("after restore");
        assertThat(client.closeStatus()).isNull();
    }

    private static Stream<Arguments> invalidTicketRequests() {
        return Stream.of(
                Arguments.of("missing roomId", "{}"),
                Arguments.of("null roomId", "{\"roomId\":null}"),
                Arguments.of("empty roomId", "{\"roomId\":\"\"}"),
                Arguments.of("blank roomId", "{\"roomId\":\"   \"}"),
                Arguments.of("space in roomId", "{\"roomId\":\"bad room\"}"),
                Arguments.of("illegal character", "{\"roomId\":\"room.file\"}"),
                Arguments.of("too long", "{\"roomId\":\"" + "a".repeat(65) + "\"}")
        );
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
                body.get("token")
                        .asText(),
                body.get("user")
                        .get("id")
                        .asText()
        );
    }

    private String createRoom(String token, long orderId) throws Exception {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(token);
        var response = restTemplate.postForEntity(
                "/api/chat/rooms",
                new HttpEntity<>(objectMapper.writeValueAsString(Map.of("orderId", orderId)), headers),
                String.class
        );
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return readTree(response.getBody()).get("roomId")
                .asText();
    }

    private ResponseEntity<String> postTicket(String token, String requestBody) {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (Objects.nonNull(token)) {
            headers.setBearerAuth(token);
        }
        return restTemplate.postForEntity(
                "/api/chat/tickets",
                new HttpEntity<>(requestBody, headers),
                String.class
        );
    }

    private String issueTicket(String token, String roomId) throws Exception {
        var response = postTicket(token, objectMapper.writeValueAsString(Map.of("roomId", roomId)));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return readTree(response.getBody()).get("ticket")
                .asText();
    }

    private void assertTicketDenied(ResponseEntity<String> response) throws Exception {
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getHeaders()
                .getContentType()
                .isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)).isTrue();
        var body = readTree(response.getBody());
        assertThat(body.get("title").asText()).isEqualTo("Forbidden");
        assertThat(body.get("status").asInt()).isEqualTo(403);
        assertThat(body.get("detail").asText()).isEqualTo("Access denied");
    }

    private TestClient connect(LoginSession session, String roomId) throws Exception {
        var ticket = issueTicket(session.token(), roomId);
        return connect(wsUri(roomId, ticket));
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

    private URI wsUri(String roomId, String ticket) {
        var builder = UriComponentsBuilder.fromUriString("ws://localhost:" + port + "/chat");
        if (Objects.nonNull(roomId)) {
            builder.queryParam("room", roomId);
        }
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

    private String messageFrame(String content) throws Exception {
        return objectMapper.writeValueAsString(Map.of("type", "MESSAGE", "content", content));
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

    private void awaitError(TestClient client, String code, String message) {
        client.awaitFrame("ERROR", frame -> code.equals(frame.path("code")
                .asText()) && message.equals(frame.path("message")
                .asText()));
    }

    private void awaitOrderedInitialFrames(TestClient client) {
        await().atMost(TIMEOUT).untilAsserted(() -> {
            var frames = client.frames();
            assertThat(frames).hasSizeGreaterThanOrEqualTo(2);
            assertThat(frames.get(0)
                    .get("type")
                    .asText()).isEqualTo("ONLINE_USERS");
            assertThat(frames.get(1)
                    .get("type")
                    .asText()).isEqualTo("HISTORY");
        });
    }

    private JsonNode awaitMessage(TestClient client, String content) {
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(client.framesOfType("MESSAGE")
                .stream()
                .filter(frame -> content.equals(frame.path("message")
                        .path("content")
                        .asText()))
                .findFirst()).isPresent());
        return client.framesOfType("MESSAGE")
                .stream()
                .filter(frame -> content.equals(frame.path("message")
                        .path("content")
                        .asText()))
                .findFirst()
                .orElseThrow();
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

    private int indexOfMessage(TestClient client, String messageId) {
        var frames = client.frames();
        for (var index = 0; index < frames.size(); index++) {
            var frame = frames.get(index);
            if ("MESSAGE".equals(frame.path("type")
                    .asText()) && messageId.equals(frame.path("message")
                    .path("id")
                    .asText())) {
                return index;
            }
        }
        return -1;
    }

    private void updateOrderStatus(Long orderId, OrderPaymentStatus status) {
        var order = orderRepository.findById(orderId)
                .orElseThrow();
        order.setPaymentStatus(status);
        orderRepository.saveAndFlush(order);
    }

    private void updateOrderDriver(Long orderId, Long driverId) {
        var order = orderRepository.findById(orderId)
                .orElseThrow();
        var driver = userRepository.findById(driverId)
                .orElseThrow();
        order.setDriver(driver);
        orderRepository.saveAndFlush(order);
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
                throw new IllegalStateException("Chat test client is not connected");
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
