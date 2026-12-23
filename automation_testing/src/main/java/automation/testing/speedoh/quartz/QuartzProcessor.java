package automation.testing.speedoh.quartz;

import lombok.extern.slf4j.Slf4j;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;

@Slf4j
@DisallowConcurrentExecution
public abstract class QuartzProcessor implements Job {

    @Override
    public void execute(JobExecutionContext context) throws JobExecutionException {
        log.info("Quartz processor job.");
    }
}
