package za.co.speedoh.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.redisson.api.GeoPosition;
import org.redisson.api.GeoUnit;
import org.redisson.api.RedissonClient;
import org.redisson.api.geo.GeoSearchArgs;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import za.co.speedoh.config.FleetProperties;
import za.co.speedoh.entity.User;
import za.co.speedoh.exceptions.FleetStorageException;
import za.co.speedoh.fleet.FleetKeys;
import za.co.speedoh.fleet.model.FleetLocation;
import za.co.speedoh.fleet.model.FleetViewport;
import za.co.speedoh.fleet.model.LocationFrame;
import za.co.speedoh.fleet.model.RemovedFrame;
import za.co.speedoh.repository.UserRepository;

import java.time.DateTimeException;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class FleetLocationService {

    private static final Logger log = LoggerFactory.getLogger(FleetLocationService.class);
    private static final double REDIS_GEO_MAX_LATITUDE = 85.05112878;

    private final RedissonClient redissonClient;
    private final ObjectMapper objectMapper;
    private final FleetProperties fleetProperties;
    private final UserRepository userRepository;

    public FleetLocationService(RedissonClient redissonClient,
                                ObjectMapper objectMapper,
                                FleetProperties fleetProperties,
                                UserRepository userRepository) {
        this.redissonClient = redissonClient;
        this.objectMapper = objectMapper;
        this.fleetProperties = fleetProperties;
        this.userRepository = userRepository;
    }

    public void storeLocation(Long driverId,
                              String driverName,
                              double latitude,
                              double longitude,
                              Instant updatedAt) {
        var member = String.valueOf(driverId);
        var location = new FleetLocation(
                driverId,
                driverName,
                latitude,
                longitude,
                updatedAt
        );
        try {
            redissonClient.<String>getGeo(FleetKeys.locationsGeo())
                    .add(longitude, clampGeoLatitude(latitude), member);
            redissonClient.<String, String>getMap(FleetKeys.locationsUpdated())
                    .put(member, updatedAt.toString());
            redissonClient.getTopic(FleetKeys.events())
                    .publish(serialize(LocationFrame.of(location)));
        } catch (RuntimeException ex) {
            log.error("Failed to store fleet location driverId={}", driverId, ex);
            removePartialEntriesQuietly(driverId, member);
            throw asStorageException(ex, "Unable to store fleet location");
        }
    }

    public void removeLocation(Long driverId) {
        var member = String.valueOf(driverId);
        try {
            redissonClient.<String>getGeo(FleetKeys.locationsGeo())
                    .remove(member);
            redissonClient.<String, String>getMap(FleetKeys.locationsUpdated())
                    .remove(member);
            redissonClient.getTopic(FleetKeys.events())
                    .publish(serialize(RemovedFrame.of(driverId)));
        } catch (RuntimeException ex) {
            log.error("Failed to remove fleet location driverId={}", driverId, ex);
            throw asStorageException(ex, "Unable to remove fleet location");
        }
    }

    public List<FleetLocation> findLocationsInViewport(FleetViewport viewport) {
        try {
            var positions = redissonClient.<String>getGeo(FleetKeys.locationsGeo())
                    .searchWithPosition(
                            GeoSearchArgs.from(viewport.longitude(), viewport.latitude())
                                    .radius(viewport.radiusKm(), GeoUnit.KILOMETERS)
                    );
            if (positions.isEmpty()) {
                return List.of();
            }
            var updatedValues = redissonClient.<String, String>getMap(FleetKeys.locationsUpdated())
                    .getAll(positions.keySet());
            var staleCutoff = Instant.now()
                    .minus(fleetProperties.staleAfter());
            var parsedLocations = positions.entrySet()
                    .stream()
                    .map(entry -> parseLocation(
                            entry.getKey(),
                            entry.getValue(),
                            updatedValues.get(entry.getKey()),
                            staleCutoff
                    ))
                    .toList();
            pruneEntriesQuietly(parsedLocations.stream()
                    .filter(parsed -> parsed.driver()
                            .isEmpty())
                    .map(ParsedLocation::member)
                    .collect(Collectors.toSet()));
            var locatedDrivers = parsedLocations.stream()
                    .map(ParsedLocation::driver)
                    .flatMap(Optional::stream)
                    .toList();
            if (locatedDrivers.isEmpty()) {
                return List.of();
            }
            var driverIds = locatedDrivers.stream()
                    .map(LocatedDriver::driverId)
                    .collect(Collectors.toSet());
            var driverNames = userRepository.findAllById(driverIds)
                    .stream()
                    .filter(user -> Objects.isNull(user.getDeletedAt()))
                    .collect(Collectors.toMap(User::getId, User::getName));
            return locatedDrivers.stream()
                    .filter(driver -> driverNames.containsKey(driver.driverId()))
                    .map(driver -> new FleetLocation(
                            driver.driverId(),
                            driverNames.get(driver.driverId()),
                            driver.position()
                                    .getLatitude(),
                            driver.position()
                                    .getLongitude(),
                            driver.updatedAt()
                    ))
                    .sorted(Comparator.comparing(FleetLocation::driverId))
                    .toList();
        } catch (RuntimeException ex) {
            log.error("Failed to read fleet locations", ex);
            throw asStorageException(ex, "Unable to read fleet locations");
        }
    }

    private ParsedLocation parseLocation(String member,
                                         GeoPosition position,
                                         String updatedValue,
                                         Instant staleCutoff) {
        var driverId = parseDriverId(member);
        var updatedAt = parseUpdatedAt(updatedValue);
        if (driverId.isEmpty() || updatedAt.isEmpty() || updatedAt.get()
                .isBefore(staleCutoff)) {
            return new ParsedLocation(member, Optional.empty());
        }
        var driver = new LocatedDriver(
                driverId.get(),
                position,
                updatedAt.get()
        );
        return new ParsedLocation(member, Optional.of(driver));
    }

    private Optional<Long> parseDriverId(String member) {
        if (Objects.isNull(member) || member.isBlank()) {
            return Optional.empty();
        }
        try {
            var driverId = Long.valueOf(member);
            if (driverId <= 0) {
                return Optional.empty();
            }
            return Optional.of(driverId);
        } catch (NumberFormatException ex) {
            return Optional.empty();
        }
    }

    private Optional<Instant> parseUpdatedAt(String value) {
        if (Objects.isNull(value) || value.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(Instant.parse(value));
        } catch (DateTimeException ex) {
            return Optional.empty();
        }
    }

    private void pruneEntriesQuietly(Set<String> members) {
        members.forEach(member -> {
            try {
                redissonClient.<String>getGeo(FleetKeys.locationsGeo())
                        .remove(member);
            } catch (RuntimeException ex) {
                log.warn("Failed to prune stale fleet location geo member={}", member, ex);
            }
            try {
                redissonClient.<String, String>getMap(FleetKeys.locationsUpdated())
                        .remove(member);
            } catch (RuntimeException ex) {
                log.warn("Failed to prune stale fleet location timestamp member={}", member, ex);
            }
        });
    }

    private void removePartialEntriesQuietly(Long driverId, String member) {
        try {
            redissonClient.<String>getGeo(FleetKeys.locationsGeo())
                    .remove(member);
        } catch (RuntimeException ex) {
            log.warn("Failed to clean up fleet location geo entry driverId={}", driverId, ex);
        }
        try {
            redissonClient.<String, String>getMap(FleetKeys.locationsUpdated())
                    .remove(member);
        } catch (RuntimeException ex) {
            log.warn("Failed to clean up fleet location timestamp driverId={}", driverId, ex);
        }
    }

    private double clampGeoLatitude(double latitude) {
        return Math.max(-REDIS_GEO_MAX_LATITUDE, Math.min(REDIS_GEO_MAX_LATITUDE, latitude));
    }

    private String serialize(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new FleetStorageException("Unable to serialize fleet event", ex);
        }
    }

    private FleetStorageException asStorageException(RuntimeException ex, String message) {
        if (ex instanceof FleetStorageException storageException) {
            return storageException;
        }
        return new FleetStorageException(message, ex);
    }

    private record ParsedLocation(String member,
                                  Optional<LocatedDriver> driver) {
    }

    private record LocatedDriver(Long driverId,
                                 GeoPosition position,
                                 Instant updatedAt) {
    }
}
