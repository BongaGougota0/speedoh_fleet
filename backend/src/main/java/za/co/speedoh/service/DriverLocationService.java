package za.co.speedoh.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import za.co.speedoh.dto.DriverLocationRequest;
import za.co.speedoh.dto.DriverLocationResponse;
import za.co.speedoh.entity.DriverLocation;
import za.co.speedoh.exceptions.ResourceNotFoundException;
import za.co.speedoh.mapper.DriverLocationMapper;
import za.co.speedoh.repository.DriverLocationRepository;
import za.co.speedoh.repository.UserRepository;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

@Service
public class DriverLocationService {

    private final UserRepository userRepository;
    private final DriverLocationRepository driverLocationRepository;
    private final FleetLocationService fleetLocationService;

    public DriverLocationService(UserRepository userRepository,
                                 DriverLocationRepository driverLocationRepository,
                                 FleetLocationService fleetLocationService) {
        this.userRepository = userRepository;
        this.driverLocationRepository = driverLocationRepository;
        this.fleetLocationService = fleetLocationService;
    }

    @Transactional
    public DriverLocationResponse update(Long driverId, DriverLocationRequest request) {
        var driver = userRepository.findById(driverId)
                .orElseThrow(() -> new ResourceNotFoundException("Driver", driverId));
        var driverLocation = driverLocationRepository.findById(driverId)
                .orElseGet(() -> createDriverLocation(driverId));
        var updatedAt = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
        driverLocation.setLatitude(request.latitude());
        driverLocation.setLongitude(request.longitude());
        driverLocation.setUpdatedAt(updatedAt);
        var savedLocation = driverLocationRepository.saveAndFlush(driverLocation);
        driver.setOnline(true);
        userRepository.saveAndFlush(driver);
        var updatedAtInstant = updatedAt.atZone(ZoneId.systemDefault())
                .toInstant();
        fleetLocationService.storeLocation(
                driverId,
                driver.getName(),
                request.latitude()
                        .doubleValue(),
                request.longitude()
                        .doubleValue(),
                updatedAtInstant
        );
        return DriverLocationMapper.toResponse(savedLocation);
    }

    @Transactional
    public void delete(Long driverId) {
        userRepository.findById(driverId)
                .ifPresent(driver -> {
                    driver.setOnline(false);
                    userRepository.saveAndFlush(driver);
                });
        var existingLocation = driverLocationRepository.findById(driverId);
        if (existingLocation.isPresent()) {
            driverLocationRepository.delete(existingLocation.get());
            driverLocationRepository.flush();
        }
        fleetLocationService.removeLocation(driverId);
    }

    private DriverLocation createDriverLocation(Long driverId) {
        var driverLocation = new DriverLocation();
        driverLocation.setDriverId(driverId);
        return driverLocation;
    }
}
