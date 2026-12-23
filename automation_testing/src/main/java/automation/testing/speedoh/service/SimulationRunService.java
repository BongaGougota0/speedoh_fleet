package automation.testing.speedoh.service;

import automation.testing.speedoh.config.SimulationConfig;
import automation.testing.speedoh.core.RouteSimulator;
import automation.testing.speedoh.core.RunContext;
import automation.testing.speedoh.dto.ImageReport;
import automation.testing.speedoh.models.AutomationTestingSpeedoh;
import automation.testing.speedoh.models.Report;
import automation.testing.speedoh.repository.IAutomationTestingSpeedoh;
import automation.testing.speedoh.util.SimulationStatus;
import org.quartz.JobExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Service
public class SimulationRunService {

    private static final Logger log = LoggerFactory.getLogger(SimulationRunService.class);

    private final IAutomationTestingSpeedoh jobRepository;
    private final ReportService reportService;
    private final SimulationConfig simulationConfig;

    public SimulationRunService(IAutomationTestingSpeedoh jobRepository,
                                ReportService reportService,
                                SimulationConfig simulationConfig) {
        this.jobRepository = jobRepository;
        this.reportService = reportService;
        this.simulationConfig = simulationConfig;
    }

    @Transactional
    public Optional<AutomationTestingSpeedoh> claimReadyJob(String clazzJndi) {
        var job = jobRepository.findByClazzJndiAndStatus(clazzJndi, SimulationStatus.READY);
        if (job.isEmpty()) {
            return Optional.empty();
        }
        var candidate = job.get();
        var updated = jobRepository.transitionStatus(
                candidate.getId(),
                SimulationStatus.READY,
                SimulationStatus.IN_PROGRESS
        );
        if (updated == 0) {
            return Optional.empty();
        }
        candidate.setStatus(SimulationStatus.IN_PROGRESS);
        return Optional.of(candidate);
    }

    @Transactional
    public Optional<AutomationTestingSpeedoh> claimJob(String jobName) {
        var job = jobRepository.findByName(jobName);
        if (job.isEmpty()) {
            return Optional.empty();
        }
        var candidate = job.get();
        if (!SimulationStatus.READY.equals(candidate.getStatus())) {
            return Optional.empty();
        }
        var updated = jobRepository.transitionStatus(
                candidate.getId(),
                SimulationStatus.READY,
                SimulationStatus.IN_PROGRESS
        );
        if (updated == 0) {
            return Optional.empty();
        }
        candidate.setStatus(SimulationStatus.IN_PROGRESS);
        return Optional.of(candidate);
    }

    public void run(String clazzJndi, ScenarioBody body) throws JobExecutionException {
        var claimed = claimReadyJob(clazzJndi);
        if (claimed.isEmpty()) {
            log.info("No Ready job row for {}; skipping execution", clazzJndi);
            return;
        }
        executeRun(claimed.get(), clazzJndi, body);
    }

    public void runJob(String jobName, ScenarioBody body) throws JobExecutionException {
        var claimed = claimJob(jobName);
        if (claimed.isEmpty()) {
            log.info("No runnable job row for {}; skipping execution", jobName);
            return;
        }
        var job = claimed.get();
        executeRun(job, job.getClazzJndi(), body);
    }

    private void executeRun(AutomationTestingSpeedoh job,
                            String clazzJndi,
                            ScenarioBody body) throws JobExecutionException {
        var runContext = new RunContext(simulationConfig, new RouteSimulator(simulationConfig.waypoints()));
        Report report = null;
        Throwable failure = null;
        var started = System.currentTimeMillis();
        log.info("Starting scenario job name={} class={} reportToken={}",
                job.getName(), clazzJndi, runContext.token());
        try {
            report = reportService.start(job.getName(), job.getDescription());
            body.run(runContext);
        } catch (Throwable ex) {
            failure = ex;
        } finally {
            var finalStatus = Objects.isNull(failure)
                    ? SimulationStatus.COMPLETED
                    : SimulationStatus.FAILED;
            runContext.closeActiveSessionsForTerminalStatus(finalStatus);
            finalizeRun(job, report, runContext.recorder().snapshot(), failure, finalStatus);
            log.info("Finished scenario job name={} class={} status={} elapsedMs={}",
                    job.getName(),
                    clazzJndi,
                    finalStatus,
                    System.currentTimeMillis() - started);
        }
        if (Objects.nonNull(failure)) {
            var jobEx = new JobExecutionException(failure);
            jobEx.setRefireImmediately(false);
            throw jobEx;
        }
    }

    private void finalizeRun(AutomationTestingSpeedoh job,
                             Report report,
                             List<ImageReport> screenshots,
                             Throwable failure,
                             String finalStatus) {
        if (Objects.nonNull(report)) {
            try {
                if (Objects.isNull(failure)) {
                    reportService.complete(report.getId(), screenshots);
                } else {
                    reportService.fail(report.getId(), failureMessage(failure), screenshots);
                }
            } catch (RuntimeException ex) {
                log.error("Failed to finalize report {} for job {}", report.getId(), job.getName(), ex);
            }
        } else if (Objects.nonNull(failure)) {
            log.error("Report could not be created for failed job {}", job.getName());
        }
        try {
            jobRepository.updateStatus(job.getId(), finalStatus);
        } catch (RuntimeException ex) {
            log.error("Failed to mark job {} as {}", job.getId(), finalStatus, ex);
        }
    }

    private static String failureMessage(Throwable failure) {
        var parts = new ArrayList<String>();
        var current = failure;
        while (Objects.nonNull(current) && parts.size() < 10) {
            var message = current.getMessage();
            var text = Objects.isNull(message) || message.isBlank()
                    ? current.getClass().getSimpleName()
                    : current.getClass().getSimpleName() + ": " + message;
            if (parts.isEmpty() || !parts.get(parts.size() - 1).equals(text)) {
                parts.add(text);
            }
            if (Objects.equals(current.getCause(), current)) {
                break;
            }
            current = current.getCause();
        }
        if (parts.isEmpty()) {
            return "Scenario execution failed";
        }
        return String.join(" | ", parts);
    }

    @FunctionalInterface
    public interface ScenarioBody {
        void run(RunContext runContext) throws Exception;
    }
}
