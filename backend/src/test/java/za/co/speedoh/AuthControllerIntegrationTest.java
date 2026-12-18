package za.co.speedoh;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import za.co.speedoh.repository.UserRepository;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@AutoConfigureMockMvc
@Transactional
class AuthControllerIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN_EMAIL = "admin@speedoh.co.za";
    private static final String ADMIN_PASSWORD = "Speedoh@123";

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    private final MockMvc mockMvc;
    private final ObjectMapper objectMapper;
    private final UserRepository userRepository;
    private final JwtEncoder jwtEncoder;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    AuthControllerIntegrationTest(MockMvc mockMvc,
                                  ObjectMapper objectMapper,
                                  UserRepository userRepository,
                                  JwtEncoder jwtEncoder,
                                  JdbcTemplate jdbcTemplate) {
        this.mockMvc = mockMvc;
        this.objectMapper = objectMapper;
        this.userRepository = userRepository;
        this.jwtEncoder = jwtEncoder;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Test
    void loginSuccessIssuesRs256AdminToken() throws Exception {
        var before = Instant.now();
        var result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(ADMIN_EMAIL, ADMIN_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn();
        var after = Instant.now();
        var body = result.getResponse().getContentAsString();
        var response = objectMapper.readTree(body);
        var token = response.get("token").asText();
        assertThat(token).isNotBlank();
        assertThat(response.get("tokenType").asText()).isEqualTo("Bearer");
        assertThat(response.get("expiresIn").asLong()).isEqualTo(86400L);
        var expiresAt = Instant.parse(response.get("expiresAt").asText());
        assertThat(expiresAt).isBetween(
                before.plusSeconds(86400).minusSeconds(5),
                after.plusSeconds(86400).plusSeconds(5)
        );
        var user = response.get("user");
        assertThat(user.get("id").asLong()).isEqualTo(1L);
        assertThat(user.get("name").asText()).isEqualTo("Admin Account");
        assertThat(user.get("email").asText()).isEqualTo(ADMIN_EMAIL);
        assertThat(user.get("roles").size()).isEqualTo(1);
        assertThat(user.get("roles").get(0).asText()).isEqualTo("admin");
        assertThat(user.has("password")).isFalse();
        assertThat(response.has("password")).isFalse();
        assertThat(body)
                .doesNotContain("$2a$")
                .doesNotContain(ADMIN_PASSWORD)
                .doesNotContain("password");

        var header = AuthTestSupport.decodeJwtHeader(token, objectMapper);
        assertThat(header.get("alg").asText()).isEqualTo("RS256");
        assertThat(header.get("typ").asText()).isEqualTo("JWT");

        var payload = AuthTestSupport.decodeJwtPayload(token, objectMapper);
        assertThat(payload.get("iss").asText()).isEqualTo("speedoh");
        assertThat(payload.get("sub").asText()).isEqualTo("1");
        assertThat(payload.get("email").asText()).isEqualTo(ADMIN_EMAIL);
        assertThat(payload.get("name").asText()).isEqualTo("Admin Account");
        assertThat(payload.get("roles").size()).isEqualTo(1);
        assertThat(payload.get("roles").get(0).asText()).isEqualTo("admin");
        var issuedAt = payload.get("iat").asLong();
        var tokenExpiresAt = payload.get("exp").asLong();
        assertThat(tokenExpiresAt - issuedAt).isEqualTo(86400L);
        assertThat(issuedAt).isLessThanOrEqualTo(Instant.now().getEpochSecond());
        assertThat(tokenExpiresAt).isEqualTo(expiresAt.getEpochSecond());
        assertThat(payload.has("password")).isFalse();
        assertThat(payload.has("passwordHash")).isFalse();
    }

    @Test
    void loginTrimsEmailAndMatchesCaseInsensitively() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody("  ADMIN@SPEEDOH.CO.ZA  ", ADMIN_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.email").value(ADMIN_EMAIL));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody("AdMiN@Speedoh.Co.Za", ADMIN_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.email").value(ADMIN_EMAIL));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(ADMIN_EMAIL, "  " + ADMIN_PASSWORD + "  ")))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Invalid email or password"));
    }

    @Test
    void loginWrongPasswordReturns401ProblemDetail() throws Exception {
        expectInvalidCredentials(ADMIN_EMAIL, "Wrong@123");
    }

    @Test
    void loginUnknownEmailReturns401ProblemDetail() throws Exception {
        expectInvalidCredentials("unknown@speedoh.co.za", ADMIN_PASSWORD);
    }

    @Test
    void loginInactiveAdminReturns401Uniform() throws Exception {
        var admin = userRepository.findById(1L).orElseThrow();
        admin.setActive(false);
        userRepository.saveAndFlush(admin);

        expectInvalidCredentials(ADMIN_EMAIL, ADMIN_PASSWORD);
    }

    @Test
    void loginDeletedAdminReturns401Uniform() throws Exception {
        var admin = userRepository.findById(1L).orElseThrow();
        admin.setDeletedAt(LocalDateTime.now());
        userRepository.saveAndFlush(admin);

        expectInvalidCredentials(ADMIN_EMAIL, ADMIN_PASSWORD);
    }

    @ParameterizedTest
    @ValueSource(strings = {"thabo.mokoena@speedoh.co.za", "naledi.khumalo@example.co.za"})
    void loginAllowedPortalRolesSucceed(String email) throws Exception {
        var result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(email, ADMIN_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn();
        var body = objectMapper.readTree(result.getResponse().getContentAsString());
        var token = body.get("token").asText();
        assertThat(token).isNotBlank();
        var payload = AuthTestSupport.decodeJwtPayload(token, objectMapper);
        var expectedRole = email.startsWith("thabo") ? "driver" : "customer";
        assertThat(payload.get("roles").size()).isEqualTo(1);
        assertThat(payload.get("roles").get(0).asText()).isEqualTo(expectedRole);
        assertThat(body.get("user").get("roles").get(0).asText()).isEqualTo(expectedRole);
    }

    @Test
    void loginUserWithoutAllowedRoleReturns403() throws Exception {
        jdbcTemplate.update("DELETE FROM model_has_roles WHERE model_id = 5 AND role_id = 3");

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody("naledi.khumalo@example.co.za", ADMIN_PASSWORD)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Forbidden"))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.detail").value("Account has no access"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidLoginPayloads")
    void loginValidationFailuresReturn400(String scenario, String payload) throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Validation failed"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{not valid json", ""})
    void loginMalformedJsonReturns400(String payload) throws Exception {
        var result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.detail").value("Malformed or invalid request"))
                .andReturn();
        assertNoInternals(result.getResponse().getContentAsString());
    }

    @Test
    void meReturnsAuthenticatedUserFromClaims() throws Exception {
        var token = AuthTestSupport.loginAsAdmin(mockMvc, objectMapper);
        var result = mockMvc.perform(get("/api/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(token)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.name").value("Admin Account"))
                .andExpect(jsonPath("$.email").value(ADMIN_EMAIL))
                .andExpect(jsonPath("$.roles.length()").value(1))
                .andExpect(jsonPath("$.roles[0]").value("admin"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andReturn();
        assertThat(result.getResponse().getContentAsString())
                .doesNotContain("password")
                .doesNotContain("$2a$")
                .doesNotContain(ADMIN_PASSWORD);
    }

    @Test
    void meAllowsDriverAndCustomerTokens() throws Exception {
        var driverToken = AuthTestSupport.loginAsDriver(mockMvc, objectMapper);
        mockMvc.perform(get("/api/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(driverToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(2))
                .andExpect(jsonPath("$.name").value("Thabo Mokoena"))
                .andExpect(jsonPath("$.roles[0]").value("driver"));

        var customerToken = AuthTestSupport.loginAsCustomer(mockMvc, objectMapper);
        mockMvc.perform(get("/api/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(customerToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(5))
                .andExpect(jsonPath("$.name").value("Naledi Khumalo"))
                .andExpect(jsonPath("$.roles[0]").value("customer"));
    }

    @Test
    void meDoesNotQueryDatabaseAfterTokenIssued() throws Exception {
        var token = AuthTestSupport.loginAsAdmin(mockMvc, objectMapper);
        var admin = userRepository.findById(1L).orElseThrow();
        admin.setName("Changed Admin");
        admin.setActive(false);
        admin.setDeletedAt(LocalDateTime.now());
        userRepository.saveAndFlush(admin);

        mockMvc.perform(get("/api/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.name").value("Admin Account"))
                .andExpect(jsonPath("$.email").value(ADMIN_EMAIL))
                .andExpect(jsonPath("$.roles[0]").value("admin"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/auth/me", "/api/orders", "/api/client/orders", "/api/driver/orders"})
    void missingAuthorizationHeaderReturns401ProblemDetail(String path) throws Exception {
        var result = mockMvc.perform(get(path))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(jsonPath("$.title").value("Unauthorized"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.detail").value("Authentication required"))
                .andReturn();
        assertNoInternals(result.getResponse().getContentAsString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"Basic dXNlcjpwYXNz", "Bearer", "Bearer ", "Token abc123"})
    void malformedAuthorizationHeaderReturns401ProblemDetail(String authorization) throws Exception {
        mockMvc.perform(get("/api/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, authorization))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(jsonPath("$.title").value("Unauthorized"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.detail").value("Authentication required"));
    }

    @Test
    void invalidAndTamperedTokensReturn401ProblemDetail() throws Exception {
        var validToken = AuthTestSupport.loginAsAdmin(mockMvc, objectMapper);
        var segments = validToken.split("\\.");
        var signature = segments[2];
        var replacement = signature.startsWith("A") ? "B" : "A";
        var tamperedToken = segments[0] + "." + segments[1] + "." + replacement + signature.substring(1);
        var tokens = List.of("not-a-jwt", "abc.def", "a.b.c", tamperedToken);
        for (var token : tokens) {
            var result = mockMvc.perform(get("/api/auth/me")
                            .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(token)))
                    .andExpect(status().isUnauthorized())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                    .andExpect(jsonPath("$.title").value("Unauthorized"))
                    .andExpect(jsonPath("$.status").value(401))
                    .andExpect(jsonPath("$.detail").value("Invalid or expired token"))
                    .andReturn();
            assertNoInternals(result.getResponse().getContentAsString());
        }
    }

    @Test
    void expiredTokenReturns401ProblemDetail() throws Exception {
        var now = Instant.now();
        var token = AuthTestSupport.mintToken(
                jwtEncoder,
                "speedoh",
                "1",
                ADMIN_EMAIL,
                "Admin Account",
                List.of("admin"),
                now.minus(Duration.ofHours(25)),
                now.minus(Duration.ofHours(1))
        );
        mockMvc.perform(get("/api/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(token)))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(jsonPath("$.title").value("Unauthorized"))
                .andExpect(jsonPath("$.detail").value("Invalid or expired token"));
    }

    @Test
    void wrongIssuerTokenReturns401ProblemDetail() throws Exception {
        var now = Instant.now();
        var token = AuthTestSupport.mintToken(
                jwtEncoder,
                "other",
                "1",
                ADMIN_EMAIL,
                "Admin Account",
                List.of("admin"),
                now,
                now.plus(Duration.ofHours(1))
        );
        mockMvc.perform(get("/api/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(token)))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(jsonPath("$.title").value("Unauthorized"))
                .andExpect(jsonPath("$.detail").value("Invalid or expired token"));
    }

    @Test
    void nonAdminTokenReturns403ProblemDetail() throws Exception {
        var now = Instant.now();
        var token = AuthTestSupport.mintToken(
                jwtEncoder,
                "speedoh",
                "2",
                "thabo.mokoena@speedoh.co.za",
                "Thabo Mokoena",
                List.of("driver"),
                now,
                now.plus(Duration.ofHours(1))
        );
        mockMvc.perform(get("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(token)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Forbidden"))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.detail").value("Access denied"));
    }

    @Test
    void noRolesTokenReturns403ProblemDetail() throws Exception {
        var now = Instant.now();
        var token = AuthTestSupport.mintToken(
                jwtEncoder,
                "speedoh",
                "1",
                ADMIN_EMAIL,
                "Admin Account",
                List.of(),
                now,
                now.plus(Duration.ofHours(1))
        );
        mockMvc.perform(get("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(token)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Forbidden"))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.detail").value("Access denied"));
    }

    @ParameterizedTest(name = "{0} token -> {1}")
    @MethodSource("forbiddenRoleMatrix")
    void forbiddenRoleMatrixReturns403(String role, String path) throws Exception {
        var token = switch (role) {
            case "admin" -> AuthTestSupport.loginAsAdmin(mockMvc, objectMapper);
            case "driver" -> AuthTestSupport.loginAsDriver(mockMvc, objectMapper);
            case "customer" -> AuthTestSupport.loginAsCustomer(mockMvc, objectMapper);
            default -> throw new IllegalArgumentException("Unknown role: " + role);
        };
        var result = mockMvc.perform(get(path)
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(token)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Forbidden"))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.detail").value("Access denied"))
                .andReturn();
        assertNoInternals(result.getResponse().getContentAsString());
    }

    @Test
    void corsPreflightPortalOriginAllowed() throws Exception {
        mockMvc.perform(options("/api/orders")
                        .header(HttpHeaders.ORIGIN, "http://localhost:4300")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization, Content-Type"))
                .andExpect(status().is2xxSuccessful())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:4300"))
                .andExpect(header().string(
                        HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS,
                        containsString("GET")
                ));
    }

    @Test
    void corsPreflightUploadsPortalOriginAllowed() throws Exception {
        mockMvc.perform(options("/uploads/orders/1/image.jpg")
                        .header(HttpHeaders.ORIGIN, "http://localhost:4300")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andExpect(status().is2xxSuccessful())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:4300"));
    }

    @Test
    void corsPreflightAllowedOriginPasses() throws Exception {
        mockMvc.perform(options("/api/orders")
                        .header(HttpHeaders.ORIGIN, "http://localhost:4200")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization, Content-Type"))
                .andExpect(status().is2xxSuccessful())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:4200"))
                .andExpect(header().string(
                        HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS,
                        containsString("GET")
                ))
                .andExpect(header().string(
                        HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS,
                        containsString("Authorization")
                ));
    }

    @Test
    void corsPreflightDisallowedOriginRejected() throws Exception {
        mockMvc.perform(options("/api/orders")
                        .header(HttpHeaders.ORIGIN, "http://evil.example")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
    }

    @Test
    void corsActualRequestExposesWwwAuthenticate() throws Exception {
        var token = AuthTestSupport.loginAsAdmin(mockMvc, objectMapper);
        mockMvc.perform(get("/api/orders")
                        .header(HttpHeaders.ORIGIN, "http://localhost:4200")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(token)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:4200"))
                .andExpect(header().string(
                        HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS,
                        containsString("WWW-Authenticate")
                ));
    }

    private void expectInvalidCredentials(String email, String password) throws Exception {
        var result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(email, password)))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(jsonPath("$.title").value("Unauthorized"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.detail").value("Invalid email or password"))
                .andReturn();
        assertNoInternals(result.getResponse().getContentAsString());
    }

    private String loginBody(String email, String password) throws Exception {
        return objectMapper.writeValueAsString(Map.of(
                "email", email,
                "password", password
        ));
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

    private static Stream<Arguments> forbiddenRoleMatrix() {
        return Stream.of(
                Arguments.of("admin", "/api/client/orders"),
                Arguments.of("admin", "/api/client/package-types"),
                Arguments.of("admin", "/api/driver/orders"),
                Arguments.of("driver", "/api/orders"),
                Arguments.of("driver", "/api/client/orders"),
                Arguments.of("customer", "/api/orders"),
                Arguments.of("customer", "/api/driver/orders")
        );
    }

    private static Stream<Arguments> invalidLoginPayloads() {
        return Stream.of(
                Arguments.of("missing email",
                        "{\"password\":\"Speedoh@123\"}"),
                Arguments.of("blank email",
                        "{\"email\":\"   \",\"password\":\"Speedoh@123\"}"),
                Arguments.of("invalid email",
                        "{\"email\":\"not-an-email\",\"password\":\"Speedoh@123\"}"),
                Arguments.of("blank password",
                        "{\"email\":\"admin@speedoh.co.za\",\"password\":\"   \"}"),
                Arguments.of("oversized email",
                        "{\"email\":\"" + "a".repeat(180) + "@example.com\",\"password\":\"Speedoh@123\"}"),
                Arguments.of("oversized password",
                        "{\"email\":\"admin@speedoh.co.za\",\"password\":\"" + "a".repeat(192) + "\"}")
        );
    }
}
