package za.co.speedoh.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record UpdateVehicleRequest(
        @NotBlank @Size(max = 191) String regNo,
        @Size(max = 191) String color,
        @NotNull Long carModelId,
        @NotNull Long driverId,
        Long packageTypeId,
        Boolean isActive,
        Boolean verified) {
}
