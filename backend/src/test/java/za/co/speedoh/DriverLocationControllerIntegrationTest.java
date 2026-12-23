package za.co.speedoh;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@AutoConfigureMockMvc
@Transactional
class DriverLocationControllerIntegrationTest extends AbstractIntegrationTest {

    private static final int REDIS_PORT = 6379;
    private static final String GEO_KEY = "fleet:locations:geo";
    private static final String UPDATED_KEY = "fleet:locations:updated";
    private static final String EVENTS_TOPIC = "fleet:events";

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:6.2")
            .withExposedPorts(REDIS_PORT)
            .waitingFor(Wait.forListeningPort());

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        registry.add("chat.redis.address", () ->
                "redis://" + REDIS.getHost() + ":" + REDIS.getMappedPort(REDIS_PORT));
    }

    private final MockMvc mockMvc;
    private final ObjectMapper objectMapper;
    private final JdbcTemplate jdbcTemplate;
    private final RedissonClient redissonClient;

    @Autowired
    DriverLocationControllerIntegrationTest(MockMvc mockMvc,
                                            ObjectMapper objectMapper,
                                            JdbcTemplate jdbcTemplate,
                                            RedissonClient redissonClient) {
        this.mockMvc = mockMvc;
        this.objectMapper = objectMapper;
        this.jdbcTemplate = jdbcTemplate;
        this.redissonClient = redissonClient;
    }

    @BeforeEach
    void flushFleetKeysBeforeTest() {
        redissonClient.getKeys()
                .deleteByPattern("fleet:*");
    }

    @AfterEach
    void flushFleetKeysAfterTest() {
        redissonClient.getKeys()
                .deleteByPattern("fleet:*");
    }

    @Test
    void putLocationUpsertsRowAndMarksDriverOnline() throws Exception {
        var token = AuthTestSupport.loginAsDriver(mockMvc, objectMapper);
        var before = LocalDateTime.now().minusSeconds(1);
        var result = mockMvc.perform(put("/api/driver/location")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"latitude\":-26.2041,\"longitude\":28.0473}"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.driverId").value(2))
                .andReturn();
        var after = LocalDateTime.now().plusSeconds(1);
        var response = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(response.get("latitude").decimalValue()).isEqualByComparingTo("-26.2041");
        assertThat(response.get("longitude").decimalValue()).isEqualByComparingTo("28.0473");
        var updatedAt = LocalDateTime.parse(response.get("updatedAt").asText());
        assertThat(updatedAt).isBetween(before, after);

        var stored = jdbcTemplate.queryForMap(
                "SELECT driver_id, latitude, longitude, updated_at FROM driver_locations WHERE driver_id = 2"
        );
        assertThat(((Number) stored.get("driver_id")).longValue()).isEqualTo(2L);
        assertThat((BigDecimal) stored.get("latitude")).isEqualByComparingTo("-26.2041");
        assertThat((BigDecimal) stored.get("longitude")).isEqualByComparingTo("28.0473");
        assertThat(stored.get("updated_at")).isNotNull();

        var online = jdbcTemplate.queryForObject(
                "SELECT is_online FROM users WHERE id = 2",
                Boolean.class
        );
        assertThat(online).isTrue();

        var position = redissonClient.<String>getGeo(GEO_KEY)
                .pos("2")
                .get("2");
        assertThat(position).isNotNull();
        assertThat(position.getLatitude()).isCloseTo(-26.2041, within(0.001));
        assertThat(position.getLongitude()).isCloseTo(28.0473, within(0.001));
        var updatedInstant = Instant.parse(redissonClient.<String, String>getMap(UPDATED_KEY)
                .get("2"));
        assertThat(LocalDateTime.ofInstant(updatedInstant, ZoneId.systemDefault()))
                .isEqualTo(updatedAt);
    }

    @Test
    void putLocationPublishesLocationEventWithDriverNameAndMatchingInstant() throws Exception {
        var token = AuthTestSupport.loginAsDriver(mockMvc, objectMapper);
        var events = new CopyOnWriteArrayList<String>();
        var topic = redissonClient.getTopic(EVENTS_TOPIC);
        var listenerId = topic.addListener(String.class, (channel, message) -> events.add(message));
        try {
            var result = mockMvc.perform(put("/api/driver/location")
                            .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(token))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"latitude\":-26.2041,\"longitude\":28.0473}"))
                    .andExpect(status().isOk())
                    .andReturn();
            var response = objectMapper.readTree(result.getResponse().getContentAsString());
            var expectedInstant = LocalDateTime.parse(response.get("updatedAt")
                            .asText())
                    .atZone(ZoneId.systemDefault())
                    .toInstant();

            await().atMost(Duration.ofSeconds(10))
                    .untilAsserted(() -> {
                        var event = events.stream()
                                .map(this::readTree)
                                .filter(frame -> "LOCATION".equals(frame.path("type")
                                        .asText()))
                                .filter(frame -> frame.path("location")
                                        .path("driverId")
                                        .asLong() == 2L)
                                .findFirst();
                        assertThat(event).isPresent();
                        var location = event.get()
                                .get("location");
                        assertThat(location.get("driverName")
                                .asText()).isEqualTo("Thabo Mokoena");
                        assertThat(location.get("latitude")
                                .asDouble()).isCloseTo(-26.2041, within(0.0001));
                        assertThat(location.get("longitude")
                                .asDouble()).isCloseTo(28.0473, within(0.0001));
                        assertThat(Instant.parse(location.get("updatedAt")
                                .asText())).isEqualTo(expectedInstant);
                    });
        } finally {
            topic.removeListener(listenerId);
        }
    }

    @Test
    void putLocationUpdatesExistingRow() throws Exception {
        var token = AuthTestSupport.loginAsDriver(mockMvc, objectMapper);
        var authorization = AuthTestSupport.bearer(token);
        mockMvc.perform(put("/api/driver/location")
                        .header(HttpHeaders.AUTHORIZATION, authorization)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"latitude\":-26.2041,\"longitude\":28.0473}"))
                .andExpect(status().isOk());

        var secondResult = mockMvc.perform(put("/api/driver/location")
                        .header(HttpHeaders.AUTHORIZATION, authorization)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"latitude\":-33.9249,\"longitude\":18.4241}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.driverId").value(2))
                .andReturn();
        var response = objectMapper.readTree(secondResult.getResponse().getContentAsString());
        assertThat(response.get("latitude").decimalValue()).isEqualByComparingTo("-33.9249");
        assertThat(response.get("longitude").decimalValue()).isEqualByComparingTo("18.4241");

        var rowCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM driver_locations WHERE driver_id = 2",
                Integer.class
        );
        assertThat(rowCount).isEqualTo(1);
        var stored = jdbcTemplate.queryForMap(
                "SELECT latitude, longitude FROM driver_locations WHERE driver_id = 2"
        );
        assertThat((BigDecimal) stored.get("latitude")).isEqualByComparingTo("-33.9249");
        assertThat((BigDecimal) stored.get("longitude")).isEqualByComparingTo("18.4241");
        var position = redissonClient.<String>getGeo(GEO_KEY)
                .pos("2")
                .get("2");
        assertThat(position).isNotNull();
        assertThat(position.getLatitude()).isCloseTo(-33.9249, within(0.001));
        assertThat(position.getLongitude()).isCloseTo(18.4241, within(0.001));
    }

    @Test
    void putLocationAcceptsBoundaryCoordinatesAndSevenDecimals() throws Exception {
        var token = AuthTestSupport.loginAsDriver(mockMvc, objectMapper);
        var authorization = AuthTestSupport.bearer(token);
        for (var body : List.of(
                "{\"latitude\":90,\"longitude\":180}",
                "{\"latitude\":-90,\"longitude\":-180}",
                "{\"latitude\":-26.1234567,\"longitude\":28.1234567}"
        )) {
            mockMvc.perform(put("/api/driver/location")
                            .header(HttpHeaders.AUTHORIZATION, authorization)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isOk());
        }

        var stored = jdbcTemplate.queryForMap(
                "SELECT latitude, longitude FROM driver_locations WHERE driver_id = 2"
        );
        assertThat((BigDecimal) stored.get("latitude")).isEqualByComparingTo("-26.1234567");
        assertThat((BigDecimal) stored.get("longitude")).isEqualByComparingTo("28.1234567");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"latitude\":-26.2041}",
            "{\"longitude\":28.0473}",
            "{\"latitude\":90.0000001,\"longitude\":0}",
            "{\"latitude\":-90.1,\"longitude\":0}",
            "{\"latitude\":0,\"longitude\":180.0000001}",
            "{\"latitude\":0,\"longitude\":-180.1}",
            "{\"latitude\":26.12345678,\"longitude\":28.0}",
            "{\"latitude\":0,\"longitude\":28.12345678}",
            "{\"latitude\":1000,\"longitude\":0}"
    })
    void putLocationRejectsInvalidPayloads(String body) throws Exception {
        var token = AuthTestSupport.loginAsDriver(mockMvc, objectMapper);
        mockMvc.perform(put("/api/driver/location")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Validation failed"));

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM driver_locations WHERE driver_id = 2",
                Integer.class
        )).isZero();
        assertThat(redissonClient.<String>getGeo(GEO_KEY)
                .contains("2")).isFalse();
        assertThat(redissonClient.<String, String>getMap(UPDATED_KEY)
                .get("2")).isNull();
    }

    @Test
    void putLocationRejectsMalformedBody() throws Exception {
        var token = AuthTestSupport.loginAsDriver(mockMvc, objectMapper);
        var authorization = AuthTestSupport.bearer(token);
        for (var body : List.of("{not valid json", "{\"latitude\":\"abc\",\"longitude\":28}")) {
            var result = mockMvc.perform(put("/api/driver/location")
                            .header(HttpHeaders.AUTHORIZATION, authorization)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.title").value("Bad Request"))
                    .andExpect(jsonPath("$.status").value(400))
                    .andExpect(jsonPath("$.detail").value("Malformed or invalid request"))
                    .andReturn();
            assertNoInternals(result.getResponse().getContentAsString());
        }
        assertThat(redissonClient.<String>getGeo(GEO_KEY)
                .contains("2")).isFalse();
        assertThat(redissonClient.<String, String>getMap(UPDATED_KEY)
                .get("2")).isNull();
    }

    @Test
    void deleteLocationRemovesRowAndMarksDriverOfflineIdempotently() throws Exception {
        var driverTwoToken = AuthTestSupport.loginAsDriver(mockMvc, objectMapper);
        var driverThreeToken = AuthTestSupport.login(
                mockMvc,
                objectMapper,
                "pieter.vandermerwe@speedoh.co.za",
                "Speedoh@123"
        );
        mockMvc.perform(put("/api/driver/location")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(driverTwoToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"latitude\":-26.2041,\"longitude\":28.0473}"))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/driver/location")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(driverThreeToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"latitude\":-33.9249,\"longitude\":18.4241}"))
                .andExpect(status().isOk());

        mockMvc.perform(delete("/api/driver/location")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(driverTwoToken)))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        assertThat(redissonClient.<String>getGeo(GEO_KEY)
                .contains("2")).isFalse();
        assertThat(redissonClient.<String, String>getMap(UPDATED_KEY)
                .get("2")).isNull();
        assertThat(redissonClient.<String>getGeo(GEO_KEY)
                .contains("3")).isTrue();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM driver_locations WHERE driver_id = 2",
                Integer.class
        )).isZero();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM driver_locations WHERE driver_id = 3",
                Integer.class
        )).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT is_online FROM users WHERE id = 2",
                Boolean.class
        )).isFalse();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT is_online FROM users WHERE id = 3",
                Boolean.class
        )).isTrue();

        mockMvc.perform(delete("/api/driver/location")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(driverTwoToken)))
                .andExpect(status().isNoContent());
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM driver_locations WHERE driver_id = 3",
                Integer.class
        )).isEqualTo(1);

        var driverFourToken = AuthTestSupport.login(
                mockMvc,
                objectMapper,
                "lerato.dlamini@speedoh.co.za",
                "Speedoh@123"
        );
        mockMvc.perform(delete("/api/driver/location")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(driverFourToken)))
                .andExpect(status().isNoContent());
        assertThat(jdbcTemplate.queryForObject(
                "SELECT is_online FROM users WHERE id = 4",
                Boolean.class
        )).isFalse();
    }

    @Test
    void deleteLocationRemovesRedisEntriesAndPublishesRemovedEvent() throws Exception {
        var token = AuthTestSupport.loginAsDriver(mockMvc, objectMapper);
        mockMvc.perform(put("/api/driver/location")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"latitude\":-26.2041,\"longitude\":28.0473}"))
                .andExpect(status().isOk());
        assertThat(redissonClient.<String>getGeo(GEO_KEY)
                .contains("2")).isTrue();
        assertThat(redissonClient.<String, String>getMap(UPDATED_KEY)
                .get("2")).isNotNull();
        var events = new CopyOnWriteArrayList<String>();
        var topic = redissonClient.getTopic(EVENTS_TOPIC);
        var listenerId = topic.addListener(String.class, (channel, message) -> events.add(message));
        try {
            mockMvc.perform(delete("/api/driver/location")
                            .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(token)))
                    .andExpect(status().isNoContent());
            assertThat(redissonClient.<String>getGeo(GEO_KEY)
                    .contains("2")).isFalse();
            assertThat(redissonClient.<String, String>getMap(UPDATED_KEY)
                    .get("2")).isNull();

            await().atMost(Duration.ofSeconds(10))
                    .untilAsserted(() -> assertThat(events.stream()
                            .map(this::readTree)
                            .filter(frame -> "REMOVED".equals(frame.path("type")
                                    .asText()))
                            .filter(frame -> frame.path("driverId")
                                    .asLong() == 2L)
                            .findFirst()).isPresent());

            mockMvc.perform(delete("/api/driver/location")
                            .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(token)))
                    .andExpect(status().isNoContent());
            assertThat(redissonClient.<String>getGeo(GEO_KEY)
                    .contains("2")).isFalse();
            assertThat(redissonClient.<String, String>getMap(UPDATED_KEY)
                    .get("2")).isNull();
        } finally {
            topic.removeListener(listenerId);
        }
    }

    @Test
    void locationEndpointsRequireDriverRole() throws Exception {
        var adminToken = AuthTestSupport.loginAsAdmin(mockMvc, objectMapper);
        var customerToken = AuthTestSupport.loginAsCustomer(mockMvc, objectMapper);
        var validBody = "{\"latitude\":-26.2041,\"longitude\":28.0473}";

        mockMvc.perform(put("/api/driver/location")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validBody))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(jsonPath("$.title").value("Unauthorized"))
                .andExpect(jsonPath("$.detail").value("Authentication required"));
        mockMvc.perform(delete("/api/driver/location"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(jsonPath("$.detail").value("Authentication required"));

        for (var token : List.of(adminToken, customerToken)) {
            var authorization = AuthTestSupport.bearer(token);
            mockMvc.perform(put("/api/driver/location")
                            .header(HttpHeaders.AUTHORIZATION, authorization)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(validBody))
                    .andExpect(status().isForbidden())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.title").value("Forbidden"))
                    .andExpect(jsonPath("$.status").value(403))
                    .andExpect(jsonPath("$.detail").value("Access denied"));
            mockMvc.perform(delete("/api/driver/location")
                            .header(HttpHeaders.AUTHORIZATION, authorization))
                    .andExpect(status().isForbidden())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.detail").value("Access denied"));
        }

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM driver_locations",
                Integer.class
        )).isZero();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT is_online FROM users WHERE id = 2",
                Boolean.class
        )).isFalse();
        assertThat(redissonClient.<String>getGeo(GEO_KEY)
                .contains("2")).isFalse();
        assertThat(redissonClient.<String, String>getMap(UPDATED_KEY)
                .get("2")).isNull();
    }

    private JsonNode readTree(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (Exception ex) {
            throw new IllegalStateException("Invalid JSON response", ex);
        }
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
}
