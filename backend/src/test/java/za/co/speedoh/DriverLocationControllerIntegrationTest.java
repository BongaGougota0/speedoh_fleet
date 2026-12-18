package za.co.speedoh;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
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

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    private final MockMvc mockMvc;
    private final ObjectMapper objectMapper;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    DriverLocationControllerIntegrationTest(MockMvc mockMvc,
                                            ObjectMapper objectMapper,
                                            JdbcTemplate jdbcTemplate) {
        this.mockMvc = mockMvc;
        this.objectMapper = objectMapper;
        this.jdbcTemplate = jdbcTemplate;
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
