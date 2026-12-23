package automation.testing.speedoh;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class SpeedohApplication {

    public static void main(String[] args) {
        SpringApplication.run(SpeedohApplication.class, args);
    }

}
