package za.co.speedoh;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@AutoConfigureMockMvc
@Transactional
class DriverControllerIntegrationTest extends AbstractIntegrationTest {

    private static final String USER_MODEL_TYPE = "App\\Models\\User";

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    private final MockMvc mockMvc;
    private final ObjectMapper objectMapper;
    private final JdbcTemplate jdbcTemplate;
    private final PasswordEncoder passwordEncoder;
    private String authorizationHeader;

    @Autowired
    DriverControllerIntegrationTest(MockMvc mockMvc,
                                    ObjectMapper objectMapper,
                                    JdbcTemplate jdbcTemplate,
                                    PasswordEncoder passwordEncoder) {
        this.mockMvc = mockMvc;
        this.objectMapper = objectMapper;
        this.jdbcTemplate = jdbcTemplate;
        this.passwordEncoder = passwordEncoder;
    }

    @BeforeEach
    void authenticate() throws Exception {
        authorizationHeader = AuthTestSupport.bearer(AuthTestSupport.loginAsAdmin(mockMvc, objectMapper));
    }

    @Test
    void listDriversRequiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/drivers"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(jsonPath("$.title").value("Unauthorized"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.detail").value("Authentication required"));
    }

    @Test
    void createDriverRequiresAuthentication() throws Exception {
        var payload = createPayload("Sipho Ndlovu", "sipho.unauth@speedoh.co.za", "+27821234995");
        mockMvc.perform(post("/api/drivers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(jsonPath("$.title").value("Unauthorized"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.detail").value("Authentication required"));
    }

    @Test
    void listDrivers() throws Exception {
        performAuthenticated(get("/api/drivers"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].id").value(2))
                .andExpect(jsonPath("$[1].id").value(3))
                .andExpect(jsonPath("$[2].id").value(4))
                .andExpect(jsonPath("$[0].code").value("DRV0001"))
                .andExpect(jsonPath("$[0].name").value("Thabo Mokoena"))
                .andExpect(jsonPath("$[0].email").value("thabo.mokoena@speedoh.co.za"))
                .andExpect(jsonPath("$[0].phone").value("+27821234501"))
                .andExpect(jsonPath("$[0].countryCode").value("+27"))
                .andExpect(jsonPath("$[0].commission").value(10.0))
                .andExpect(jsonPath("$[0].isActive").value(true))
                .andExpect(jsonPath("$[0].isOnline").value(false))
                .andExpect(jsonPath("$[0].language").value("en"))
                .andExpect(jsonPath("$[0].createdAt").exists())
                .andExpect(jsonPath("$[0].updatedAt").exists())
                .andExpect(jsonPath("$[0].password").doesNotExist())
                .andExpect(jsonPath("$[0].emailVerifiedAt").doesNotExist())
                .andExpect(jsonPath("$[0].rememberToken").doesNotExist())
                .andExpect(jsonPath("$[0].creatorId").doesNotExist())
                .andExpect(jsonPath("$[0].deletedAt").doesNotExist());
    }

    @Test
    void getDriver() throws Exception {
        performAuthenticated(get("/api/drivers/2"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(2))
                .andExpect(jsonPath("$.code").value("DRV0001"))
                .andExpect(jsonPath("$.name").value("Thabo Mokoena"))
                .andExpect(jsonPath("$.email").value("thabo.mokoena@speedoh.co.za"))
                .andExpect(jsonPath("$.phone").value("+27821234501"))
                .andExpect(jsonPath("$.countryCode").value("+27"))
                .andExpect(jsonPath("$.commission").value(10.0))
                .andExpect(jsonPath("$.isActive").value(true))
                .andExpect(jsonPath("$.isOnline").value(false))
                .andExpect(jsonPath("$.language").value("en"))
                .andExpect(jsonPath("$.createdAt").exists())
                .andExpect(jsonPath("$.updatedAt").exists())
                .andExpect(jsonPath("$.password").doesNotExist());
    }

    @ParameterizedTest
    @MethodSource("nonDriverOrMissingIds")
    void getDriverNotFound(long id) throws Exception {
        performAuthenticated(get("/api/drivers/{id}", id))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("Driver not found: " + id));
    }

    @Test
    void createDriver() throws Exception {
        var payload = createPayload("  Sipho Ndlovu  ", "sipho.ndlovu@speedoh.co.za", "  +27821234999  ");
        var result = performAuthenticated(post("/api/drivers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.code").value(nullValue()))
                .andExpect(jsonPath("$.name").value("Sipho Ndlovu"))
                .andExpect(jsonPath("$.email").value("sipho.ndlovu@speedoh.co.za"))
                .andExpect(jsonPath("$.phone").value("+27821234999"))
                .andExpect(jsonPath("$.countryCode").value(nullValue()))
                .andExpect(jsonPath("$.commission").value(0.0))
                .andExpect(jsonPath("$.isActive").value(true))
                .andExpect(jsonPath("$.isOnline").value(false))
                .andExpect(jsonPath("$.language").value("en"))
                .andExpect(jsonPath("$.createdAt").exists())
                .andExpect(jsonPath("$.updatedAt").exists())
                .andExpect(jsonPath("$.password").doesNotExist())
                .andReturn();

        var responseJson = objectMapper.readTree(result.getResponse().getContentAsString());
        var id = responseJson.get("id").asLong();
        assertThat(id).isGreaterThan(6L);

        var stored = jdbcTemplate.queryForMap(
                "SELECT email, phone, code, password, language, commission, is_active, is_online "
                        + "FROM users WHERE id = ?",
                id
        );
        assertThat(stored.get("email")).isEqualTo("sipho.ndlovu@speedoh.co.za");
        assertThat(stored.get("phone")).isEqualTo("+27821234999");
        assertThat(stored.get("code")).isNull();
        assertThat(stored.get("password")).isNotEqualTo("Speedoh@123");
        assertThat(passwordEncoder.matches("Speedoh@123", (String) stored.get("password"))).isTrue();
        assertThat(stored.get("language")).isEqualTo("en");
        assertThat((BigDecimal) stored.get("commission")).isEqualByComparingTo("0.00");
        assertThat(stored.get("is_active")).isEqualTo(true);
        assertThat(stored.get("is_online")).isEqualTo(false);

        var roleRows = jdbcTemplate.queryForList(
                "SELECT role_id, model_type FROM model_has_roles WHERE model_id = ?",
                id
        );
        assertThat(roleRows).hasSize(1);
        assertThat(((Number) roleRows.get(0).get("role_id")).longValue()).isEqualTo(2L);
        assertThat(roleRows.get(0).get("model_type")).isEqualTo(USER_MODEL_TYPE);

        performAuthenticated(get("/api/drivers/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Sipho Ndlovu"))
                .andExpect(jsonPath("$.password").doesNotExist());

        performAuthenticated(get("/api/drivers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4));
    }

    @Test
    void createDriverExplicitFields() throws Exception {
        var payload = createPayload("  Sipho Ndlovu  ", "sipho.explicit@speedoh.co.za", "  +27821234998  ");
        payload.put("code", "  DRV9001  ");
        payload.put("countryCode", " +27 ");
        payload.put("language", " zu ");
        payload.put("commission", new BigDecimal("12.50"));

        performAuthenticated(post("/api/drivers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("DRV9001"))
                .andExpect(jsonPath("$.countryCode").value("+27"))
                .andExpect(jsonPath("$.language").value("zu"))
                .andExpect(jsonPath("$.commission").value(12.5))
                .andExpect(jsonPath("$.phone").value("+27821234998"))
                .andExpect(jsonPath("$.isActive").value(true))
                .andExpect(jsonPath("$.isOnline").value(false));

        var withoutCode = createPayload("No Code Driver", "no.code@speedoh.co.za", "+27821234997");
        performAuthenticated(post("/api/drivers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(withoutCode)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value(nullValue()));

        var blankCode = createPayload("Blank Code Driver", "blank.code@speedoh.co.za", "+27821234996");
        blankCode.put("code", "   ");
        performAuthenticated(post("/api/drivers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(blankCode)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value(nullValue()));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidCreatePayloads")
    void createDriverValidation(String scenario, String payload) throws Exception {
        performAuthenticated(post("/api/drivers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Validation failed"));
    }

    @Test
    void createDriverDuplicateEmail() throws Exception {
        var payload = createPayload("Duplicate Email", "admin@speedoh.co.za", "+27820002201");
        performAuthenticated(post("/api/drivers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.detail").value("Email already exists: admin@speedoh.co.za"));
    }

    @Test
    void createDriverDuplicatePhone() throws Exception {
        var payload = createPayload("Duplicate Phone", "duplicate.phone@speedoh.co.za", "  +27821234501  ");
        performAuthenticated(post("/api/drivers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.detail").value("Phone already exists: +27821234501"));
    }

    @Test
    void createDriverDuplicateCode() throws Exception {
        var payload = createPayload("Duplicate Code", "duplicate.code@speedoh.co.za", "+27820002202");
        payload.put("code", "DRV0001");
        performAuthenticated(post("/api/drivers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.detail").value("Code already exists: DRV0001"));
    }

    @Test
    void updateDriverSameOwnIdentityAllowed() throws Exception {
        var before = jdbcTemplate.queryForMap(
                "SELECT password, updated_at FROM users WHERE id = 2"
        );
        var payload = new HashMap<String, Object>();
        payload.put("name", "Thabo Mokoena");
        payload.put("email", "thabo.mokoena@speedoh.co.za");
        payload.put("phone", "+27821234501");
        payload.put("code", "DRV0001");

        performAuthenticated(put("/api/drivers/2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(2))
                .andExpect(jsonPath("$.name").value("Thabo Mokoena"))
                .andExpect(jsonPath("$.email").value("thabo.mokoena@speedoh.co.za"))
                .andExpect(jsonPath("$.phone").value("+27821234501"))
                .andExpect(jsonPath("$.code").value("DRV0001"))
                .andExpect(jsonPath("$.countryCode").value(nullValue()))
                .andExpect(jsonPath("$.language").value("en"))
                .andExpect(jsonPath("$.commission").value(0.0))
                .andExpect(jsonPath("$.isActive").value(true))
                .andExpect(jsonPath("$.isOnline").value(false))
                .andExpect(jsonPath("$.password").doesNotExist());

        var after = jdbcTemplate.queryForMap(
                "SELECT password, updated_at FROM users WHERE id = 2"
        );
        assertThat(after.get("password")).isEqualTo(before.get("password"));
        assertThat((Timestamp) after.get("updated_at")).isAfter((Timestamp) before.get("updated_at"));
    }

    @Test
    void updateDriverFullReplacementDefaults() throws Exception {
        var before = jdbcTemplate.queryForMap(
                "SELECT password, updated_at FROM users WHERE id = 2"
        );
        var payload = new HashMap<String, Object>();
        payload.put("name", "  Thabo M. Mokoena  ");
        payload.put("email", "thabo.updated@speedoh.co.za");
        payload.put("phone", "  +27821234999  ");

        performAuthenticated(put("/api/drivers/2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Thabo M. Mokoena"))
                .andExpect(jsonPath("$.email").value("thabo.updated@speedoh.co.za"))
                .andExpect(jsonPath("$.phone").value("+27821234999"))
                .andExpect(jsonPath("$.code").value(nullValue()))
                .andExpect(jsonPath("$.countryCode").value(nullValue()))
                .andExpect(jsonPath("$.language").value("en"))
                .andExpect(jsonPath("$.commission").value(0.0))
                .andExpect(jsonPath("$.isActive").value(true))
                .andExpect(jsonPath("$.isOnline").value(false))
                .andExpect(jsonPath("$.password").doesNotExist());

        var after = jdbcTemplate.queryForMap(
                "SELECT password, updated_at FROM users WHERE id = 2"
        );
        assertThat(after.get("password")).isEqualTo(before.get("password"));
        assertThat(passwordEncoder.matches("Speedoh@123", (String) after.get("password"))).isTrue();
        assertThat((Timestamp) after.get("updated_at")).isAfter((Timestamp) before.get("updated_at"));

        var roleRows = jdbcTemplate.queryForList(
                "SELECT role_id, model_type FROM model_has_roles WHERE model_id = ?",
                2L
        );
        assertThat(roleRows).hasSize(1);
        assertThat(((Number) roleRows.get(0).get("role_id")).longValue()).isEqualTo(2L);
        assertThat(roleRows.get(0).get("model_type")).isEqualTo(USER_MODEL_TYPE);
    }

    @Test
    void updateDriverExplicitFields() throws Exception {
        var before = jdbcTemplate.queryForMap(
                "SELECT password, updated_at FROM users WHERE id = 3"
        );
        var payload = new HashMap<String, Object>();
        payload.put("name", "  Pieter van der Merwe  ");
        payload.put("email", "pieter.vandermerwe@speedoh.co.za");
        payload.put("phone", "  +27821234502  ");
        payload.put("code", "  DRV0002  ");
        payload.put("countryCode", " +27 ");
        payload.put("language", " af ");
        payload.put("commission", new BigDecimal("12.50"));
        payload.put("isActive", false);

        performAuthenticated(put("/api/drivers/3")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Pieter van der Merwe"))
                .andExpect(jsonPath("$.email").value("pieter.vandermerwe@speedoh.co.za"))
                .andExpect(jsonPath("$.phone").value("+27821234502"))
                .andExpect(jsonPath("$.code").value("DRV0002"))
                .andExpect(jsonPath("$.countryCode").value("+27"))
                .andExpect(jsonPath("$.language").value("af"))
                .andExpect(jsonPath("$.commission").value(12.5))
                .andExpect(jsonPath("$.isActive").value(false))
                .andExpect(jsonPath("$.isOnline").value(false));

        var after = jdbcTemplate.queryForMap(
                "SELECT password, updated_at FROM users WHERE id = 3"
        );
        assertThat(after.get("password")).isEqualTo(before.get("password"));
        assertThat((Timestamp) after.get("updated_at")).isAfter((Timestamp) before.get("updated_at"));

        var roleRows = jdbcTemplate.queryForList(
                "SELECT role_id, model_type FROM model_has_roles WHERE model_id = ?",
                3L
        );
        assertThat(roleRows).hasSize(1);
        assertThat(((Number) roleRows.get(0).get("role_id")).longValue()).isEqualTo(2L);
        assertThat(roleRows.get(0).get("model_type")).isEqualTo(USER_MODEL_TYPE);
    }

    @Test
    void updateDriverDuplicateEmail() throws Exception {
        var payload = updatePayload("Thabo Mokoena", "naledi.khumalo@example.co.za", "+27821234501", null);
        assertConflict(payload, "Email already exists: naledi.khumalo@example.co.za");
    }

    @Test
    void updateDriverDuplicatePhone() throws Exception {
        var payload = updatePayload("Thabo Mokoena", "thabo.mokoena@speedoh.co.za", "+27821234502", null);
        assertConflict(payload, "Phone already exists: +27821234502");
    }

    @Test
    void updateDriverDuplicateCode() throws Exception {
        var payload = updatePayload("Thabo Mokoena", "thabo.mokoena@speedoh.co.za", "+27821234501", "DRV0002");
        assertConflict(payload, "Code already exists: DRV0002");
    }

    @ParameterizedTest
    @MethodSource("missingOrNonDriverIds")
    void updateDriverNotFound(long id) throws Exception {
        var payload = updatePayload("Valid Name", "valid.update@speedoh.co.za", "+27820003301", null);
        performAuthenticated(put("/api/drivers/{id}", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.detail").value("Driver not found: " + id));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidUpdatePayloads")
    void updateDriverValidation(String scenario, String payload) throws Exception {
        performAuthenticated(put("/api/drivers/2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.detail").value("Validation failed"));
    }

    @Test
    void updateDriverMalformedJson() throws Exception {
        performAuthenticated(put("/api/drivers/2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not valid json"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.detail").value("Malformed or invalid request"));
    }

    private void assertConflict(Map<String, Object> payload, String expectedDetail) throws Exception {
        performAuthenticated(put("/api/drivers/2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.detail").value(expectedDetail));
    }

    private ResultActions performAuthenticated(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, authorizationHeader));
    }

    private Map<String, Object> createPayload(String name, String email, String phone) {
        var payload = new HashMap<String, Object>();
        payload.put("name", name);
        payload.put("email", email);
        payload.put("phone", phone);
        payload.put("password", "Speedoh@123");
        return payload;
    }

    private Map<String, Object> updatePayload(String name, String email, String phone, String code) {
        var payload = new HashMap<String, Object>();
        payload.put("name", name);
        payload.put("email", email);
        payload.put("phone", phone);
        if (Objects.nonNull(code)) {
            payload.put("code", code);
        }
        return payload;
    }

    private static Stream<Arguments> nonDriverOrMissingIds() {
        return Stream.of(
                Arguments.of(1L),
                Arguments.of(5L),
                Arguments.of(6L),
                Arguments.of(9999L)
        );
    }

    private static Stream<Arguments> missingOrNonDriverIds() {
        return Stream.of(
                Arguments.of(1L),
                Arguments.of(5L),
                Arguments.of(9999L)
        );
    }

    private static Stream<Arguments> invalidCreatePayloads() {
        return Stream.of(
                Arguments.of("missing name",
                        "{\"email\":\"valid1@example.co.za\",\"phone\":\"+27820001111\","
                                + "\"password\":\"Speedoh@123\"}"),
                Arguments.of("invalid email",
                        "{\"name\":\"Test User\",\"email\":\"not-an-email\",\"phone\":\"+27820001112\","
                                + "\"password\":\"Speedoh@123\"}"),
                Arguments.of("blank phone",
                        "{\"name\":\"Test User\",\"email\":\"valid2@example.co.za\",\"phone\":\"   \","
                                + "\"password\":\"Speedoh@123\"}"),
                Arguments.of("short password",
                        "{\"name\":\"Test User\",\"email\":\"valid3@example.co.za\",\"phone\":\"+27820001113\","
                                + "\"password\":\"short\"}"),
                Arguments.of("negative commission",
                        "{\"name\":\"Test User\",\"email\":\"valid4@example.co.za\",\"phone\":\"+27820001114\","
                                + "\"password\":\"Speedoh@123\",\"commission\":-1.00}")
        );
    }

    private static Stream<Arguments> invalidUpdatePayloads() {
        return Stream.of(
                Arguments.of("invalid email",
                        "{\"name\":\"Thabo Mokoena\",\"email\":\"not-an-email\",\"phone\":\"+27821234501\"}"),
                Arguments.of("negative commission",
                        "{\"name\":\"Thabo Mokoena\",\"email\":\"thabo.mokoena@speedoh.co.za\","
                                + "\"phone\":\"+27821234501\",\"commission\":-0.01}"),
                Arguments.of("missing name",
                        "{\"email\":\"thabo.mokoena@speedoh.co.za\",\"phone\":\"+27821234501\"}"),
                Arguments.of("blank phone",
                        "{\"name\":\"Thabo Mokoena\",\"email\":\"thabo.mokoena@speedoh.co.za\",\"phone\":\"  \"}")
        );
    }
}
