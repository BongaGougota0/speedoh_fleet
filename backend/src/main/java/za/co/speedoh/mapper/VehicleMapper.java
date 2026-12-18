package za.co.speedoh.mapper;

import za.co.speedoh.dto.VehicleResponse;
import za.co.speedoh.entity.CarModel;
import za.co.speedoh.entity.PackageType;
import za.co.speedoh.entity.User;
import za.co.speedoh.entity.Vehicle;

import java.util.List;
import java.util.Objects;

public final class VehicleMapper {

    private VehicleMapper() {
    }

    public static VehicleResponse toResponse(Vehicle vehicle) {
        var carModel = vehicle.getCarModel();
        var carMake = carModel.getCarMake();
        var driver = vehicle.getDriver();
        var packageType = vehicle.getPackageType();
        return new VehicleResponse(
                vehicle.getId(),
                vehicle.getRegNo(),
                vehicle.getColor(),
                vehicle.isActive(),
                vehicle.isVerified(),
                carModel.getId(),
                carModel.getName(),
                carMake.getId(),
                carMake.getName(),
                driver.getId(),
                driver.getName(),
                Objects.isNull(packageType) ? null : packageType.getId(),
                Objects.isNull(packageType) ? null : packageType.getName(),
                vehicle.getCreatedAt(),
                vehicle.getUpdatedAt(),
                List.of()
        );
    }

    public static Vehicle toEntity(String regNo,
                                   String color,
                                   boolean active,
                                   boolean verified,
                                   CarModel carModel,
                                   User driver,
                                   PackageType packageType) {
        var vehicle = new Vehicle();
        vehicle.setRegNo(regNo);
        vehicle.setColor(color);
        vehicle.setActive(active);
        vehicle.setVerified(verified);
        vehicle.setCarModel(carModel);
        vehicle.setDriver(driver);
        vehicle.setPackageType(packageType);
        return vehicle;
    }

    public static void applyUpdate(Vehicle vehicle,
                                   String regNo,
                                   String color,
                                   boolean active,
                                   boolean verified,
                                   CarModel carModel,
                                   User driver,
                                   PackageType packageType) {
        vehicle.setRegNo(regNo);
        vehicle.setColor(color);
        vehicle.setActive(active);
        vehicle.setVerified(verified);
        vehicle.setCarModel(carModel);
        vehicle.setDriver(driver);
        vehicle.setPackageType(packageType);
    }
}
