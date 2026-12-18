package za.co.speedoh.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record UpdateOrderRequest(
        Long driverId,
        @NotNull @Pattern(regexp = "pending|request|review|failed|successful") String status,
        @Size(max = 191) String note) {
}
