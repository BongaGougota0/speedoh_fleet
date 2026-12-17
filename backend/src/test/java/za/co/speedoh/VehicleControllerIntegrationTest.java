package za.co.speedoh;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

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
class VehicleControllerIntegrationTest extends AbstractIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    private final MockMvc mockMvc;
    private final ObjectMapper objectMapper;
    private final JdbcTemplate jdbcTemplate;
    private String authorizationHeader;

    @Autowired
    VehicleControllerIntegrationTest(MockMvc mockMvc,
                                     ObjectMapper objectMapper,
                                     JdbcTemplate jdbcTemplate) {
        this.mockMvc = mockMvc;
        this.objectMapper = objectMapper;
        this.jdbcTemplate = jdbcTemplate;
    }

    @BeforeEach
    void authenticate() throws Exception {
        authorizationHeader = AuthTestSupport.bearer(AuthTestSupport.loginAsAdmin(mockMvc, objectMapper));
    }

    @Test
    void listVehiclesRequiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/vehicles"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(jsonPath("$.title").value("Unauthorized"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.detail").value("Authentication required"));
    }

    @Test
    void createVehicleRequiresAuthentication() throws Exception {
        var payload = vehiclePayload("CA 999-777", 1L, 2L);
        mockMvc.perform(post("/api/vehicles")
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
    void listVehicles() throws Exception {
        performAuthenticated(get("/api/vehicles"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.length()").value(5))
                .andExpect(jsonPath("$[0].id").value(1))
                .andExpect(jsonPath("$[1].id").value(2))
                .andExpect(jsonPath("$[2].id").value(3))
                .andExpect(jsonPath("$[3].id").value(4))
                .andExpect(jsonPath("$[4].id").value(5))
                .andExpect(jsonPath("$[0].regNo").value("CA 123-456"))
                .andExpect(jsonPath("$[0].color").value("White"))
                .andExpect(jsonPath("$[0].isActive").value(true))
                .andExpect(jsonPath("$[0].verified").value(true))
                .andExpect(jsonPath("$[0].carModelId").value(1))
                .andExpect(jsonPath("$[0].carModelName").value("Hilux"))
                .andExpect(jsonPath("$[0].carMakeId").value(1))
                .andExpect(jsonPath("$[0].carMakeName").value("Toyota"))
                .andExpect(jsonPath("$[0].driverId").value(2))
                .andExpect(jsonPath("$[0].driverName").value("Thabo Mokoena"))
                .andExpect(jsonPath("$[0].packageTypeId").value(4))
                .andExpect(jsonPath("$[0].packageTypeName").value("Furniture"))
                .andExpect(jsonPath("$[0].createdAt").exists())
                .andExpect(jsonPath("$[0].updatedAt").exists())
                .andExpect(jsonPath("$[0].vehicleName").doesNotExist())
                .andExpect(jsonPath("$[0].vehicleType").doesNotExist())
                .andExpect(jsonPath("$[0].vehicleNumber").doesNotExist())
                .andExpect(jsonPath("$[0].vehicleImage").doesNotExist())
                .andExpect(jsonPath("$[0].vehicleImageUrl").doesNotExist())
                .andExpect(jsonPath("$[4].regNo").value("ND 123-456"))
                .andExpect(jsonPath("$[4].color").value("Red"))
                .andExpect(jsonPath("$[4].isActive").value(true))
                .andExpect(jsonPath("$[4].verified").value(false))
                .andExpect(jsonPath("$[4].carModelId").value(22))
                .andExpect(jsonPath("$[4].carModelName").value("D-Max"))
                .andExpect(jsonPath("$[4].carMakeId").value(4))
                .andExpect(jsonPath("$[4].carMakeName").value("Isuzu"))
                .andExpect(jsonPath("$[4].driverId").value(3))
                .andExpect(jsonPath("$[4].driverName").value("Pieter van der Merwe"))
                .andExpect(jsonPath("$[4].packageTypeId").value(nullValue()))
                .andExpect(jsonPath("$[4].packageTypeName").value(nullValue()));
    }

    @Test
    void getVehicle() throws Exception {
        performAuthenticated(get("/api/vehicles/1"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.regNo").value("CA 123-456"))
                .andExpect(jsonPath("$.color").value("White"))
                .andExpect(jsonPath("$.isActive").value(true))
                .andExpect(jsonPath("$.verified").value(true))
                .andExpect(jsonPath("$.carModelId").value(1))
                .andExpect(jsonPath("$.carModelName").value("Hilux"))
                .andExpect(jsonPath("$.carMakeId").value(1))
                .andExpect(jsonPath("$.carMakeName").value("Toyota"))
                .andExpect(jsonPath("$.driverId").value(2))
                .andExpect(jsonPath("$.driverName").value("Thabo Mokoena"))
                .andExpect(jsonPath("$.packageTypeId").value(4))
                .andExpect(jsonPath("$.packageTypeName").value("Furniture"));
    }

    @Test
    void getVehicleNotFound() throws Exception {
        performAuthenticated(get("/api/vehicles/9999"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("Vehicle not found: 9999"));
    }

    @Test
    void legacyLookupByRegistrationRejected() throws Exception {
        performAuthenticated(get("/api/vehicles/all"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.detail").value("Malformed or invalid request"));

        performAuthenticated(get("/api/vehicles/{regNo}", "CA 123-456"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.detail").value("Malformed or invalid request"));
    }

    @Test
    void createVehicle() throws Exception {
        var defaultsPayload = vehiclePayload(" ca 999-888 ", 1L, 2L);
        var result = performAuthenticated(post("/api/vehicles")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(defaultsPayload)))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.regNo").value("CA 999-888"))
                .andExpect(jsonPath("$.color").value("Black"))
                .andExpect(jsonPath("$.isActive").value(true))
                .andExpect(jsonPath("$.verified").value(false))
                .andExpect(jsonPath("$.carModelId").value(1))
                .andExpect(jsonPath("$.carModelName").value("Hilux"))
                .andExpect(jsonPath("$.carMakeId").value(1))
                .andExpect(jsonPath("$.carMakeName").value("Toyota"))
                .andExpect(jsonPath("$.driverId").value(2))
                .andExpect(jsonPath("$.driverName").value("Thabo Mokoena"))
                .andExpect(jsonPath("$.packageTypeId").value(nullValue()))
                .andExpect(jsonPath("$.packageTypeName").value(nullValue()))
                .andExpect(jsonPath("$.createdAt").exists())
                .andExpect(jsonPath("$.updatedAt").exists())
                .andReturn();

        var id = objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asLong();
        assertThat(id).isGreaterThan(5L);
        var stored = jdbcTemplate.queryForMap(
                "SELECT reg_no, color, is_active, verified, package_type_id FROM vehicles WHERE id = ?",
                id
        );
        assertThat(stored.get("reg_no")).isEqualTo("CA 999-888");
        assertThat(stored.get("color")).isEqualTo("Black");
        assertThat(stored.get("is_active")).isEqualTo(true);
        assertThat(stored.get("verified")).isEqualTo(false);
        assertThat(stored.get("package_type_id")).isNull();

        var explicitPayload = vehiclePayload(" gp 222-333 ", 10L, 3L);
        explicitPayload.put("color", "Blue");
        explicitPayload.put("packageTypeId", 2L);
        explicitPayload.put("isActive", false);
        explicitPayload.put("verified", true);

        performAuthenticated(post("/api/vehicles")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(explicitPayload)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.regNo").value("GP 222-333"))
                .andExpect(jsonPath("$.color").value("Blue"))
                .andExpect(jsonPath("$.isActive").value(false))
                .andExpect(jsonPath("$.verified").value(true))
                .andExpect(jsonPath("$.carModelId").value(10))
                .andExpect(jsonPath("$.carModelName").value("Polo Vivo"))
                .andExpect(jsonPath("$.carMakeId").value(2))
                .andExpect(jsonPath("$.carMakeName").value("Volkswagen"))
                .andExpect(jsonPath("$.driverId").value(3))
                .andExpect(jsonPath("$.driverName").value("Pieter van der Merwe"))
                .andExpect(jsonPath("$.packageTypeId").value(2))
                .andExpect(jsonPath("$.packageTypeName").value("Parcel"));

        performAuthenticated(get("/api/vehicles"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(7));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidCreateVehiclePayloads")
    void createVehicleValidation(String scenario, Map<String, Object> payload) throws Exception {
        performAuthenticated(post("/api/vehicles")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Validation failed"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("referenceNotFoundCases")
    void createVehicleReferenceNotFound(String scenario,
                                        Map<String, Object> payload,
                                        String expectedDetail) throws Exception {
        performAuthenticated(post("/api/vehicles")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value(expectedDetail));
    }

    @ParameterizedTest
    @ValueSource(strings = {"CA 123-456", " ca 123-456 "})
    void createVehicleDuplicateRegNo(String regNo) throws Exception {
        var payload = vehiclePayload(regNo, 1L, 2L);
        performAuthenticated(post("/api/vehicles")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.detail").value("Vehicle registration number already exists: CA 123-456"));
    }

    @Test
    void updateVehicleExplicitFullReplacement() throws Exception {
        var payload = vehiclePayload(" ca 123-456 ", 10L, 3L);
        payload.put("color", "Green");
        payload.put("packageTypeId", 2L);
        payload.put("isActive", false);
        payload.put("verified", true);

        performAuthenticated(put("/api/vehicles/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.regNo").value("CA 123-456"))
                .andExpect(jsonPath("$.color").value("Green"))
                .andExpect(jsonPath("$.isActive").value(false))
                .andExpect(jsonPath("$.verified").value(true))
                .andExpect(jsonPath("$.carModelId").value(10))
                .andExpect(jsonPath("$.carModelName").value("Polo Vivo"))
                .andExpect(jsonPath("$.carMakeId").value(2))
                .andExpect(jsonPath("$.carMakeName").value("Volkswagen"))
                .andExpect(jsonPath("$.driverId").value(3))
                .andExpect(jsonPath("$.driverName").value("Pieter van der Merwe"))
                .andExpect(jsonPath("$.packageTypeId").value(2))
                .andExpect(jsonPath("$.packageTypeName").value("Parcel"));

        var stored = jdbcTemplate.queryForMap(
                "SELECT reg_no, color, is_active, verified, car_model_id, driver_id, package_type_id "
                        + "FROM vehicles WHERE id = 1"
        );
        assertThat(stored.get("reg_no")).isEqualTo("CA 123-456");
        assertThat(stored.get("color")).isEqualTo("Green");
        assertThat(stored.get("is_active")).isEqualTo(false);
        assertThat(stored.get("verified")).isEqualTo(true);
        assertThat(((Number) stored.get("car_model_id")).longValue()).isEqualTo(10L);
        assertThat(((Number) stored.get("driver_id")).longValue()).isEqualTo(3L);
        assertThat(((Number) stored.get("package_type_id")).longValue()).isEqualTo(2L);
    }

    @Test
    void updateVehicleDefaultsAndClearsPackageType() throws Exception {
        var payload = vehiclePayload("GP 111-222", 16L, 4L);
        payload.put("color", "   ");

        performAuthenticated(put("/api/vehicles/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.regNo").value("GP 111-222"))
                .andExpect(jsonPath("$.color").value("Black"))
                .andExpect(jsonPath("$.isActive").value(true))
                .andExpect(jsonPath("$.verified").value(false))
                .andExpect(jsonPath("$.carModelId").value(16))
                .andExpect(jsonPath("$.carModelName").value("Ranger"))
                .andExpect(jsonPath("$.carMakeId").value(3))
                .andExpect(jsonPath("$.carMakeName").value("Ford"))
                .andExpect(jsonPath("$.driverId").value(4))
                .andExpect(jsonPath("$.driverName").value("Lerato Dlamini"))
                .andExpect(jsonPath("$.packageTypeId").value(nullValue()))
                .andExpect(jsonPath("$.packageTypeName").value(nullValue()));

        var stored = jdbcTemplate.queryForMap(
                "SELECT reg_no, color, package_type_id FROM vehicles WHERE id = 1"
        );
        assertThat(stored.get("reg_no")).isEqualTo("GP 111-222");
        assertThat(stored.get("color")).isEqualTo("Black");
        assertThat(stored.get("package_type_id")).isNull();
    }

    @Test
    void updateVehicleDuplicateRegNo() throws Exception {
        var payload = vehiclePayload("CY 456-789", 1L, 2L);
        performAuthenticated(put("/api/vehicles/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.detail").value("Vehicle registration number already exists: CY 456-789"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("updateNotFoundCases")
    void updateVehicleNotFoundCases(String scenario,
                                    long id,
                                    Map<String, Object> payload,
                                    String expectedDetail) throws Exception {
        performAuthenticated(put("/api/vehicles/{id}", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value(expectedDetail));
    }

    @Test
    void updateVehicleValidation() throws Exception {
        var payload = new HashMap<String, Object>();
        payload.put("carModelId", 1L);
        payload.put("driverId", 2L);
        performAuthenticated(put("/api/vehicles/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.detail").value("Validation failed"));
    }

    @Test
    void updateVehicleMalformedJson() throws Exception {
        performAuthenticated(put("/api/vehicles/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not valid json"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.detail").value("Malformed or invalid request"));
    }

    @Test
    void errorResponses() throws Exception {
        var typeMismatch = performAuthenticated(get("/api/vehicles/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Malformed or invalid request"))
                .andReturn();
        assertNoInternalDetails(typeMismatch.getResponse().getContentAsString());

        var malformedJson = performAuthenticated(post("/api/vehicles")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not valid json"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.detail").value("Malformed or invalid request"))
                .andReturn();
        assertNoInternalDetails(malformedJson.getResponse().getContentAsString());

        var emptyBody = performAuthenticated(post("/api/vehicles")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(""))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.detail").value("Malformed or invalid request"))
                .andReturn();
        assertNoInternalDetails(emptyBody.getResponse().getContentAsString());
    }

    private ResultActions performAuthenticated(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, authorizationHeader));
    }

    private void assertNoInternalDetails(String body) {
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

    private static Map<String, Object> vehiclePayload(String regNo, Long carModelId, Long driverId) {
        var payload = new HashMap<String, Object>();
        if (Objects.nonNull(regNo)) {
            payload.put("regNo", regNo);
        }
        if (Objects.nonNull(carModelId)) {
            payload.put("carModelId", carModelId);
        }
        if (Objects.nonNull(driverId)) {
            payload.put("driverId", driverId);
        }
        return payload;
    }

    private static Stream<Arguments> invalidCreateVehiclePayloads() {
        var missingRegNo = vehiclePayload(null, 1L, 2L);
        var tooLongRegNo = vehiclePayload("A".repeat(192), 1L, 2L);
        var missingCarModel = vehiclePayload("GP 000-001", null, 2L);
        var missingDriver = vehiclePayload("GP 000-002", 1L, null);
        var blankRegNo = vehiclePayload("   ", 1L, 2L);
        return Stream.of(
                Arguments.of("missing regNo", missingRegNo),
                Arguments.of("regNo too long", tooLongRegNo),
                Arguments.of("missing carModelId", missingCarModel),
                Arguments.of("missing driverId", missingDriver),
                Arguments.of("blank regNo", blankRegNo)
        );
    }

    private static Stream<Arguments> referenceNotFoundCases() {
        var missingCarModel = vehiclePayload("GP 000-101", 9999L, 2L);
        var missingDriver = vehiclePayload("GP 000-102", 1L, 9999L);
        var adminDriver = vehiclePayload("GP 000-103", 1L, 1L);
        var customerDriver = vehiclePayload("GP 000-104", 1L, 5L);
        var missingPackageType = vehiclePayload("GP 000-105", 1L, 2L);
        missingPackageType.put("packageTypeId", 9999L);
        return Stream.of(
                Arguments.of("missing car model", missingCarModel, "Car model not found: 9999"),
                Arguments.of("missing driver", missingDriver, "Driver not found: 9999"),
                Arguments.of("admin is not a driver", adminDriver, "Driver not found: 1"),
                Arguments.of("customer is not a driver", customerDriver, "Driver not found: 5"),
                Arguments.of("missing package type", missingPackageType, "Package type not found: 9999")
        );
    }

    private static Stream<Arguments> updateNotFoundCases() {
        var valid = vehiclePayload("GP 000-201", 1L, 2L);
        var missingCarModel = vehiclePayload("GP 000-202", 9999L, 2L);
        var missingDriver = vehiclePayload("GP 000-203", 1L, 9999L);
        var adminDriver = vehiclePayload("GP 000-204", 1L, 1L);
        var missingPackageType = vehiclePayload("GP 000-205", 1L, 2L);
        missingPackageType.put("packageTypeId", 9999L);
        return Stream.of(
                Arguments.of("missing vehicle", 9999L, valid, "Vehicle not found: 9999"),
                Arguments.of("missing car model", 1L, missingCarModel, "Car model not found: 9999"),
                Arguments.of("missing driver", 1L, missingDriver, "Driver not found: 9999"),
                Arguments.of("admin is not a driver", 1L, adminDriver, "Driver not found: 1"),
                Arguments.of("missing package type", 1L, missingPackageType, "Package type not found: 9999")
        );
    }
}
