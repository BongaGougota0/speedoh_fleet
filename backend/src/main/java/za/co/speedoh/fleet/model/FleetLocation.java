package za.co.speedoh.fleet.model;

import java.time.Instant;

public record FleetLocation(Long driverId,
                            String driverName,
                            double latitude,
                            double longitude,
                            Instant updatedAt) {
}
