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
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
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

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.awaitility.Awaitility.await;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class FleetWebSocketIT {

    private static final int REDIS_PORT = 6379;
    private static final String ADMIN_EMAIL = "admin@speedoh.co.za";
    private static final String DRIVER_TWO_EMAIL = "thabo.mokoena@speedoh.co.za";
    private static final String DRIVER_THREE_EMAIL = "pieter.vandermerwe@speedoh.co.za";
    private static final String DRIVER_FOUR_EMAIL = "lerato.dlamini@speedoh.co.za";
    private static final String CUSTOMER_EMAIL = "naledi.khumalo@example.co.za";
    private static final String PASSWORD = "Speedoh@123";
    private static final String ALLOWED_ORIGIN = "http://localhost:4200";
    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final Pattern URL_SAFE_TICKET = Pattern.compile("^[A-Za-z0-9_-]{32,}$");
    private static final String GEO_KEY = "fleet:locations:geo";
    private static final String UPDATED_KEY = "fleet:locations:updated";
    private static final String TICKET_PREFIX = "fleet:tickets:";
    private static final double JOHANNESBURG_LATITUDE = -26.2041;
    private static final double JOHANNESBURG_LONGITUDE = 28.0473;
    private static final double CAPE_TOWN_LATITUDE = -33.9249;
    private static final double CAPE_TOWN_LONGITUDE = 18.4241;

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:6.2")
            .withExposedPorts(REDIS_PORT)
            .waitingFor(Wait.forListeningPort());

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        registry.add("chat.redis.address", () ->
                "redis://" + REDIS.getHost() + ":" + REDIS.getMappedPort(REDIS_PORT));
    }

    private final TestRestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final JdbcTemplate jdbcTemplate;
    private final RedissonClient redissonClient;
    private final int port;
    private final List<TestClient> clients = new CopyOnWriteArrayList<>();

    @Autowired
    FleetWebSocketIT(TestRestTemplate restTemplate,
                     ObjectMapper objectMapper,
                     JdbcTemplate jdbcTemplate,
                     RedissonClient redissonClient,
                     @LocalServerPort int port) {
        this.restTemplate = restTemplate;
        this.objectMapper = objectMapper;
        this.jdbcTemplate = jdbcTemplate;
        this.redissonClient = redissonClient;
        this.port = port;
    }

    @BeforeEach
    void setUp() {
        resetState();
    }

    @AfterEach
    void tearDown() {
        clients.forEach(TestClient::closeNormally);
        clients.forEach(TestClient::awaitClosed);
        clients.clear();
        resetState();
    }

    @Test
    void ticketEndpointRequiresAdminAndStoresSingleUseTicketWithTtl() throws Exception {
        var unauthorized = postFleetTicket(null);
        assertProblem(unauthorized, HttpStatus.UNAUTHORIZED, "Unauthorized", "Authentication required");

        var driver = login(DRIVER_TWO_EMAIL);
        assertProblem(postFleetTicket(driver.token()), HttpStatus.FORBIDDEN, "Forbidden", "Access denied");
        var customer = login(CUSTOMER_EMAIL);
        assertProblem(postFleetTicket(customer.token()), HttpStatus.FORBIDDEN, "Forbidden", "Access denied");

        var admin = login(ADMIN_EMAIL);
        var response = postFleetTicket(admin.token());
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        var body = readTree(response.getBody());
        var ticket = body.get("ticket")
                .asText();
        assertThat(ticket).matches(URL_SAFE_TICKET);
        assertThat(body.get("expiresInSeconds")
                .asLong()).isEqualTo(30L);
        var bucket = redissonClient.<String>getBucket(TICKET_PREFIX + ticket);
        var payload = readTree(bucket.get());
        assertThat(payload.get("userId")
                .asText()).isEqualTo(admin.userId());
        assertThat(payload.size()).isEqualTo(1);
        assertThat(bucket.remainTimeToLive()).isGreaterThan(0L)
                .isLessThanOrEqualTo(30_000L);
    }

    @Test
    void invalidTicketsCloseWith4001WithoutSideEffects() throws Exception {
        var admin = login(ADMIN_EMAIL);

        var missing = connect(wsUri(null));
        assertRejected(missing, 4001);
        var malformed = connect(wsUri("short"));
        assertRejected(malformed, 4001);
        var unknown = connect(wsUri("x".repeat(43)));
        assertRejected(unknown, 4001);
        assertThat(redissonClient.getKeys()
                .countExists(GEO_KEY, UPDATED_KEY)).isZero();

        var ticket = issueTicket(admin.token());
        var first = connect(wsUri(ticket));
        first.send(viewportFrame(JOHANNESBURG_LATITUDE, JOHANNESBURG_LONGITUDE, 15));
        first.awaitFrame("SNAPSHOT", frame -> frame.path("locations")
                .isArray());
        var reused = connect(wsUri(ticket));
        assertRejected(reused, 4001);

        var expiredTicket = issueTicket(admin.token());
        var bucket = redissonClient.<String>getBucket(TICKET_PREFIX + expiredTicket);
        bucket.expire(Duration.ofMillis(150));
        await().atMost(TIMEOUT)
                .untilAsserted(() -> assertThat(bucket.isExists()).isFalse());
        var expired = connect(wsUri(expiredTicket));
        assertRejected(expired, 4001);
        assertThat(first.closeStatus()).isNull();
    }

    @Test
    void adminSnapshotReturnsSortedInRadiusDriversAndEmptySnapshotWhenNone() throws Exception {
        var driverTwo = login(DRIVER_TWO_EMAIL);
        var driverThree = login(DRIVER_THREE_EMAIL);
        var driverFour = login(DRIVER_FOUR_EMAIL);
        assertThat(putDriverLocation(driverFour.token(), CAPE_TOWN_LATITUDE, CAPE_TOWN_LONGITUDE)
                .getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(putDriverLocation(driverTwo.token(), JOHANNESBURG_LATITUDE, JOHANNESBURG_LONGITUDE)
                .getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(putDriverLocation(driverThree.token(), -26.10, JOHANNESBURG_LONGITUDE)
                .getStatusCode()).isEqualTo(HttpStatus.OK);
        var admin = login(ADMIN_EMAIL);
        var client = connect(wsUri(issueTicket(admin.token())));

        client.send(viewportFrame(JOHANNESBURG_LATITUDE, JOHANNESBURG_LONGITUDE, 15));
        client.awaitFrame("SNAPSHOT", frame -> frame.path("locations")
                .size() == 2);

        var snapshot = client.framesOfType("SNAPSHOT")
                .get(0);
        var locations = snapshot.get("locations");
        assertThat(locations.size()).isEqualTo(2);
        assertThat(locations.get(0)
                .get("driverId")
                .asLong()).isEqualTo(2L);
        assertThat(locations.get(0)
                .get("driverName")
                .asText()).isEqualTo("Thabo Mokoena");
        assertThat(locations.get(0)
                .get("latitude")
                .asDouble()).isCloseTo(JOHANNESBURG_LATITUDE, within(0.001));
        assertThat(locations.get(0)
                .get("longitude")
                .asDouble()).isCloseTo(JOHANNESBURG_LONGITUDE, within(0.001));
        assertThat(Instant.parse(locations.get(0)
                .get("updatedAt")
                .asText())).isBetween(
                Instant.now()
                        .minusSeconds(30),
                Instant.now()
                        .plusSeconds(1)
        );
        assertThat(locations.get(1)
                .get("driverId")
                .asLong()).isEqualTo(3L);
        assertThat(locations.get(1)
                .get("driverName")
                .asText()).isEqualTo("Pieter van der Merwe");

        client.send(viewportFrame(0, 0, 15));
        await().atMost(TIMEOUT)
                .untilAsserted(() -> {
                    var snapshots = client.framesOfType("SNAPSHOT");
                    assertThat(snapshots).hasSize(2);
                    assertThat(snapshots.get(1)
                            .path("locations")
                            .isArray()).isTrue();
                    assertThat(snapshots.get(1)
                            .path("locations")
                            .size()).isZero();
                });
    }

    @Test
    void staleSoftDeletedAndMissingUsersAreExcludedAndStaleEntriesPruned() throws Exception {
        var geo = redissonClient.<String>getGeo(GEO_KEY);
        var updated = redissonClient.<String, String>getMap(UPDATED_KEY);
        var fresh = Instant.now()
                .minusSeconds(5)
                .toString();
        var stale = Instant.now()
                .minus(Duration.ofMinutes(3))
                .toString();
        geo.add(JOHANNESBURG_LONGITUDE, JOHANNESBURG_LATITUDE, "2");
        updated.put("2", fresh);
        geo.add(JOHANNESBURG_LONGITUDE, JOHANNESBURG_LATITUDE, "3");
        updated.put("3", stale);
        jdbcTemplate.update("UPDATE users SET deleted_at = CURRENT_TIMESTAMP WHERE id = 4");
        geo.add(JOHANNESBURG_LONGITUDE, JOHANNESBURG_LATITUDE, "4");
        updated.put("4", fresh);
        geo.add(JOHANNESBURG_LONGITUDE, JOHANNESBURG_LATITUDE, "9999");
        updated.put("9999", fresh);
        var admin = login(ADMIN_EMAIL);
        var client = connect(wsUri(issueTicket(admin.token())));

        client.send(viewportFrame(JOHANNESBURG_LATITUDE, JOHANNESBURG_LONGITUDE, 15));
        client.awaitFrame("SNAPSHOT", frame -> frame.path("locations")
                .size() == 1);

        var snapshot = client.framesOfType("SNAPSHOT")
                .get(0);
        var locations = snapshot.get("locations");
        assertThat(locations.size()).isEqualTo(1);
        assertThat(locations.get(0)
                .get("driverId")
                .asLong()).isEqualTo(2L);
        assertThat(locations.get(0)
                .get("driverName")
                .asText()).isEqualTo("Thabo Mokoena");
        assertThat(geo.contains("3")).isFalse();
        assertThat(updated.get("3")).isNull();
        assertThat(geo.contains("2")).isTrue();
        assertThat(geo.contains("4")).isTrue();
        assertThat(geo.contains("9999")).isTrue();
    }

    @Test
    void twoAdminsReceiveLocationEventsWithRadiusFilteringAndEnterLeaveTransitions() throws Exception {
        var admin = login(ADMIN_EMAIL);
        var johannesburgAdmin = connect(wsUri(issueTicket(admin.token())));
        var capeTownAdmin = connect(wsUri(issueTicket(admin.token())));
        johannesburgAdmin.send(viewportFrame(JOHANNESBURG_LATITUDE, JOHANNESBURG_LONGITUDE, 15));
        capeTownAdmin.send(viewportFrame(CAPE_TOWN_LATITUDE, CAPE_TOWN_LONGITUDE, 15));
        johannesburgAdmin.awaitFrame("SNAPSHOT", frame -> frame.path("locations")
                .isArray());
        capeTownAdmin.awaitFrame("SNAPSHOT", frame -> frame.path("locations")
                .isArray());
        var driver = login(DRIVER_TWO_EMAIL);

        assertThat(putDriverLocation(driver.token(), JOHANNESBURG_LATITUDE, JOHANNESBURG_LONGITUDE)
                .getStatusCode()).isEqualTo(HttpStatus.OK);

        johannesburgAdmin.awaitFrame("LOCATION", frame ->
                frame.path("location")
                        .path("driverId")
                        .asLong() == 2L
                        && "Thabo Mokoena".equals(frame.path("location")
                        .path("driverName")
                        .asText()));
        var firstLocation = johannesburgAdmin.framesOfType("LOCATION")
                .get(0)
                .get("location");
        assertThat(firstLocation.get("latitude")
                .asDouble()).isCloseTo(JOHANNESBURG_LATITUDE, within(0.001));
        assertThat(firstLocation.get("longitude")
                .asDouble()).isCloseTo(JOHANNESBURG_LONGITUDE, within(0.001));
        assertThat(Instant.parse(firstLocation.get("updatedAt")
                .asText())).isNotNull();
        await().during(Duration.ofMillis(300))
                .atMost(TIMEOUT)
                .untilAsserted(() -> {
                    assertThat(capeTownAdmin.framesOfType("LOCATION")).isEmpty();
                    assertThat(capeTownAdmin.framesOfType("REMOVED")).isEmpty();
                });

        assertThat(putDriverLocation(driver.token(), CAPE_TOWN_LATITUDE, CAPE_TOWN_LONGITUDE)
                .getStatusCode()).isEqualTo(HttpStatus.OK);
        johannesburgAdmin.awaitFrame("REMOVED", frame -> frame.path("driverId")
                .asLong() == 2L);
        capeTownAdmin.awaitFrame("LOCATION", frame -> frame.path("location")
                .path("driverId")
                .asLong() == 2L);

        assertThat(putDriverLocation(driver.token(), JOHANNESBURG_LATITUDE, JOHANNESBURG_LONGITUDE)
                .getStatusCode()).isEqualTo(HttpStatus.OK);
        capeTownAdmin.awaitFrame("REMOVED", frame -> frame.path("driverId")
                .asLong() == 2L);
        await().atMost(TIMEOUT)
                .untilAsserted(() -> assertThat(johannesburgAdmin.framesOfType("LOCATION")).hasSize(2));
    }

    @Test
    void driverDeleteSendsRemovedToVisibleSessionsAndClearsRedis() throws Exception {
        var admin = login(ADMIN_EMAIL);
        var firstAdmin = connect(wsUri(issueTicket(admin.token())));
        var secondAdmin = connect(wsUri(issueTicket(admin.token())));
        firstAdmin.send(viewportFrame(JOHANNESBURG_LATITUDE, JOHANNESBURG_LONGITUDE, 15));
        secondAdmin.send(viewportFrame(JOHANNESBURG_LATITUDE, JOHANNESBURG_LONGITUDE, 15));
        firstAdmin.awaitFrame("SNAPSHOT", frame -> frame.path("locations")
                .isArray());
        secondAdmin.awaitFrame("SNAPSHOT", frame -> frame.path("locations")
                .isArray());
        var driver = login(DRIVER_TWO_EMAIL);
        assertThat(putDriverLocation(driver.token(), JOHANNESBURG_LATITUDE, JOHANNESBURG_LONGITUDE)
                .getStatusCode()).isEqualTo(HttpStatus.OK);
        firstAdmin.awaitFrame("LOCATION", frame -> frame.path("location")
                .path("driverId")
                .asLong() == 2L);
        secondAdmin.awaitFrame("LOCATION", frame -> frame.path("location")
                .path("driverId")
                .asLong() == 2L);

        var deleteResponse = deleteDriverLocation(driver.token());

        assertThat(deleteResponse.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        firstAdmin.awaitFrame("REMOVED", frame -> frame.path("driverId")
                .asLong() == 2L);
        secondAdmin.awaitFrame("REMOVED", frame -> frame.path("driverId")
                .asLong() == 2L);
        assertThat(redissonClient.<String>getGeo(GEO_KEY)
                .contains("2")).isFalse();
        assertThat(redissonClient.<String, String>getMap(UPDATED_KEY)
                .get("2")).isNull();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM driver_locations WHERE driver_id = 2",
                Integer.class
        )).isZero();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT is_online FROM users WHERE id = 2",
                Boolean.class
        )).isFalse();
    }

    @Test
    void invalidFramesAndViewportReturnErrorsAndKeepConnectionOpen() throws Exception {
        var admin = login(ADMIN_EMAIL);
        var client = connect(wsUri(issueTicket(admin.token())));
        var invalidFrames = List.of(
                "{not json",
                "{\"type\":\"UNKNOWN\"}",
                "{}",
                "[]"
        );
        invalidFrames.forEach(frame -> {
            try {
                client.send(frame);
            } catch (IOException ex) {
                throw new IllegalStateException(ex);
            }
        });
        await().atMost(TIMEOUT)
                .untilAsserted(() -> {
                    var errors = client.framesOfType("ERROR");
                    assertThat(errors).hasSize(4);
                    assertThat(errors).allSatisfy(error -> {
                        assertThat(error.get("type")
                                .asText()).isEqualTo("ERROR");
                        assertThat(error.get("code")
                                .asText()).isEqualTo("INVALID_FRAME");
                    });
                });
        var invalidViewports = List.of(
                "{\"type\":\"VIEWPORT\",\"latitude\":-26.2041,\"longitude\":28.0473,\"radiusKm\":51}",
                "{\"type\":\"VIEWPORT\",\"latitude\":-26.2041,\"longitude\":28.0473}",
                "{\"type\":\"VIEWPORT\",\"latitude\":91,\"longitude\":28.0473,\"radiusKm\":15}"
        );
        invalidViewports.forEach(frame -> {
            try {
                client.send(frame);
            } catch (IOException ex) {
                throw new IllegalStateException(ex);
            }
        });
        await().atMost(TIMEOUT)
                .untilAsserted(() -> {
                    var errors = client.framesOfType("ERROR");
                    assertThat(errors).hasSize(7);
                    assertThat(errors.subList(4, 7)).allSatisfy(error -> {
                        assertThat(error.get("type")
                                .asText()).isEqualTo("ERROR");
                        assertThat(error.get("code")
                                .asText()).isEqualTo("INVALID_VIEWPORT");
                    });
                });
        assertThat(client.closeStatus()).isNull();

        client.send(viewportFrame(JOHANNESBURG_LATITUDE, JOHANNESBURG_LONGITUDE, 15));
        client.awaitFrame("SNAPSHOT", frame -> frame.path("locations")
                .isArray());
        assertThat(client.closeStatus()).isNull();
    }

    @Test
    void pingProducesNoReply() throws Exception {
        var admin = login(ADMIN_EMAIL);
        var client = connect(wsUri(issueTicket(admin.token())));

        client.send("{\"type\":\"PING\"}");

        await().during(Duration.ofMillis(300))
                .atMost(TIMEOUT)
                .untilAsserted(() -> assertThat(client.frames()).isEmpty());
        assertThat(client.closeStatus()).isNull();
    }

    private void resetState() {
        redissonClient.getKeys()
                .deleteByPattern("fleet:*");
        jdbcTemplate.update("DELETE FROM driver_locations");
        jdbcTemplate.update("UPDATE users SET is_online = false WHERE id IN (2, 3, 4)");
        jdbcTemplate.update("UPDATE users SET deleted_at = NULL WHERE id = 4");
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

    private ResponseEntity<String> postFleetTicket(String token) {
        var headers = new HttpHeaders();
        if (Objects.nonNull(token)) {
            headers.setBearerAuth(token);
        }
        return restTemplate.postForEntity(
                "/api/fleet/tickets",
                new HttpEntity<>(headers),
                String.class
        );
    }

    private String issueTicket(String token) throws Exception {
        var response = postFleetTicket(token);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return readTree(response.getBody()).get("ticket")
                .asText();
    }

    private ResponseEntity<String> putDriverLocation(String token, double latitude, double longitude) {
        var headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        try {
            var body = objectMapper.writeValueAsString(Map.of(
                    "latitude", latitude,
                    "longitude", longitude
            ));
            return restTemplate.exchange(
                    "/api/driver/location",
                    HttpMethod.PUT,
                    new HttpEntity<>(body, headers),
                    String.class
            );
        } catch (Exception ex) {
            throw new IllegalStateException("Unable to serialize location body", ex);
        }
    }

    private ResponseEntity<String> deleteDriverLocation(String token) {
        var headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return restTemplate.exchange(
                "/api/driver/location",
                HttpMethod.DELETE,
                new HttpEntity<>(headers),
                String.class
        );
    }

    private String viewportFrame(double latitude, double longitude, double radiusKm) {
        try {
            return objectMapper.writeValueAsString(Map.of(
                    "type", "VIEWPORT",
                    "latitude", latitude,
                    "longitude", longitude,
                    "radiusKm", radiusKm
            ));
        } catch (Exception ex) {
            throw new IllegalStateException("Unable to serialize viewport frame", ex);
        }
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
        var builder = UriComponentsBuilder.fromUriString("ws://localhost:" + port + "/fleet");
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

    private void assertProblem(ResponseEntity<String> response,
                               HttpStatus status,
                               String title,
                               String detail) {
        assertThat(response.getStatusCode()).isEqualTo(status);
        assertThat(response.getHeaders()
                .getContentType()).isNotNull();
        assertThat(response.getHeaders()
                .getContentType()
                .isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)).isTrue();
        var body = readTree(response.getBody());
        assertThat(body.get("title")
                .asText()).isEqualTo(title);
        assertThat(body.get("status")
                .asInt()).isEqualTo(status.value());
        assertThat(body.get("detail")
                .asText()).isEqualTo(detail);
    }

    private void assertRejected(TestClient client, int expectedCode) {
        var closeStatus = client.awaitClose();
        assertThat(closeStatus.getCode()).isEqualTo(expectedCode);
        assertThat(client.frames()).isEmpty();
    }

    private record LoginSession(String token, String userId) {
    }

    private final class TestClient extends TextWebSocketHandler {

        private final ObjectMapper mapper;
        private final List<JsonNode> frames = new CopyOnWriteArrayList<>();
        private final AtomicReference<CloseStatus> closeStatus = new AtomicReference<>();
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
                throw new IllegalStateException("Invalid server frame", ex);
            }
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
                throw new IllegalStateException("Fleet test client is not connected");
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

        private void awaitFrame(String type, Predicate<JsonNode> predicate) {
            await().atMost(TIMEOUT)
                    .untilAsserted(() -> assertThat(frames.stream()
                            .filter(frame -> type.equals(frame.path("type")
                                    .asText()))
                            .filter(predicate)
                            .findFirst()).isPresent());
        }

        private CloseStatus awaitClose() {
            await().atMost(TIMEOUT)
                    .untilAsserted(() -> assertThat(closeStatus.get()).isNotNull());
            return closeStatus.get();
        }

        private void awaitClosed() {
            await().atMost(TIMEOUT)
                    .untilAsserted(() -> assertThat(closed.getCount()).isZero());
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
                    throw new IllegalStateException("Failed to close test client", ex);
                }
            }
        }
    }
}
