package za.co.speedoh.mapper;

import za.co.speedoh.dto.DriverLocationResponse;
import za.co.speedoh.entity.DriverLocation;

public final class DriverLocationMapper {

    private DriverLocationMapper() {
    }

    public static DriverLocationResponse toResponse(DriverLocation driverLocation) {
        return new DriverLocationResponse(
                driverLocation.getDriverId(),
                driverLocation.getLatitude(),
                driverLocation.getLongitude(),
                driverLocation.getUpdatedAt()
        );
    }
}
