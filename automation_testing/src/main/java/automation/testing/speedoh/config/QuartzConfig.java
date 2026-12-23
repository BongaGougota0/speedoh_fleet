package automation.testing.speedoh.config;

import org.springframework.boot.quartz.autoconfigure.SchedulerFactoryBeanCustomizer;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class QuartzConfig {

    @Bean
    public SpringJobFactory springJobFactory(ApplicationContext applicationContext) {
        return new SpringJobFactory(applicationContext);
    }

    @Bean
    public SchedulerFactoryBeanCustomizer quartzJobFactoryCustomizer(SpringJobFactory jobFactory) {
        return schedulerFactoryBean -> schedulerFactoryBean.setJobFactory(jobFactory);
    }
}
