package za.co.speedoh.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * Chat configuration. Defaults match the chat contract (section 6) and can be
 * overridden in application.properties under the {@code chat.*} prefix.
 */
@ConfigurationProperties(prefix = "chat")
public record ChatProperties(Redis redis,
                             List<String> allowedOrigins,
                             int maxContentLength,
                             int historyLimit,
                             Duration presenceTtl,
                             Duration ticketTtl) {

    private static final String DEFAULT_REDIS_ADDRESS = "redis://127.0.0.1:6379";
    private static final List<String> DEFAULT_ALLOWED_ORIGINS = List.of(
            "http://localhost:4200",
            "http://localhost:4300"
    );
    private static final int DEFAULT_MAX_CONTENT_LENGTH = 2000;
    private static final int DEFAULT_HISTORY_LIMIT = 200;
    private static final Duration DEFAULT_PRESENCE_TTL = Duration.ofSeconds(60);
    private static final Duration DEFAULT_TICKET_TTL = Duration.ofSeconds(30);

    public ChatProperties {
        redis = Objects.isNull(redis) ? new Redis(null) : redis;
        allowedOrigins = normalizeOrigins(allowedOrigins);
        maxContentLength = maxContentLength == 0 ? DEFAULT_MAX_CONTENT_LENGTH : maxContentLength;
        historyLimit = historyLimit == 0 ? DEFAULT_HISTORY_LIMIT : historyLimit;
        presenceTtl = Objects.isNull(presenceTtl) ? DEFAULT_PRESENCE_TTL : presenceTtl;
        ticketTtl = Objects.isNull(ticketTtl) ? DEFAULT_TICKET_TTL : ticketTtl;
        requirePositive(maxContentLength, "chat.max-content-length");
        requirePositive(historyLimit, "chat.history-limit");
        requirePositive(presenceTtl, "chat.presence-ttl");
        requirePositive(ticketTtl, "chat.ticket-ttl");
    }

    public String redisAddress() {
        return redis.address();
    }

    public record Redis(String address) {

        public Redis {
            address = Objects.isNull(address) || address.isBlank()
                    ? DEFAULT_REDIS_ADDRESS
                    : address.trim();
        }
    }

    private static List<String> normalizeOrigins(List<String> origins) {
        if (Objects.isNull(origins) || origins.isEmpty()) {
            return DEFAULT_ALLOWED_ORIGINS;
        }
        var normalized = origins.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(origin -> !origin.isEmpty())
                .toList();
        if (normalized.isEmpty()) {
            return DEFAULT_ALLOWED_ORIGINS;
        }
        if (normalized.contains("*")) {
            throw new IllegalArgumentException("chat.allowed-origins must not contain '*'");
        }
        return List.copyOf(normalized);
    }

    private static void requirePositive(int value, String property) {
        if (value <= 0) {
            throw new IllegalArgumentException(property + " must be positive");
        }
    }

    private static void requirePositive(Duration value, String property) {
        if (value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(property + " must be positive");
        }
    }
}
