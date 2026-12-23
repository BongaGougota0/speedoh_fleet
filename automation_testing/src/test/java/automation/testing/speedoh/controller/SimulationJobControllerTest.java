package automation.testing.speedoh.controller;

import automation.testing.speedoh.dto.CreateSimulationJobRequest;
import automation.testing.speedoh.dto.PageResponse;
import automation.testing.speedoh.dto.SimulationJobResponse;
import automation.testing.speedoh.exceptions.DuplicateSimulationJobException;
import automation.testing.speedoh.exceptions.InvalidSimulationJobException;
import automation.testing.speedoh.exceptions.SimulationJobSchedulingException;
import automation.testing.speedoh.service.SimulationJobService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(SimulationJobController.class)
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
class SimulationJobControllerTest {

    private static final String VALID_CREATE_JSON = """
            {
              "name": "job",
              "description": "description",
              "expression": "0 0 12 * * ?",
              "clazzJndi": "SimulateDriverAdminChat",
              "status": "Completed",
              "unknownField": "ignored"
            }
            """;

    private final MockMvc mockMvc;

    @MockitoBean
    private SimulationJobService service;

    SimulationJobControllerTest(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    @Test
    void createReturns201WithLocationAndResponseBody() throws Exception {
        var response = new SimulationJobResponse(
                42L,
                "job",
                "description",
                "Ready",
                "0 0 12 * * ?",
                "SimulateDriverAdminChat"
        );
        when(service.create(any(CreateSimulationJobRequest.class))).thenReturn(response);

        mockMvc.perform(post("/api/automation/jobs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_CREATE_JSON))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION, "/api/automation/jobs/42"))
                .andExpect(jsonPath("$.id").value(42))
                .andExpect(jsonPath("$.name").value("job"))
                .andExpect(jsonPath("$.description").value("description"))
                .andExpect(jsonPath("$.status").value("Ready"))
                .andExpect(jsonPath("$.expression").value("0 0 12 * * ?"))
                .andExpect(jsonPath("$.clazzJndi").value("SimulateDriverAdminChat"));

        var requestCaptor = ArgumentCaptor.forClass(CreateSimulationJobRequest.class);
        verify(service).create(requestCaptor.capture());
        assertEquals("job", requestCaptor.getValue().name());
        assertEquals("description", requestCaptor.getValue().description());
        assertEquals("0 0 12 * * ?", requestCaptor.getValue().expression());
        assertEquals("SimulateDriverAdminChat", requestCaptor.getValue().clazzJndi());
    }

    @Test
    void createRejectsBlankNameWithValidationError() throws Exception {
        var request = """
                {
                  "name": "   ",
                  "expression": "0 0 12 * * ?",
                  "clazzJndi": "SimulateDriverAdminChat"
                }
                """;

        mockMvc.perform(post("/api/automation/jobs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message", containsString("name")));

        verifyNoInteractions(service);
    }

    @Test
    void createRejectsMissingRequiredFields() throws Exception {
        var request = """
                {
                  "name": "job"
                }
                """;

        mockMvc.perform(post("/api/automation/jobs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message", containsString("expression")))
                .andExpect(jsonPath("$.message", containsString("clazzJndi")));

        verifyNoInteractions(service);
    }

    @Test
    void createRejectsMalformedJson() throws Exception {
        mockMvc.perform(post("/api/automation/jobs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message").value("Malformed JSON request"));

        verifyNoInteractions(service);
    }

    @Test
    void createReturns409ForDuplicateJob() throws Exception {
        when(service.create(any(CreateSimulationJobRequest.class)))
                .thenThrow(new DuplicateSimulationJobException("Job name already exists: job"));

        mockMvc.perform(post("/api/automation/jobs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_CREATE_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("Conflict"))
                .andExpect(jsonPath("$.message").value("Job name already exists: job"));
    }

    @Test
    void createReturns400ForInvalidCronOrScenario() throws Exception {
        when(service.create(any(CreateSimulationJobRequest.class)))
                .thenThrow(new InvalidSimulationJobException("Invalid Quartz cron expression: bad"));

        mockMvc.perform(post("/api/automation/jobs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_CREATE_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message").value("Invalid Quartz cron expression: bad"));
    }

    @Test
    void createReturns500WithoutExposingSchedulingCause() throws Exception {
        when(service.create(any(CreateSimulationJobRequest.class)))
                .thenThrow(new SimulationJobSchedulingException(
                        "internal detail", new IllegalStateException("secret root cause")));

        mockMvc.perform(post("/api/automation/jobs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_CREATE_JSON))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.error").value("Internal Server Error"))
                .andExpect(jsonPath("$.message").value("Unable to schedule simulation job"))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("secret"))));
    }

    @Test
    void listReturnsDefaultPage() throws Exception {
        var response = new SimulationJobResponse(
                1L,
                "job",
                null,
                "Ready",
                "0 0 12 * * ?",
                "SimulateDriverAdminChat"
        );
        when(service.list(0, 20)).thenReturn(new PageResponse<>(
                List.of(response),
                0,
                20,
                1,
                1,
                true
        ));

        mockMvc.perform(get("/api/automation/jobs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(1))
                .andExpect(jsonPath("$.content[0].name").value("job"))
                .andExpect(jsonPath("$.content[0].status").value("Ready"))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.last").value(true));

        verify(service).list(0, 20);
    }

    @Test
    void listUsesRequestedPageAndSize() throws Exception {
        when(service.list(2, 5)).thenReturn(new PageResponse<>(
                List.of(),
                2,
                5,
                11,
                3,
                true
        ));

        mockMvc.perform(get("/api/automation/jobs")
                        .param("page", "2")
                        .param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty())
                .andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.size").value(5))
                .andExpect(jsonPath("$.totalElements").value(11))
                .andExpect(jsonPath("$.totalPages").value(3))
                .andExpect(jsonPath("$.last").value(true));

        verify(service).list(2, 5);
    }

    @Test
    void listRejectsNegativePage() throws Exception {
        mockMvc.perform(get("/api/automation/jobs").param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message").value("Validation failed"));

        verifyNoInteractions(service);
    }

    @Test
    void listRejectsOutOfRangeSize() throws Exception {
        mockMvc.perform(get("/api/automation/jobs").param("size", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
        mockMvc.perform(get("/api/automation/jobs").param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        verifyNoInteractions(service);
    }

    @Test
    void listRejectsNonNumericPage() throws Exception {
        mockMvc.perform(get("/api/automation/jobs").param("page", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message").value("Invalid value for parameter 'page'"));

        verifyNoInteractions(service);
    }
}
