package za.co.speedoh.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

public record ClientOrderResponse(
        Long id,
        String code,
        String status,
        String deliveryStatus,
        BigDecimal total,
        String packageTypeName,
        LocalDate pickupDate,
        LocalTime pickupTime,
        LocalDate deliveryDate,
        LocalTime deliveryTime,
        LocalDateTime completedAt,
        LocalDateTime createdAt) {
}
