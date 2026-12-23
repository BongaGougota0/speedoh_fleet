package automation.testing.speedoh.service;

import automation.testing.speedoh.dto.CreateSimulationJobRequest;
import automation.testing.speedoh.dto.QuartzJob;
import automation.testing.speedoh.exceptions.DuplicateSimulationJobException;
import automation.testing.speedoh.exceptions.SimulationJobSchedulingException;
import automation.testing.speedoh.models.AutomationTestingSpeedoh;
import automation.testing.speedoh.repository.IAutomationTestingSpeedoh;
import automation.testing.speedoh.util.SimulationStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.quartz.JobDetail;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
class SimulationJobSchedulingRollbackTest {

    private static final String NAME_PREFIX = "sched-it-";

    private final SimulationJobService jobService;
    private final IAutomationTestingSpeedoh jobRepository;
    private final JdbcTemplate jdbcTemplate;

    @MockitoBean
    private SchedularService schedulerService;

    SimulationJobSchedulingRollbackTest(SimulationJobService jobService,
                                        IAutomationTestingSpeedoh jobRepository,
                                        JdbcTemplate jdbcTemplate) {
        this.jobService = jobService;
        this.jobRepository = jobRepository;
        this.jdbcTemplate = jdbcTemplate;
    }

    @BeforeEach
    void setUp() {
        Mockito.reset(schedulerService);
        cleanupTestRows();
    }

    @AfterEach
    void tearDown() {
        cleanupTestRows();
    }

    @Test
    void schedulerFailureRollsBackPersistedJob() {
        when(schedulerService.schedule(any(QuartzJob.class)))
                .thenThrow(new SimulationJobSchedulingException(
                        "scheduler down", new IllegalStateException("root")));
        var name = NAME_PREFIX + "rollback-" + suffix();
        var request = new CreateSimulationJobRequest(
                name,
                "description",
                "0 0 12 * * ?",
                "SimulateDriverAdminChat"
        );

        var error = assertThrows(SimulationJobSchedulingException.class,
                () -> jobService.create(request));

        assertTrue(error.getMessage().contains("scheduler down"));
        verify(schedulerService).schedule(any(QuartzJob.class));
        assertTrue(jobRepository.findByName(name).isEmpty());
        var count = jdbcTemplate.queryForObject(
                "select count(*) from automation_testing_speedoh where name = ?",
                Integer.class,
                name);
        assertEquals(0, count);
    }

    @Test
    void duplicateNameReturnsConflictAndKeepsExistingRow() {
        var name = NAME_PREFIX + "dup-name-" + suffix();
        var existing = job(name, "PreexistingClazz" + suffix());
        var saved = jobRepository.saveAndFlush(existing);
        try {
            var request = new CreateSimulationJobRequest(
                    name,
                    null,
                    "0 0 12 * * ?",
                    "SimulateOrderPlacement"
            );

            var error = assertThrows(DuplicateSimulationJobException.class,
                    () -> jobService.create(request));

            assertTrue(error.getMessage().contains("already exists"));
            verify(schedulerService, never()).schedule(any(QuartzJob.class));
            assertEquals(1, jdbcTemplate.queryForObject(
                    "select count(*) from automation_testing_speedoh where name = ?",
                    Integer.class,
                    name));
        } finally {
            jobRepository.deleteById(saved.getId());
        }
    }

    @Test
    void databaseUniqueConstraintRejectsDuplicateName() {
        var name = NAME_PREFIX + "constraint-" + suffix();
        var first = jobRepository.saveAndFlush(job(name, "ConstraintClazzA" + suffix()));
        try {
            var duplicate = job(name, "ConstraintClazzB" + suffix());

            assertThrows(DataIntegrityViolationException.class,
                    () -> jobRepository.saveAndFlush(duplicate));

            assertEquals(1, jdbcTemplate.queryForObject(
                    "select count(*) from automation_testing_speedoh where name = ?",
                    Integer.class,
                    name));
        } finally {
            jobRepository.deleteById(first.getId());
        }
    }

    @Test
    void createPersistsReadyJobAndSchedulesQuartzJob() {
        when(schedulerService.schedule(any(QuartzJob.class))).thenReturn(mock(JobDetail.class));
        var name = NAME_PREFIX + "create-" + suffix();

        var response = jobService.create(new CreateSimulationJobRequest(
                name,
                "description",
                "0 0 12 * * ?",
                "SimulateLiveDriverMonitoring"
        ));

        assertNotNull(response.id());
        assertEquals(SimulationStatus.READY, response.status());
        var saved = jobRepository.findById(response.id()).orElseThrow();
        assertEquals(name, saved.getName());
        assertEquals(SimulationStatus.READY, saved.getStatus());
        var captor = ArgumentCaptor.forClass(QuartzJob.class);
        verify(schedulerService).schedule(captor.capture());
        assertEquals(
                new QuartzJob(name, "0 0 12 * * ?", "SimulateLiveDriverMonitoring", "description"),
                captor.getValue());
    }

    private void cleanupTestRows() {
        jdbcTemplate.update(
                "delete from automation_testing_speedoh where name like ?",
                NAME_PREFIX + "%");
    }

    private static AutomationTestingSpeedoh job(String name, String clazzJndi) {
        var job = new AutomationTestingSpeedoh();
        job.setName(name);
        job.setDescription("description");
        job.setStatus(SimulationStatus.READY);
        job.setExpression("0 0 12 * * ?");
        job.setClazzJndi(clazzJndi);
        return job;
    }

    private static String suffix() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
