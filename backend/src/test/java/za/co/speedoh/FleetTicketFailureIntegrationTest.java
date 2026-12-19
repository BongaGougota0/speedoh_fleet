package za.co.speedoh;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import za.co.speedoh.exceptions.FleetStorageException;
import za.co.speedoh.service.FleetTicketService;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@AutoConfigureMockMvc
class FleetTicketFailureIntegrationTest extends AbstractIntegrationTest {

    private static final int REDIS_PORT = 6379;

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
    private FleetTicketService fleetTicketService;

    private final MockMvc mockMvc;
    private final ObjectMapper objectMapper;

    @Autowired
    FleetTicketFailureIntegrationTest(MockMvc mockMvc,
                                      ObjectMapper objectMapper) {
        this.mockMvc = mockMvc;
        this.objectMapper = objectMapper;
    }

    @Test
    void adminTicketRequestMapsRedisFailureToGeneric500ProblemDetail() throws Exception {
        var token = AuthTestSupport.loginAsAdmin(mockMvc, objectMapper);
        when(fleetTicketService.issueTicket("1"))
                .thenThrow(new FleetStorageException("redis down"));

        var result = mockMvc.perform(post("/api/fleet/tickets")
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(token)))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Internal Server Error"))
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.detail").value("An unexpected error occurred"))
                .andReturn();

        assertNoInternals(result.getResponse()
                .getContentAsString());
        verify(fleetTicketService).issueTicket("1");
    }

    @Test
    void ticketEndpointRoleChecksRemainEnforced() throws Exception {
        mockMvc.perform(post("/api/fleet/tickets"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(jsonPath("$.title").value("Unauthorized"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.detail").value("Authentication required"));

        var driverToken = AuthTestSupport.loginAsDriver(mockMvc, objectMapper);
        var customerToken = AuthTestSupport.loginAsCustomer(mockMvc, objectMapper);
        for (var token : List.of(driverToken, customerToken)) {
            mockMvc.perform(post("/api/fleet/tickets")
                            .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(token)))
                    .andExpect(status().isForbidden())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.title").value("Forbidden"))
                    .andExpect(jsonPath("$.status").value(403))
                    .andExpect(jsonPath("$.detail").value("Access denied"));
        }
        verifyNoInteractions(fleetTicketService);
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
