package za.co.speedoh.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Objects;

public record CreateClientOrderRequest(
        @NotNull Long packageTypeId,
        @NotNull Long deliveryZoneId,
        @NotNull @DecimalMin("0.01") @Digits(integer = 8, fraction = 2) BigDecimal weight,
        @DecimalMin("0.01") @Digits(integer = 8, fraction = 2) BigDecimal width,
        @DecimalMin("0.01") @Digits(integer = 8, fraction = 2) BigDecimal length,
        @DecimalMin("0.01") @Digits(integer = 8, fraction = 2) BigDecimal height,
        @NotNull LocalDate pickupDate,
        @NotNull LocalTime pickupTime,
        LocalDate deliveryDate,
        LocalTime deliveryTime,
        @NotBlank @Size(max = 191) String pickupContactName,
        @NotBlank @Size(max = 191) String pickupPhone,
        @NotBlank @Size(max = 191) String pickupAddress,
        @Size(max = 191) String pickupNote,
        @NotBlank @Size(max = 191) String deliveryContactName,
        @NotBlank @Size(max = 191) String deliveryPhone,
        @NotBlank @Size(max = 191) String deliveryAddress,
        @Size(max = 191) String deliveryNote,
        @Size(max = 191) String note) {

    @AssertTrue(message = "Invalid delivery schedule")
    public boolean isDeliveryScheduleValid() {
        if (Objects.isNull(deliveryDate) && Objects.isNull(deliveryTime)) {
            return true;
        }
        if (Objects.nonNull(deliveryTime) && Objects.isNull(deliveryDate)) {
            return false;
        }
        if (Objects.isNull(deliveryDate)) {
            return true;
        }
        if (Objects.nonNull(pickupDate) && deliveryDate.isBefore(pickupDate)) {
            return false;
        }
        if (Objects.nonNull(pickupDate)
                && deliveryDate.equals(pickupDate)
                && Objects.nonNull(deliveryTime)
                && Objects.nonNull(pickupTime)
                && deliveryTime.isBefore(pickupTime)) {
            return false;
        }
        return true;
    }
}
