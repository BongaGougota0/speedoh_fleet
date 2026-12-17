package za.co.speedoh.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;
import java.util.Objects;

@ConfigurationProperties(prefix = "app.cors")
public record CorsProperties(List<String> allowedOrigins) {

    public CorsProperties {
        allowedOrigins = Objects.isNull(allowedOrigins) ? List.of() : List.copyOf(allowedOrigins);
    }
}
