package za.co.speedoh.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record DriverResponse(
        Long id,
        String code,
        String name,
        String email,
        String phone,
        String countryCode,
        BigDecimal commission,
        boolean isActive,
        boolean isOnline,
        String language,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
