package automation.testing.speedoh.service;

import automation.testing.speedoh.dto.CreateSimulationJobRequest;
import automation.testing.speedoh.dto.PageResponse;
import automation.testing.speedoh.dto.QuartzJob;
import automation.testing.speedoh.dto.SimulationJobResponse;
import automation.testing.speedoh.exceptions.DuplicateSimulationJobException;
import automation.testing.speedoh.exceptions.InvalidSimulationJobException;
import automation.testing.speedoh.exceptions.SimulationJobSchedulingException;
import automation.testing.speedoh.models.AutomationTestingSpeedoh;
import automation.testing.speedoh.repository.IAutomationTestingSpeedoh;
import automation.testing.speedoh.repository.IReportRepository;
import automation.testing.speedoh.util.SimulationStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SimulationJobServiceTest {

    @Mock
    private IAutomationTestingSpeedoh jobRepository;

    @Mock
    private IReportRepository reportRepository;

    @Mock
    private SchedularService schedulerService;

    @Mock
    private ScenarioClassResolver classResolver;

    private SimulationJobService service;

    @BeforeEach
    void setUp() {
        service = new SimulationJobService(jobRepository, reportRepository, schedulerService, classResolver);
    }

    @Test
    void createsReadyJobWithTrimmedNameAndSchedulesQuartzJob() {
        when(jobRepository.existsByName("job")).thenReturn(false);
        when(jobRepository.existsByClazzJndi("SimulateDriverAdminChat")).thenReturn(false);
        when(jobRepository.saveAndFlush(any(AutomationTestingSpeedoh.class)))
                .thenAnswer(invocation -> {
                    var entity = invocation.getArgument(0, AutomationTestingSpeedoh.class);
                    entity.setId(7L);
                    return entity;
                });
        var request = new CreateSimulationJobRequest(
                "  job  ",
                "description",
                "0 0 12 * * ?",
                "SimulateDriverAdminChat"
        );

        var response = service.create(request);

        assertEquals(7L, response.id());
        assertEquals("job", response.name());
        assertEquals("description", response.description());
        assertEquals(SimulationStatus.READY, response.status());
        assertEquals("0 0 12 * * ?", response.expression());
        assertEquals("SimulateDriverAdminChat", response.clazzJndi());
        var entityCaptor = ArgumentCaptor.forClass(AutomationTestingSpeedoh.class);
        verify(jobRepository).saveAndFlush(entityCaptor.capture());
        assertEquals("job", entityCaptor.getValue().getName());
        assertEquals(SimulationStatus.READY, entityCaptor.getValue().getStatus());
        var quartzCaptor = ArgumentCaptor.forClass(QuartzJob.class);
        verify(schedulerService).schedule(quartzCaptor.capture());
        assertEquals(
                new QuartzJob("job", "0 0 12 * * ?", "SimulateDriverAdminChat", "description"),
                quartzCaptor.getValue());
    }

    @Test
    void rejectsBlankNameBeforeValidatingScenario() {
        var request = new CreateSimulationJobRequest(
                "   ",
                null,
                "0 0 12 * * ?",
                "SimulateDriverAdminChat"
        );

        var error = assertThrows(InvalidSimulationJobException.class, () -> service.create(request));

        assertTrue(error.getMessage().contains("must not be blank"));
        verifyNoInteractions(jobRepository, schedulerService, classResolver);
    }

    @Test
    void rejectsDuplicateName() {
        when(jobRepository.existsByName("job")).thenReturn(true);
        var request = request("job", "SimulateDriverAdminChat");

        var error = assertThrows(DuplicateSimulationJobException.class, () -> service.create(request));

        assertTrue(error.getMessage().contains("Job name already exists"));
        verify(jobRepository, never()).saveAndFlush(any());
        verifyNoInteractions(schedulerService);
    }

    @Test
    void rejectsDuplicateScenarioClass() {
        when(jobRepository.existsByName("job")).thenReturn(false);
        when(jobRepository.existsByClazzJndi("SimulateDriverAdminChat")).thenReturn(true);
        var request = request("job", "SimulateDriverAdminChat");

        var error = assertThrows(DuplicateSimulationJobException.class, () -> service.create(request));

        assertTrue(error.getMessage().contains("Scenario class already registered"));
        verify(jobRepository, never()).saveAndFlush(any());
        verifyNoInteractions(schedulerService);
    }

    @Test
    void translatesDatabaseUniqueViolationToDuplicateException() {
        when(jobRepository.existsByName("job")).thenReturn(false);
        when(jobRepository.existsByClazzJndi("SimulateDriverAdminChat")).thenReturn(false);
        when(jobRepository.saveAndFlush(any(AutomationTestingSpeedoh.class)))
                .thenThrow(new DataIntegrityViolationException("unique violation"));

        var error = assertThrows(DuplicateSimulationJobException.class,
                () -> service.create(request("job", "SimulateDriverAdminChat")));

        assertTrue(error.getMessage().contains("already exists"));
        verifyNoInteractions(schedulerService);
    }

    @Test
    void rejectsInvalidCronBeforeResolvingClass() {
        var request = new CreateSimulationJobRequest(
                "job",
                null,
                "not-a-cron",
                "SimulateDriverAdminChat"
        );

        var error = assertThrows(InvalidSimulationJobException.class, () -> service.create(request));

        assertTrue(error.getMessage().contains("Invalid Quartz cron expression"));
        verifyNoInteractions(classResolver, jobRepository, schedulerService);
    }

    @Test
    void rejectsBlankCron() {
        var request = new CreateSimulationJobRequest(
                "job",
                null,
                "   ",
                "SimulateDriverAdminChat"
        );

        assertThrows(InvalidSimulationJobException.class, () -> service.create(request));
        verifyNoInteractions(classResolver, jobRepository, schedulerService);
    }

    @Test
    void propagatesInvalidScenarioClass() {
        when(classResolver.resolve("UnknownScenario"))
                .thenThrow(new InvalidSimulationJobException("Unknown scenario class: UnknownScenario"));

        var error = assertThrows(InvalidSimulationJobException.class,
                () -> service.create(request("job", "UnknownScenario")));

        assertTrue(error.getMessage().contains("Unknown scenario class"));
        verifyNoInteractions(jobRepository, schedulerService);
    }

    @Test
    void propagatesSchedulerFailure() {
        when(jobRepository.existsByName("job")).thenReturn(false);
        when(jobRepository.existsByClazzJndi("SimulateDriverAdminChat")).thenReturn(false);
        when(jobRepository.saveAndFlush(any(AutomationTestingSpeedoh.class)))
                .thenAnswer(invocation -> {
                    var entity = invocation.getArgument(0, AutomationTestingSpeedoh.class);
                    entity.setId(3L);
                    return entity;
                });
        when(schedulerService.schedule(any(QuartzJob.class)))
                .thenThrow(new SimulationJobSchedulingException("scheduler down"));

        var error = assertThrows(SimulationJobSchedulingException.class,
                () -> service.create(request("job", "SimulateDriverAdminChat")));

        assertTrue(error.getMessage().contains("scheduler down"));
        verify(schedulerService).schedule(any(QuartzJob.class));
    }

    @Test
    void mapsPageResponseForNonEmptyPage() {
        var entity = entity(10L, "job-10");
        Page<AutomationTestingSpeedoh> page = new PageImpl<>(
                List.of(entity),
                PageRequest.of(0, 20),
                1
        );
        when(jobRepository.findAllByOrderByIdAsc(PageRequest.of(0, 20))).thenReturn(page);

        PageResponse<SimulationJobResponse> response = service.list(0, 20);

        assertEquals(1, response.content().size());
        assertEquals(10L, response.content().get(0).id());
        assertEquals("job-10", response.content().get(0).name());
        assertEquals(0, response.page());
        assertEquals(20, response.size());
        assertEquals(1, response.totalElements());
        assertEquals(1, response.totalPages());
        assertTrue(response.last());
    }

    @Test
    void mapsEmptyPageResponse() {
        Page<AutomationTestingSpeedoh> page = Page.empty(PageRequest.of(0, 20));
        when(jobRepository.findAllByOrderByIdAsc(PageRequest.of(0, 20))).thenReturn(page);

        var response = service.list(0, 20);

        assertTrue(response.content().isEmpty());
        assertEquals(0, response.page());
        assertEquals(20, response.size());
        assertEquals(0, response.totalElements());
        assertEquals(0, response.totalPages());
        assertTrue(response.last());
    }

    @Test
    void mapsOutOfRangePageAsLastWithTotals() {
        Page<AutomationTestingSpeedoh> page = new PageImpl<>(
                List.of(),
                PageRequest.of(3, 20),
                2
        );
        when(jobRepository.findAllByOrderByIdAsc(PageRequest.of(3, 20))).thenReturn(page);

        var response = service.list(3, 20);

        assertTrue(response.content().isEmpty());
        assertEquals(3, response.page());
        assertEquals(20, response.size());
        assertEquals(2, response.totalElements());
        assertEquals(1, response.totalPages());
        assertTrue(response.last());
        verify(jobRepository).findAllByOrderByIdAsc(PageRequest.of(3, 20));
    }

    private static CreateSimulationJobRequest request(String name, String clazzJndi) {
        return new CreateSimulationJobRequest(
                name,
                "description",
                "0 0 12 * * ?",
                clazzJndi
        );
    }

    private static AutomationTestingSpeedoh entity(Long id, String name) {
        var entity = new AutomationTestingSpeedoh();
        entity.setId(id);
        entity.setName(name);
        entity.setDescription("description");
        entity.setStatus(SimulationStatus.READY);
        entity.setExpression("0 0 12 * * ?");
        entity.setClazzJndi("SimulateDriverAdminChat");
        return entity;
    }
}
