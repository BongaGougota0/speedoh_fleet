package automation.testing.speedoh.config;

import automation.testing.speedoh.quartz.SimulateDriverAdminChat;
import automation.testing.speedoh.service.SimulationRunService;
import org.junit.jupiter.api.Test;
import org.quartz.Job;
import org.quartz.JobBuilder;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.spi.TriggerFiredBundle;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SpringJobFactoryTest {

    @Test
    void createsConstructorInjectedJob() throws Exception {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.register(SimulationFrameworkConfig.class);
            context.registerBean(SimulationRunService.class, () -> mock(SimulationRunService.class));
            context.refresh();

            var detail = JobBuilder.newJob(SimulateDriverAdminChat.class)
                    .withIdentity(JobKey.jobKey("spring-job-factory-test"))
                    .build();
            var bundle = mock(TriggerFiredBundle.class);
            when(bundle.getJobDetail()).thenReturn(detail);

            var factory = new SpringJobFactory(context);
            Job job = factory.newJob(bundle, mock(Scheduler.class));

            assertThat(job).isInstanceOf(SimulateDriverAdminChat.class);
        }
    }
}
