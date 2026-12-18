package za.co.speedoh.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Objects;

public record ClientOrderDetailResponse(
        Long id,
        String code,
        String status,
        String deliveryStatus,
        Long packageTypeId,
        String packageTypeName,
        String paymentMethodName,
        BigDecimal subTotal,
        BigDecimal discount,
        BigDecimal deliveryFee,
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
        StopDetailResponse pickupStop,
        StopDetailResponse deliveryStop,
        List<String> images,
        LocalDateTime completedAt,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    public ClientOrderDetailResponse {
        images = Objects.isNull(images) ? List.of() : List.copyOf(images);
    }
}
