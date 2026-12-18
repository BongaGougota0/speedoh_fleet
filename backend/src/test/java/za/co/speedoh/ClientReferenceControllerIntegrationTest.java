package za.co.speedoh;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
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
import za.co.speedoh.entity.DeliveryZone;
import za.co.speedoh.repository.DeliveryZoneRepository;
import za.co.speedoh.repository.PackageTypeRepository;

import java.time.LocalDateTime;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@AutoConfigureMockMvc
@Transactional
class ClientReferenceControllerIntegrationTest extends AbstractIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    private final MockMvc mockMvc;
    private final ObjectMapper objectMapper;
    private final PackageTypeRepository packageTypeRepository;
    private final DeliveryZoneRepository deliveryZoneRepository;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    ClientReferenceControllerIntegrationTest(MockMvc mockMvc,
                                             ObjectMapper objectMapper,
                                             PackageTypeRepository packageTypeRepository,
                                             DeliveryZoneRepository deliveryZoneRepository,
                                             JdbcTemplate jdbcTemplate) {
        this.mockMvc = mockMvc;
        this.objectMapper = objectMapper;
        this.packageTypeRepository = packageTypeRepository;
        this.deliveryZoneRepository = deliveryZoneRepository;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Test
    void listPackageTypesAsCustomerReturnsActiveOrdered() throws Exception {
        var token = AuthTestSupport.loginAsCustomer(mockMvc, objectMapper);
        var result = mockMvc.perform(get("/api/client/package-types")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(token)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn();
        var packageTypes = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(packageTypes.isArray()).isTrue();
        assertThat(packageTypes.size()).isEqualTo(5);
        var nodes = StreamSupport.stream(packageTypes.spliterator(), false)
                .toList();
        assertThat(nodes.stream()
                .map(node -> node.get("name").asText())
                .toList())
                .containsExactly(
                        "Documents / Envelope",
                        "Parcel",
                        "Small Appliances",
                        "Furniture",
                        "Bulk Cargo"
                );
        assertThat(nodes)
                .allSatisfy(node -> {
                    assertThat(node.size()).isEqualTo(2);
                    assertThat(node.has("id")).isTrue();
                    assertThat(node.has("name")).isTrue();
                });
    }

    @Test
    void listPackageTypesFiltersInactiveDeletedAndOrdersByInOrder() throws Exception {
        var token = AuthTestSupport.loginAsCustomer(mockMvc, objectMapper);
        var parcel = packageTypeRepository.findById(2L).orElseThrow();
        var smallAppliances = packageTypeRepository.findById(3L).orElseThrow();
        var furniture = packageTypeRepository.findById(4L).orElseThrow();
        var bulkCargo = packageTypeRepository.findById(5L).orElseThrow();
        parcel.setInOrder(0);
        smallAppliances.setInOrder(0);
        furniture.setDeletedAt(LocalDateTime.now());
        bulkCargo.setActive(false);
        packageTypeRepository.saveAndFlush(parcel);
        packageTypeRepository.saveAndFlush(smallAppliances);
        packageTypeRepository.saveAndFlush(furniture);
        packageTypeRepository.saveAndFlush(bulkCargo);

        var result = mockMvc.perform(get("/api/client/package-types")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(token)))
                .andExpect(status().isOk())
                .andReturn();
        var names = StreamSupport.stream(
                        objectMapper.readTree(result.getResponse().getContentAsString())
                                .spliterator(),
                        false
                )
                .map(node -> node.get("name").asText())
                .toList();
        assertThat(names).containsExactly(
                "Parcel",
                "Small Appliances",
                "Documents / Envelope"
        );
    }

    @Test
    void listDeliveryZonesAsCustomerReturnsActiveOrderedByNameAndId() throws Exception {
        var extraZone = new DeliveryZone();
        extraZone.setName("Cape Town Metro");
        extraZone.setActive(true);
        deliveryZoneRepository.saveAndFlush(extraZone);

        var token = AuthTestSupport.loginAsCustomer(mockMvc, objectMapper);
        var result = mockMvc.perform(get("/api/client/delivery-zones")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(token)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn();
        var zones = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(zones.isArray()).isTrue();
        var nodes = StreamSupport.stream(zones.spliterator(), false)
                .toList();
        assertThat(nodes).hasSize(6);
        var expectedIds = jdbcTemplate.queryForList(
                "SELECT id FROM delivery_zones WHERE is_active = true ORDER BY name ASC, id ASC",
                Long.class
        );
        var expectedNames = jdbcTemplate.queryForList(
                "SELECT name FROM delivery_zones WHERE is_active = true ORDER BY name ASC, id ASC",
                String.class
        );
        assertThat(nodes.stream()
                .map(node -> node.get("id").asLong())
                .toList())
                .containsExactlyElementsOf(expectedIds);
        assertThat(nodes.stream()
                .map(node -> node.get("name").asText())
                .toList())
                .containsExactlyElementsOf(expectedNames);
        assertThat(nodes)
                .allSatisfy(node -> {
                    assertThat(node.size()).isEqualTo(2);
                    assertThat(node.has("id")).isTrue();
                    assertThat(node.has("name")).isTrue();
                });
        var capeTownNodes = nodes.stream()
                .filter(node -> "Cape Town Metro".equals(node.get("name").asText()))
                .map(node -> node.get("id").asLong())
                .toList();
        assertThat(capeTownNodes).isSorted();
        assertThat(capeTownNodes).hasSize(2);
    }

    @Test
    void listDeliveryZonesFiltersInactiveZones() throws Exception {
        var zoneOne = deliveryZoneRepository.findById(1L).orElseThrow();
        zoneOne.setActive(false);
        deliveryZoneRepository.saveAndFlush(zoneOne);

        var token = AuthTestSupport.loginAsCustomer(mockMvc, objectMapper);
        var result = mockMvc.perform(get("/api/client/delivery-zones")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(token)))
                .andExpect(status().isOk())
                .andReturn();
        var nodes = StreamSupport.stream(
                        objectMapper.readTree(result.getResponse().getContentAsString())
                                .spliterator(),
                        false
                )
                .toList();
        assertThat(nodes).hasSize(4);
        assertThat(nodes.stream()
                .map(node -> node.get("name").asText())
                .toList())
                .doesNotContain("Johannesburg Metro");
    }

    @Test
    void clientReferenceEndpointsRequireCustomerRole() throws Exception {
        var driverToken = AuthTestSupport.loginAsDriver(mockMvc, objectMapper);
        var adminToken = AuthTestSupport.loginAsAdmin(mockMvc, objectMapper);
        for (var path : new String[]{"/api/client/package-types", "/api/client/delivery-zones"}) {
            for (var token : new String[]{driverToken, adminToken}) {
                mockMvc.perform(get(path)
                                .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(token)))
                        .andExpect(status().isForbidden())
                        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                        .andExpect(jsonPath("$.title").value("Forbidden"))
                        .andExpect(jsonPath("$.status").value(403))
                        .andExpect(jsonPath("$.detail").value("Access denied"));
            }
            mockMvc.perform(get(path))
                    .andExpect(status().isUnauthorized())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                    .andExpect(jsonPath("$.title").value("Unauthorized"))
                    .andExpect(jsonPath("$.status").value(401))
                    .andExpect(jsonPath("$.detail").value("Authentication required"));
        }
    }
}
