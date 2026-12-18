package za.co.speedoh.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Objects;

public record OrderDetailResponse(
        Long id,
        String code,
        String customerName,
        String customerEmail,
        String customerPhone,
        String status,
        String deliveryStatus,
        Long driverId,
        String driverName,
        Long packageTypeId,
        String packageTypeName,
        String paymentMethodName,
        BigDecimal subTotal,
        BigDecimal discount,
        BigDecimal deliveryFee,
        BigDecimal commission,
        BigDecimal total,
        LocalDate pickupDate,
        LocalTime pickupTime,
        LocalDate deliveryDate,
        LocalTime deliveryTime,
        BigDecimal weight,
        BigDecimal width,
        BigDecimal length,
        BigDecimal height,
        boolean payer,
        String note,
        String reason,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        LocalDateTime completedAt,
        StopDetailResponse pickupStop,
        StopDetailResponse deliveryStop,
        List<String> images) {

    public OrderDetailResponse {
        images = Objects.isNull(images) ? List.of() : List.copyOf(images);
    }
}
