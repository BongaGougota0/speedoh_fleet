package za.co.speedoh.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record OrderResponse(
        Long id,
        String code,
        String customerName,
        String status,
        BigDecimal total,
        String paymentMethodName,
        LocalDateTime createdAt,
        Long driverId,
        String driverName) {
}
