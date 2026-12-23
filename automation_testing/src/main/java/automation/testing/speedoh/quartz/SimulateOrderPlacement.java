package automation.testing.speedoh.quartz;

import automation.testing.speedoh.repository.IAutomationTestingSpeedoh;
import automation.testing.speedoh.util.SimulationStatus;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;

@DisallowConcurrentExecution
public class SimulateOrderPlacement extends QuartzProcessor {

    private final IAutomationTestingSpeedoh repository;

    public SimulateOrderPlacement(IAutomationTestingSpeedoh repository) {
        this.repository = repository;
    }

    @Override
    public void execute(JobExecutionContext context) throws JobExecutionException {
        var jobName = context.getJobDetail().getKey().getName();
        repository.findByName(jobName).ifPresent(job -> {
            if (SimulationStatus.IN_PROGRESS.equals(job.getStatus())) {
                return;
            }
            repository.updateStatus(job.getId(), SimulationStatus.COMPLETED);
        });
    }
}
