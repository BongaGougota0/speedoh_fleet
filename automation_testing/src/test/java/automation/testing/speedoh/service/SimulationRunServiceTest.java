package automation.testing.speedoh.service;

import automation.testing.speedoh.config.PlaywrightSession;
import automation.testing.speedoh.config.SimulationConfig;
import automation.testing.speedoh.dto.ImageReport;
import automation.testing.speedoh.models.AutomationTestingSpeedoh;
import automation.testing.speedoh.models.Report;
import automation.testing.speedoh.repository.IAutomationTestingSpeedoh;
import automation.testing.speedoh.util.SimulationStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.quartz.JobExecutionException;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings("unchecked")
class SimulationRunServiceTest {

    private static final String CLAZZ = "SimulateDriverAdminChat";

    @Mock
    private IAutomationTestingSpeedoh jobRepository;

    @Mock
    private ReportService reportService;

    private SimulationRunService service;

    @BeforeEach
    void setUp() {
        var properties = new Properties();
        properties.setProperty("route.waypoints", "-26.2041,28.0473;-26.2050,28.0490");
        service = new SimulationRunService(
                jobRepository,
                reportService,
                new SimulationConfig(properties)
        );
    }

    @Test
    void claimReadyJobSkipsWhenNoReadyRow() {
        when(jobRepository.findByClazzJndiAndStatus(CLAZZ, SimulationStatus.READY))
                .thenReturn(Optional.empty());

        var claimed = service.claimReadyJob(CLAZZ);

        assertTrue(claimed.isEmpty());
        verify(jobRepository, never()).transitionStatus(any(), anyString(), anyString());
    }

    @Test
    void claimReadyJobSkipsWhenTransitionLosesRace() {
        var job = job(5L);
        when(jobRepository.findByClazzJndiAndStatus(CLAZZ, SimulationStatus.READY))
                .thenReturn(Optional.of(job));
        when(jobRepository.transitionStatus(5L, SimulationStatus.READY, SimulationStatus.IN_PROGRESS))
                .thenReturn(0);

        var claimed = service.claimReadyJob(CLAZZ);

        assertTrue(claimed.isEmpty());
        verify(jobRepository).transitionStatus(5L, SimulationStatus.READY, SimulationStatus.IN_PROGRESS);
    }

    @Test
    void claimReadyJobTransitionsJobToInProgress() {
        var job = job(5L);
        when(jobRepository.findByClazzJndiAndStatus(CLAZZ, SimulationStatus.READY))
                .thenReturn(Optional.of(job));
        when(jobRepository.transitionStatus(5L, SimulationStatus.READY, SimulationStatus.IN_PROGRESS))
                .thenReturn(1);

        var claimed = service.claimReadyJob(CLAZZ);

        assertTrue(claimed.isPresent());
        assertEquals(5L, claimed.get().getId());
        assertEquals(SimulationStatus.IN_PROGRESS, claimed.get().getStatus());
    }

    @Test
    void runSkipsWhenNoReadyRowExists() {
        when(jobRepository.findByClazzJndiAndStatus(CLAZZ, SimulationStatus.READY))
                .thenReturn(Optional.empty());
        var ran = new AtomicBoolean(false);

        assertDoesNotThrow(() -> service.run(CLAZZ, runContext -> ran.set(true)));

        assertFalse(ran.get());
        verifyNoInteractions(reportService);
        verify(jobRepository, never()).updateStatus(any(), anyString());
    }

    @Test
    void runSkipsWhenClaimUpdateReturnsZero() {
        when(jobRepository.findByClazzJndiAndStatus(CLAZZ, SimulationStatus.READY))
                .thenReturn(Optional.of(job(5L)));
        when(jobRepository.transitionStatus(5L, SimulationStatus.READY, SimulationStatus.IN_PROGRESS))
                .thenReturn(0);
        var ran = new AtomicBoolean(false);

        assertDoesNotThrow(() -> service.run(CLAZZ, runContext -> ran.set(true)));

        assertFalse(ran.get());
        verifyNoInteractions(reportService);
        verify(jobRepository, never()).updateStatus(any(), anyString());
    }

    @Test
    void runCreatesAndCompletesReportAndMarksJobCompleted() throws Exception {
        stubClaimedJob(1L);
        when(reportService.start("job", "desc")).thenReturn(report("report-1"));

        assertDoesNotThrow(() -> service.run(CLAZZ, runContext -> {
            runContext.recorder().add("first", Path.of("/tmp/first.png"));
            runContext.recorder().add("second", Path.of("/tmp/second.png"));
        }));

        verify(reportService).start("job", "desc");
        var screenshotsCaptor = ArgumentCaptor.forClass(List.class);
        verify(reportService).complete(eq("report-1"), screenshotsCaptor.capture());
        assertEquals(
                List.of(
                        new ImageReport("first", "/tmp/first.png"),
                        new ImageReport("second", "/tmp/second.png")
                ),
                screenshotsCaptor.getValue()
        );
        verify(reportService, never()).fail(anyString(), anyString(), anyList());
        verify(jobRepository).updateStatus(1L, SimulationStatus.COMPLETED);
    }

