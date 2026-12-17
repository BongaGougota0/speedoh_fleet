package za.co.speedoh;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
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
class ReferenceDataControllerIntegrationTest extends AbstractIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    private final MockMvc mockMvc;
    private final ObjectMapper objectMapper;
    private final PackageTypeRepository packageTypeRepository;
    private String authorization;

    @Autowired
    ReferenceDataControllerIntegrationTest(MockMvc mockMvc,
                                           ObjectMapper objectMapper,
                                           PackageTypeRepository packageTypeRepository) {
        this.mockMvc = mockMvc;
        this.objectMapper = objectMapper;
        this.packageTypeRepository = packageTypeRepository;
    }

    @BeforeEach
    void authenticate() throws Exception {
        authorization = AuthTestSupport.bearer(AuthTestSupport.loginAsAdmin(mockMvc, objectMapper));
    }

    @Test
    void listCarMakesReturnsSortedMakesWithSortedModels() throws Exception {
        var result = mockMvc.perform(get("/api/car-makes")
                        .header(HttpHeaders.AUTHORIZATION, authorization))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn();
        var makes = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(makes.isArray()).isTrue();
        assertThat(makes.size()).isEqualTo(25);
        var makeNodes = StreamSupport.stream(makes.spliterator(), false)
                .toList();
        var makeNames = makeNodes.stream()
                .map(node -> node.get("name").asText())
                .toList();
        assertThat(makeNames)
                .hasSize(25)
                .isSorted();
        assertThat(makeNames.get(0)).isEqualTo("Audi");
        assertThat(makeNames.get(makeNames.size() - 1)).isEqualTo("Volkswagen");
        var totalModels = makeNodes.stream()
                .mapToInt(node -> node.get("models").size())
                .sum();
        assertThat(totalModels).isEqualTo(148);
        assertThat(makeNodes)
                .allSatisfy(make -> {
                    assertThat(make.size()).isEqualTo(3);
                    assertThat(make.has("id")).isTrue();
                    assertThat(make.has("name")).isTrue();
                    assertThat(make.get("models").isArray()).isTrue();
                });
        var modelNodes = makeNodes.stream()
                .flatMap(make -> StreamSupport.stream(make.get("models").spliterator(), false))
                .toList();
        assertThat(modelNodes)
                .allSatisfy(model -> {
                    assertThat(model.size()).isEqualTo(2);
                    assertThat(model.has("id")).isTrue();
                    assertThat(model.has("name")).isTrue();
                });
        var toyota = makeNodes.stream()
                .filter(make -> "Toyota".equals(make.get("name").asText()))
                .findFirst()
                .orElseThrow();
        var toyotaModels = StreamSupport.stream(toyota.get("models").spliterator(), false)
                .map(model -> model.get("name").asText())
                .toList();
        assertThat(toyotaModels).containsExactly(
                "Corolla",
                "Corolla Cross",
                "Fortuner",
                "Hilux",
                "Land Cruiser 79",
                "Quantum",
                "Starlet",
                "Urban Cruiser"
        );
    }

    @Test
    void listPackageTypesReturnsActiveOrdered() throws Exception {
        var result = mockMvc.perform(get("/api/package-types")
                        .header(HttpHeaders.AUTHORIZATION, authorization))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn();
        var packageTypes = objectMapper.readTree(result.getResponse().getContentAsString());
        var nodes = StreamSupport.stream(packageTypes.spliterator(), false)
                .toList();
        assertThat(nodes).hasSize(5);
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

        var result = mockMvc.perform(get("/api/package-types")
                        .header(HttpHeaders.AUTHORIZATION, authorization))
                .andExpect(status().isOk())
                .andReturn();
        var packageTypes = objectMapper.readTree(result.getResponse().getContentAsString());
        var names = StreamSupport.stream(packageTypes.spliterator(), false)
                .map((JsonNode node) -> node.get("name").asText())
                .toList();
        assertThat(names).containsExactly(
                "Parcel",
                "Small Appliances",
                "Documents / Envelope"
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/car-makes", "/api/package-types"})
    void referenceEndpointsRequireAuthentication(String path) throws Exception {
        mockMvc.perform(get(path))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(jsonPath("$.title").value("Unauthorized"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.detail").value("Authentication required"));
    }
}
