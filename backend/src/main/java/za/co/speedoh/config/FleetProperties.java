package za.co.speedoh.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.Objects;

@ConfigurationProperties(prefix = "fleet")
public record FleetProperties(Duration staleAfter,
                              Duration ticketTtl,
                              double maxRadiusKm) {

    private static final Duration DEFAULT_STALE_AFTER = Duration.ofMinutes(2);
    private static final Duration DEFAULT_TICKET_TTL = Duration.ofSeconds(30);
    private static final double DEFAULT_MAX_RADIUS_KM = 50;

    public FleetProperties {
        staleAfter = Objects.isNull(staleAfter) ? DEFAULT_STALE_AFTER : staleAfter;
        ticketTtl = Objects.isNull(ticketTtl) ? DEFAULT_TICKET_TTL : ticketTtl;
        maxRadiusKm = maxRadiusKm == 0 ? DEFAULT_MAX_RADIUS_KM : maxRadiusKm;
        requirePositive(staleAfter, "fleet.stale-after");
        requirePositive(ticketTtl, "fleet.ticket-ttl");
        if (maxRadiusKm <= 0) {
            throw new IllegalArgumentException("fleet.max-radius-km must be positive");
        }
    }

    private static void requirePositive(Duration value, String property) {
        if (value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(property + " must be positive");
        }
    }
}
