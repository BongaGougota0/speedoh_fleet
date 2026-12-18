package za.co.speedoh.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

public record OrderDetailResponse(
        Long id,
        String code,
        String customerName,
        String customerEmail,
        String customerPhone,
        String status,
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
        List<String> images) {
}
