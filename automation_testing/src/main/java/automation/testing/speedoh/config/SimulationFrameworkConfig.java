package automation.testing.speedoh.config;

import automation.testing.speedoh.core.SimulationRunner;
import automation.testing.speedoh.core.TestUserProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;

@Configuration
public class SimulationFrameworkConfig {

    @Bean
    public SimulationConfig simulationConfig() throws IOException {
        return SimulationConfig.load();
    }

    @Bean
    public TestUserProvider testUserProvider(SimulationConfig simulationConfig) {
        return new TestUserProvider(simulationConfig);
    }

    @Bean
    public SimulationRunner simulationRunner(SimulationConfig simulationConfig) {
        return new SimulationRunner(simulationConfig);
    }
}
