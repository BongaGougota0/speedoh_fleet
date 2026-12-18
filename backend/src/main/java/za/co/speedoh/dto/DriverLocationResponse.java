package za.co.speedoh.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record DriverLocationResponse(
        Long driverId,
        BigDecimal latitude,
        BigDecimal longitude,
        LocalDateTime updatedAt) {
}
