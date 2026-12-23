package automation.testing.speedoh.config;

import org.quartz.Job;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.quartz.spi.JobFactory;
import org.quartz.spi.TriggerFiredBundle;
import org.springframework.beans.BeansException;
import org.springframework.context.ApplicationContext;

public class SpringJobFactory implements JobFactory {

    private final ApplicationContext applicationContext;

    public SpringJobFactory(ApplicationContext applicationContext) {
        this.applicationContext = applicationContext;
    }

    @Override
    public Job newJob(TriggerFiredBundle bundle, Scheduler scheduler) throws SchedulerException {
        try {
            var jobClass = bundle.getJobDetail().getJobClass().asSubclass(Job.class);
            return applicationContext.getAutowireCapableBeanFactory().createBean(jobClass);
        } catch (BeansException ex) {
            throw new SchedulerException("Unable to instantiate Quartz job " + bundle.getJobDetail().getKey(), ex);
        }
    }
}
