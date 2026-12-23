package za.co.speedoh.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.Objects;

@ConfigurationProperties(prefix = "automation")
public record AutomationProperties(String baseUrl,
                                  Duration connectTimeout,
                                  Duration readTimeout) {

    private static final String DEFAULT_BASE_URL = "http://localhost:8080";
    private static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(2);
    private static final Duration DEFAULT_READ_TIMEOUT = Duration.ofSeconds(10);

    public AutomationProperties {
        baseUrl = Objects.isNull(baseUrl) || baseUrl.isBlank()
                ? DEFAULT_BASE_URL
                : stripTrailingSlash(baseUrl.trim());
        connectTimeout = Objects.isNull(connectTimeout) ? DEFAULT_CONNECT_TIMEOUT : connectTimeout;
        readTimeout = Objects.isNull(readTimeout) ? DEFAULT_READ_TIMEOUT : readTimeout;
        requirePositive(connectTimeout, "automation.connect-timeout");
        requirePositive(readTimeout, "automation.read-timeout");
    }

    private static String stripTrailingSlash(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    private static void requirePositive(Duration value, String property) {
        if (value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(property + " must be positive");
        }
    }
}
