package za.co.speedoh.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import za.co.speedoh.dto.DriverLocationRequest;
import za.co.speedoh.entity.DriverLocation;
import za.co.speedoh.entity.User;
import za.co.speedoh.exceptions.FleetStorageException;
import za.co.speedoh.repository.DriverLocationRepository;
import za.co.speedoh.repository.UserRepository;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DriverLocationServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private DriverLocationRepository driverLocationRepository;

    @Mock
    private FleetLocationService fleetLocationService;

    @Test
    void updatePersistsLocationAndOnlineFlagBeforeRedisCallWithMatchingInstant() {
        var service = service();
        var driver = driver(2L, "Thabo Mokoena");
        var existing = new DriverLocation();
        existing.setDriverId(2L);
        when(userRepository.findById(2L)).thenReturn(Optional.of(driver));
        when(driverLocationRepository.findById(2L)).thenReturn(Optional.of(existing));
        when(driverLocationRepository.saveAndFlush(any(DriverLocation.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        var request = new DriverLocationRequest(
                new BigDecimal("-26.2041"),
                new BigDecimal("28.0473")
        );

        var response = service.update(2L, request);

        InOrder order = inOrder(driverLocationRepository, userRepository, fleetLocationService);
        order.verify(driverLocationRepository)
                .saveAndFlush(existing);
        order.verify(userRepository)
                .saveAndFlush(driver);
        ArgumentCaptor<Instant> instantCaptor = ArgumentCaptor.forClass(Instant.class);
        order.verify(fleetLocationService)
                .storeLocation(
                        eq(2L),
                        eq("Thabo Mokoena"),
                        eq(-26.2041),
                        eq(28.0473),
                        instantCaptor.capture()
                );
        assertThat(driver.isOnline()).isTrue();
        assertThat(existing.getLatitude()).isEqualByComparingTo("-26.2041");
        assertThat(existing.getLongitude()).isEqualByComparingTo("28.0473");
        assertThat(existing.getUpdatedAt()).isNotNull();
        assertThat(response.driverId()).isEqualTo(2L);
        assertThat(response.latitude()).isEqualByComparingTo("-26.2041");
        assertThat(response.longitude()).isEqualByComparingTo("28.0473");
        assertThat(response.updatedAt()).isEqualTo(existing.getUpdatedAt());
        assertThat(LocalDateTime.ofInstant(instantCaptor.getValue(), ZoneId.systemDefault()))
                .isEqualTo(existing.getUpdatedAt());
    }

    @Test
    void updatePropagatesFleetStorageException() {
        var service = service();
        var driver = driver(2L, "Thabo Mokoena");
        var existing = new DriverLocation();
        existing.setDriverId(2L);
        when(userRepository.findById(2L)).thenReturn(Optional.of(driver));
        when(driverLocationRepository.findById(2L)).thenReturn(Optional.of(existing));
        when(driverLocationRepository.saveAndFlush(any(DriverLocation.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        doThrow(new FleetStorageException("redis down"))
                .when(fleetLocationService)
                .storeLocation(
                        anyLong(),
                        anyString(),
                        anyDouble(),
                        anyDouble(),
                        any(Instant.class)
                );

        assertThatThrownBy(() -> service.update(
                2L,
                new DriverLocationRequest(new BigDecimal("-26.2041"), new BigDecimal("28.0473"))
        ))
                .isInstanceOf(FleetStorageException.class)
                .hasMessage("redis down");
        verify(driverLocationRepository).saveAndFlush(existing);
        verify(userRepository).saveAndFlush(driver);
    }

    @Test
    void deleteFlushesOfflineAndDeletedRowBeforeRedisRemoval() {
        var service = service();
        var driver = driver(2L, "Thabo Mokoena");
        var existing = new DriverLocation();
        existing.setDriverId(2L);
        when(userRepository.findById(2L)).thenReturn(Optional.of(driver));
        when(driverLocationRepository.findById(2L)).thenReturn(Optional.of(existing));

        service.delete(2L);

        InOrder order = inOrder(userRepository, driverLocationRepository, fleetLocationService);
        order.verify(userRepository)
                .saveAndFlush(driver);
        order.verify(driverLocationRepository)
                .delete(existing);
        order.verify(driverLocationRepository)
                .flush();
        order.verify(fleetLocationService)
                .removeLocation(2L);
        assertThat(driver.isOnline()).isFalse();
    }

    @Test
    void deleteStillRemovesRedisLocationWhenNoRowExists() {
        var service = service();
        var driver = driver(2L, "Thabo Mokoena");
        when(userRepository.findById(2L)).thenReturn(Optional.of(driver));
        when(driverLocationRepository.findById(2L)).thenReturn(Optional.empty());

        service.delete(2L);

        verify(userRepository).saveAndFlush(driver);
        verify(driverLocationRepository, never()).delete(any());
        verify(driverLocationRepository, never()).flush();
        verify(fleetLocationService).removeLocation(2L);
        assertThat(driver.isOnline()).isFalse();
    }

    @Test
    void deletePropagatesFleetStorageException() {
        var service = service();
        var driver = driver(2L, "Thabo Mokoena");
        when(userRepository.findById(2L)).thenReturn(Optional.of(driver));
        when(driverLocationRepository.findById(2L)).thenReturn(Optional.empty());
        doThrow(new FleetStorageException("redis down"))
                .when(fleetLocationService)
                .removeLocation(2L);

        assertThatThrownBy(() -> service.delete(2L))
                .isInstanceOf(FleetStorageException.class)
                .hasMessage("redis down");
        verify(userRepository).saveAndFlush(driver);
    }

    private DriverLocationService service() {
        return new DriverLocationService(
                userRepository,
                driverLocationRepository,
                fleetLocationService
        );
    }

    private User driver(Long id, String name) {
        var driver = new User();
        driver.setId(id);
        driver.setName(name);
        return driver;
    }
}
