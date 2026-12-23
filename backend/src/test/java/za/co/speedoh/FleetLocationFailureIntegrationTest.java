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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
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
import za.co.speedoh.exceptions.FleetStorageException;
import za.co.speedoh.fleet.model.FleetLocation;
import za.co.speedoh.fleet.model.FleetViewport;
import za.co.speedoh.service.FleetLocationService;

import java.io.IOException;
import java.math.BigDecimal;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class FleetLocationFailureIntegrationTest {

    private static final int REDIS_PORT = 6379;
    private static final String ADMIN_EMAIL = "admin@speedoh.co.za";
    private static final String DRIVER_EMAIL = "thabo.mokoena@speedoh.co.za";
    private static final String PASSWORD = "Speedoh@123";
    private static final String ALLOWED_ORIGIN = "http://localhost:4200";
    private static final Duration TIMEOUT = Duration.ofSeconds(10);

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

    @MockitoBean
    private FleetLocationService fleetLocationService;

    private final TestRestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final JdbcTemplate jdbcTemplate;
    private final RedissonClient redissonClient;
    private final int port;
    private final List<TestClient> clients = new CopyOnWriteArrayList<>();

    @Autowired
    FleetLocationFailureIntegrationTest(TestRestTemplate restTemplate,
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
        redissonClient.getKeys()
                .deleteByPattern("fleet:*");
        jdbcTemplate.update("DELETE FROM driver_locations");
        jdbcTemplate.update("UPDATE users SET is_online = false WHERE id IN (2, 3, 4)");
    }

    @AfterEach
    void tearDown() {
        clients.forEach(TestClient::closeNormally);
        clients.forEach(TestClient::awaitClosed);
        clients.clear();
        redissonClient.getKeys()
                .deleteByPattern("fleet:*");
        jdbcTemplate.update("DELETE FROM driver_locations");
        jdbcTemplate.update("UPDATE users SET is_online = false WHERE id IN (2, 3, 4)");
    }

    @Test
    void putLocationStorageFailureReturnsGeneric500AndRollsBackDatabase() throws Exception {
        var driver = login(DRIVER_EMAIL);
        doThrow(new FleetStorageException("redis down"))
                .when(fleetLocationService)
                .storeLocation(
                        eq(2L),
                        eq("Thabo Mokoena"),
                        anyDouble(),
                        anyDouble(),
                        any(Instant.class)
                );

        var response = putLocation(driver.token(), "-26.2041", "28.0473");

        assertProblem(response, HttpStatus.INTERNAL_SERVER_ERROR, "Internal Server Error",
                "An unexpected error occurred");
        assertNoInternals(response.getBody());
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
    void deleteLocationStorageFailureReturnsGeneric500AndPreservesDatabaseState() throws Exception {
        jdbcTemplate.update(
                "INSERT INTO driver_locations (driver_id, latitude, longitude, updated_at) "
                        + "VALUES (2, -26.2041, 28.0473, CURRENT_TIMESTAMP)"
        );
        jdbcTemplate.update("UPDATE users SET is_online = true WHERE id = 2");
        var driver = login(DRIVER_EMAIL);
        doThrow(new FleetStorageException("redis down"))
                .when(fleetLocationService)
                .removeLocation(2L);

        var response = deleteLocation(driver.token());

        assertProblem(response, HttpStatus.INTERNAL_SERVER_ERROR, "Internal Server Error",
                "An unexpected error occurred");
        assertNoInternals(response.getBody());
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM driver_locations WHERE driver_id = 2",
                Integer.class
        )).isEqualTo(1);
        var stored = jdbcTemplate.queryForMap(
                "SELECT latitude, longitude FROM driver_locations WHERE driver_id = 2"
        );
        assertThat((BigDecimal) stored.get("latitude")).isEqualByComparingTo("-26.2041");
        assertThat((BigDecimal) stored.get("longitude")).isEqualByComparingTo("28.0473");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT is_online FROM users WHERE id = 2",
                Boolean.class
        )).isTrue();
    }

    @Test
    void snapshotStorageFailureSendsErrorAndRecoversOnNextViewport() throws Exception {
        var location = new FleetLocation(
                2L,
                "Thabo Mokoena",
                -26.2041,
                28.0473,
                Instant.parse("2026-12-19T20:00:00Z")
        );
        when(fleetLocationService.findLocationsInViewport(any(FleetViewport.class)))
                .thenThrow(new FleetStorageException("redis down"))
                .thenReturn(List.of(location));
        var admin = login(ADMIN_EMAIL);
        var client = connect(wsUri(issueTicket(admin.token())));

        client.send("{\"type\":\"VIEWPORT\",\"latitude\":-26.2041,\"longitude\":28.0473,\"radiusKm\":15}");
        client.awaitFrame("ERROR", frame -> "STORAGE_UNAVAILABLE".equals(frame.path("code")
                .asText()));
        assertThat(client.closeStatus()).isNull();

        client.send("{\"type\":\"VIEWPORT\",\"latitude\":-26.2041,\"longitude\":28.0473,\"radiusKm\":15}");
        client.awaitFrame("SNAPSHOT", frame -> frame.path("locations")
                .size() == 1
                && frame.path("locations")
                .get(0)
                .path("driverId")
                .asLong() == 2L);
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
                body.get("token")
                        .asText(),
                body.get("user")
                        .get("id")
                        .asText()
        );
    }

    private ResponseEntity<String> putLocation(String token, String latitude, String longitude) {
        var headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        var body = "{\"latitude\":" + latitude + ",\"longitude\":" + longitude + "}";
        return restTemplate.exchange(
                "/api/driver/location",
                HttpMethod.PUT,
                new HttpEntity<>(body, headers),
                String.class
        );
    }

    private ResponseEntity<String> deleteLocation(String token) {
        var headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return restTemplate.exchange(
                "/api/driver/location",
                HttpMethod.DELETE,
                new HttpEntity<>(headers),
                String.class
        );
    }

    private String issueTicket(String token) throws Exception {
        var headers = new HttpHeaders();
        headers.setBearerAuth(token);
        var response = restTemplate.postForEntity(
                "/api/fleet/tickets",
                new HttpEntity<>(headers),
                String.class
        );
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return readTree(response.getBody()).get("ticket")
                .asText();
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
        return UriComponentsBuilder.fromUriString("ws://localhost:" + port + "/fleet")
                .queryParam("ticket", ticket)
                .build()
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

    private void assertNoInternals(String body) {
        assertThat(body)
                .doesNotContain("Exception")
                .doesNotContain("java.")
                .doesNotContain("org.springframework")
                .doesNotContain("za.co.speedoh")
                .doesNotContain("SQL")
                .doesNotContain("select ")
                .doesNotContain("insert ")
                .doesNotContain("stack");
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

        private void awaitFrame(String type, Predicate<JsonNode> predicate) {
            await().atMost(TIMEOUT)
                    .untilAsserted(() -> assertThat(frames.stream()
                            .filter(frame -> type.equals(frame.path("type")
                                    .asText()))
                            .filter(predicate)
                            .findFirst()).isPresent());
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

        private void awaitClosed() {
            await().atMost(TIMEOUT)
                    .untilAsserted(() -> assertThat(closed.getCount()).isZero());
        }
    }
}