    @Test
    void runMarksReportAndJobFailedOnBodyFailure() {
        stubClaimedJob(1L);
        when(reportService.start("job", "desc")).thenReturn(report("report-1"));

        var error = assertThrows(JobExecutionException.class,
                () -> service.run(CLAZZ, runContext -> {
                    runContext.recorder().add("shot", Path.of("/tmp/shot.png"));
                    throw new IllegalStateException("boom");
                }));

        assertFalse(error.refireImmediately());
        assertNotNull(error.getCause());
        assertTrue(error.getCause() instanceof IllegalStateException);
        var messageCaptor = ArgumentCaptor.forClass(String.class);
        var screenshotsCaptor = ArgumentCaptor.forClass(List.class);
        verify(reportService).fail(eq("report-1"), messageCaptor.capture(), screenshotsCaptor.capture());
        assertTrue(messageCaptor.getValue().contains("boom"));
        assertTrue(messageCaptor.getValue().contains("IllegalStateException"));
        assertEquals(
                List.of(new ImageReport("shot", "/tmp/shot.png")),
                screenshotsCaptor.getValue()
        );
        verify(reportService, never()).complete(anyString(), anyList());
        verify(jobRepository).updateStatus(1L, SimulationStatus.FAILED);
    }

    @Test
    void runClosesActiveBrowsersWhenJobCompletes() {
        stubClaimedJob(1L);
        when(reportService.start("job", "desc")).thenReturn(report("report-1"));
        var session = mock(PlaywrightSession.class);

        assertDoesNotThrow(() -> service.run(CLAZZ, runContext -> runContext.registerSession(session)));

        var order = inOrder(session, jobRepository);
        order.verify(session).close();
        order.verify(jobRepository).updateStatus(1L, SimulationStatus.COMPLETED);
    }

    @Test
    void runClosesActiveBrowsersWhenJobFails() {
        stubClaimedJob(1L);
        when(reportService.start("job", "desc")).thenReturn(report("report-1"));
        var session = mock(PlaywrightSession.class);

        assertThrows(JobExecutionException.class, () -> service.run(CLAZZ, runContext -> {
            runContext.registerSession(session);
            throw new IllegalStateException("boom");
        }));

        var order = inOrder(session, jobRepository);
        order.verify(session).close();
        order.verify(jobRepository).updateStatus(1L, SimulationStatus.FAILED);
    }

    @Test
    void runStillMarksJobCompletedWhenReportFinalizationFails() {
        stubClaimedJob(1L);
        when(reportService.start("job", "desc")).thenReturn(report("report-1"));
        doThrow(new IllegalStateException("report db down"))
                .when(reportService).complete(anyString(), anyList());

        assertDoesNotThrow(() -> service.run(CLAZZ, runContext -> {
        }));

        verify(jobRepository).updateStatus(1L, SimulationStatus.COMPLETED);
    }

    @Test
    void runStillMarksJobFailedWhenReportFailThrows() {
        stubClaimedJob(1L);
        when(reportService.start("job", "desc")).thenReturn(report("report-1"));
        doThrow(new IllegalStateException("report db down"))
                .when(reportService).fail(anyString(), anyString(), anyList());

        var error = assertThrows(JobExecutionException.class,
                () -> service.run(CLAZZ, runContext -> {
                    throw new IllegalStateException("boom");
                }));

        assertFalse(error.refireImmediately());
        verify(jobRepository).updateStatus(1L, SimulationStatus.FAILED);
    }

    @Test
    void runMarksJobFailedWhenReportCreationFails() {
        stubClaimedJob(1L);
        when(reportService.start("job", "desc"))
                .thenThrow(new IllegalStateException("cannot create report"));
        var ran = new AtomicBoolean(false);

        var error = assertThrows(JobExecutionException.class,
                () -> service.run(CLAZZ, runContext -> ran.set(true)));

        assertFalse(ran.get());
        assertFalse(error.refireImmediately());
        verify(reportService, never()).complete(anyString(), anyList());
        verify(reportService, never()).fail(anyString(), anyString(), anyList());
        verify(jobRepository).updateStatus(1L, SimulationStatus.FAILED);
    }

    private void stubClaimedJob(long id) {
        when(jobRepository.findByClazzJndiAndStatus(CLAZZ, SimulationStatus.READY))
                .thenReturn(Optional.of(job(id)));
        when(jobRepository.transitionStatus(id, SimulationStatus.READY, SimulationStatus.IN_PROGRESS))
                .thenReturn(1);
    }

    private static AutomationTestingSpeedoh job(long id) {
        var job = new AutomationTestingSpeedoh();
        job.setId(id);
        job.setName("job");
        job.setDescription("desc");
        job.setStatus(SimulationStatus.READY);
        job.setExpression("0 0 12 * * ?");
        job.setClazzJndi(CLAZZ);
        return job;
    }

    private static Report report(String id) {
        var report = new Report();
        report.setId(id);
        report.setName("job");
        report.setStatus(SimulationStatus.IN_PROGRESS);
        return report;
    }
}
