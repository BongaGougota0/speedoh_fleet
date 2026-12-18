package za.co.speedoh.dto;

import java.time.LocalDateTime;
import java.util.List;

public record VehicleResponse(
        Long id,
        String regNo,
        String color,
        boolean isActive,
        boolean verified,
        Long carModelId,
        String carModelName,
        Long carMakeId,
        String carMakeName,
        Long driverId,
        String driverName,
        Long packageTypeId,
        String packageTypeName,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        List<String> images) {
}
