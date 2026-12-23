package automation.testing.speedoh.service;

import automation.testing.speedoh.dto.QuartzJob;
import automation.testing.speedoh.exceptions.SimulationJobSchedulingException;
import org.quartz.CronExpression;
import org.quartz.CronScheduleBuilder;
import org.quartz.JobBuilder;
import org.quartz.JobDetail;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;
import org.quartz.TriggerKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.text.ParseException;
import java.util.Date;
import java.util.Objects;

@Service
public class SchedularService {

    private static final Logger log = LoggerFactory.getLogger(SchedularService.class);

    private final Scheduler scheduler;
    private final ScenarioClassResolver classResolver;

    public SchedularService(Scheduler scheduler, ScenarioClassResolver classResolver) {
        this.scheduler = scheduler;
        this.classResolver = classResolver;
    }

    public JobDetail schedule(QuartzJob job) {
        try {
            var detail = jobDetail(job);
            var trigger = jobTrigger(detail, job);
            scheduler.scheduleJob(detail, trigger);
            log.info("Scheduled one-shot simulation job name={} class={} at={} cron={}",
                    job.name(), job.clazzjndi(), trigger.getStartTime(), job.expression());
            return detail;
        } catch (SimulationJobSchedulingException ex) {
            unscheduleQuietly(job.name());
            throw ex;
        } catch (SchedulerException ex) {
            unscheduleQuietly(job.name());
            throw new SimulationJobSchedulingException("Unable to schedule job " + job.name(), ex);
        } catch (RuntimeException ex) {
            unscheduleQuietly(job.name());
            throw new SimulationJobSchedulingException("Unable to schedule job " + job.name(), ex);
        }
    }

    public JobDetail jobDetail(QuartzJob job) {
        try {
            var clazz = classResolver.resolve(job.clazzjndi());
            return JobBuilder.newJob(clazz)
                    .withIdentity(job.name())
                    .withDescription(job.description())
                    .storeDurably(true)
                    .build();
        } catch (RuntimeException ex) {
            throw new SimulationJobSchedulingException("Unable to build JobDetail for " + job.name(), ex);
        }
    }

    public Trigger jobTrigger(JobDetail detail, QuartzJob job) {
        var nextFire = nextFireTime(job);
        try {
            // One-shot: the cron picks the only fire time, then the trigger has no next fire.
            var endAt = new Date(nextFire.getTime() + 1L);
            return TriggerBuilder.newTrigger()
                    .forJob(detail)
                    .withIdentity(job.name())
                    .withDescription(job.description())
                    .withSchedule(CronScheduleBuilder.cronSchedule(job.expression()))
                    .startAt(nextFire)
                    .endAt(endAt)
                    .build();
        } catch (RuntimeException ex) {
            throw new SimulationJobSchedulingException("Unable to build cron trigger for " + job.name(), ex);
        }
    }

    private Date nextFireTime(QuartzJob job) {
        try {
            var cron = new CronExpression(job.expression());
            var nextFire = cron.getNextValidTimeAfter(new Date());
            if (Objects.isNull(nextFire)) {
                throw new SimulationJobSchedulingException(
                        "Unable to build cron trigger for " + job.name() + ": expression has no future fire time");
            }
            return nextFire;
        } catch (ParseException ex) {
            throw new SimulationJobSchedulingException("Unable to build cron trigger for " + job.name(), ex);
        }
    }

    public void stopTrigger(String name) {
        try {
            scheduler.unscheduleJob(TriggerKey.triggerKey(name));
            scheduler.deleteJob(JobKey.jobKey(name));
        } catch (SchedulerException ex) {
            throw new SimulationJobSchedulingException("Unable to stop trigger " + name, ex);
        }
    }

    public void unscheduleQuietly(String name) {
        try {
            scheduler.unscheduleJob(TriggerKey.triggerKey(name));
            scheduler.deleteJob(JobKey.jobKey(name));
        } catch (SchedulerException ex) {
            log.warn("Best-effort Quartz cleanup failed for job {}", name, ex);
        }
    }
}
