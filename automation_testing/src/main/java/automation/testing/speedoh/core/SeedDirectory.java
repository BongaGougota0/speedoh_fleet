package automation.testing.speedoh.core;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public final class SeedDirectory {

    public static final String ADMIN_EMAIL = "admin@speedoh.co.za";

    public static final Map<String, String> DISPLAY_NAMES = Map.of(
            ADMIN_EMAIL, "Admin Account",
            "thabo.mokoena@speedoh.co.za", "Thabo Mokoena",
            "pieter.vandermerwe@speedoh.co.za", "Pieter van der Merwe",
            "lerato.dlamini@speedoh.co.za", "Lerato Dlamini"
    );

    // Verified against V3__seed_demo_data.sql and the running speedoh DB.
    public static final List<OrderAssignment> ORDERS = List.of(
            new OrderAssignment("SH0001", 1L, "thabo.mokoena@speedoh.co.za"),
            new OrderAssignment("SH0002", 2L, "pieter.vandermerwe@speedoh.co.za"),
            new OrderAssignment("SH0003", 3L, "lerato.dlamini@speedoh.co.za"),
            new OrderAssignment("SH0005", 5L, "pieter.vandermerwe@speedoh.co.za")
    );

    private SeedDirectory() {
    }

    public static Optional<OrderAssignment> firstOrderForDriver(String email) {
        if (Objects.isNull(email) || email.isBlank()) {
            return Optional.empty();
        }
        var normalized = email.trim().toLowerCase(Locale.ROOT);
        return ORDERS.stream()
                .filter(order -> order.driverEmail().equalsIgnoreCase(normalized))
                .findFirst();
    }

    public static Optional<String> displayName(String email) {
        if (Objects.isNull(email) || email.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(DISPLAY_NAMES.get(email.trim().toLowerCase(Locale.ROOT)));
    }

    public record OrderAssignment(String code,
                                  Long id,
                                  String driverEmail) {
    }
}
