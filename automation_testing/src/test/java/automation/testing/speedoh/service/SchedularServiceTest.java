package automation.testing.speedoh.service;

import automation.testing.speedoh.dto.QuartzJob;
import automation.testing.speedoh.exceptions.InvalidSimulationJobException;
import automation.testing.speedoh.exceptions.SimulationJobSchedulingException;
import automation.testing.speedoh.quartz.SimulateDriverAdminChat;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.quartz.CronTrigger;
import org.quartz.JobDetail;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.quartz.Trigger;
import org.quartz.TriggerKey;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SchedularServiceTest {

    @Mock
    private Scheduler scheduler;

    @Mock
    private ScenarioClassResolver classResolver;

    private SchedularService service;

    @BeforeEach
    void setUp() {
        service = new SchedularService(scheduler, classResolver);
    }

    @Test
    void buildsJobDetailWithDescriptionAndJobClass() {
        doReturn(SimulateDriverAdminChat.class)
                .when(classResolver).resolve("SimulateDriverAdminChat");
        var job = new QuartzJob(
                "job1",
                "0 0 12 * * ?",
                "SimulateDriverAdminChat",
                "Run driver/admin chat"
        );

        var detail = service.jobDetail(job);

        assertEquals("job1", detail.getKey().getName());
        assertEquals(SimulateDriverAdminChat.class, detail.getJobClass());
        assertEquals("Run driver/admin chat", detail.getDescription());
        assertTrue(detail.isDurable());
    }

    @Test
    void buildsCronTriggerWithDescriptionInsteadOfExpression() {
        doReturn(SimulateDriverAdminChat.class)
                .when(classResolver).resolve("SimulateDriverAdminChat");
        var job = new QuartzJob(
                "job1",
                "0 0 12 * * ?",
                "SimulateDriverAdminChat",
                "Run driver/admin chat"
        );
        var detail = service.jobDetail(job);

        var trigger = service.jobTrigger(detail, job);

        assertEquals("job1", trigger.getKey().getName());
        assertEquals(JobKey.jobKey("job1"), trigger.getJobKey());
        assertEquals("Run driver/admin chat", trigger.getDescription());
        assertTrue(trigger instanceof CronTrigger);
        assertEquals("0 0 12 * * ?", ((CronTrigger) trigger).getCronExpression());
        assertNotNull(trigger.getStartTime());
    }

    @Test
    void invalidClassFailsLoudly() {
        var realService = new SchedularService(scheduler, new ScenarioClassResolver());
        var job = new QuartzJob("job1", "0 0 12 * * ?", "NoSuchScenario", "desc");

        var error = assertThrows(SimulationJobSchedulingException.class,
                () -> realService.jobDetail(job));

        assertNotNull(error.getCause());
        assertTrue(error.getCause() instanceof InvalidSimulationJobException);
        assertTrue(error.getMessage().contains("Unable to build JobDetail"));
    }

    @Test
    void invalidCronFailsWhenBuildingTrigger() {
        doReturn(SimulateDriverAdminChat.class)
                .when(classResolver).resolve("SimulateDriverAdminChat");
        var job = new QuartzJob("job1", "not-a-cron", "SimulateDriverAdminChat", "desc");
        var detail = service.jobDetail(job);

        var error = assertThrows(SimulationJobSchedulingException.class,
                () -> service.jobTrigger(detail, job));

        assertTrue(error.getMessage().contains("Unable to build cron trigger"));
    }

    @Test
    void scheduleRegistersJobAndTrigger() throws SchedulerException {
        doReturn(SimulateDriverAdminChat.class)
                .when(classResolver).resolve("SimulateDriverAdminChat");
        var job = new QuartzJob(
                "job1",
                "0 0 12 * * ?",
                "SimulateDriverAdminChat",
                "Run driver/admin chat"
        );

        var detail = service.schedule(job);

        assertEquals("job1", detail.getKey().getName());
        verify(scheduler).scheduleJob(any(JobDetail.class), any(Trigger.class));
    }

    @Test
    void schedulerFailureCleansUpAndThrows() throws SchedulerException {
        doReturn(SimulateDriverAdminChat.class)
                .when(classResolver).resolve("SimulateDriverAdminChat");
        when(scheduler.scheduleJob(any(JobDetail.class), any(Trigger.class)))
                .thenThrow(new SchedulerException("boom"));
        var job = new QuartzJob(
                "job1",
                "0 0 12 * * ?",
                "SimulateDriverAdminChat",
                "Run driver/admin chat"
        );

        var error = assertThrows(SimulationJobSchedulingException.class,
                () -> service.schedule(job));

        assertNotNull(error.getCause());
        verify(scheduler).unscheduleJob(TriggerKey.triggerKey("job1"));
        verify(scheduler).deleteJob(JobKey.jobKey("job1"));
    }

    @Test
    void scheduleWithInvalidClassCleansUp() throws SchedulerException {
        when(classResolver.resolve("MissingScenario"))
                .thenThrow(new InvalidSimulationJobException("Unknown scenario class: MissingScenario"));
        var job = new QuartzJob("job1", "0 0 12 * * ?", "MissingScenario", "desc");

        assertThrows(SimulationJobSchedulingException.class, () -> service.schedule(job));

        verify(scheduler, never()).scheduleJob(any(JobDetail.class), any(Trigger.class));
        verify(scheduler).unscheduleJob(TriggerKey.triggerKey("job1"));
        verify(scheduler).deleteJob(JobKey.jobKey("job1"));
    }

    @Test
    void stopTriggerUnschedulesAndDeletesJob() throws SchedulerException {
        service.stopTrigger("job1");

        verify(scheduler).unscheduleJob(TriggerKey.triggerKey("job1"));
        verify(scheduler).deleteJob(JobKey.jobKey("job1"));
    }

    @Test
    void stopTriggerFailureThrowsSchedulingException() throws SchedulerException {
        when(scheduler.unscheduleJob(TriggerKey.triggerKey("job1")))
                .thenThrow(new SchedulerException("boom"));

        assertThrows(SimulationJobSchedulingException.class, () -> service.stopTrigger("job1"));
    }
}
