package za.co.speedoh.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.GeoPosition;
import org.redisson.api.GeoUnit;
import org.redisson.api.RGeo;
import org.redisson.api.RMap;
import org.redisson.api.RTopic;
import org.redisson.api.RedissonClient;
import org.redisson.api.geo.GeoSearchArgs;
import org.redisson.api.geo.GeoSearchParams;
import za.co.speedoh.config.FleetProperties;
import za.co.speedoh.entity.User;
import za.co.speedoh.exceptions.FleetStorageException;
import za.co.speedoh.fleet.model.FleetLocation;
import za.co.speedoh.fleet.model.FleetViewport;
import za.co.speedoh.repository.UserRepository;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FleetLocationServiceTest {

    private static final String GEO_KEY = "fleet:locations:geo";
    private static final String UPDATED_KEY = "fleet:locations:updated";
    private static final String EVENTS_TOPIC = "fleet:events";

    private final ObjectMapper objectMapper = JsonMapper.builder()
            .addModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .build();

    @Mock
    private RedissonClient redissonClient;

    @Mock
    private RGeo<String> geo;

    @Mock
    private RMap<String, String> updatedMap;

    @Mock
    private RTopic topic;

    @Mock
    private UserRepository userRepository;

    @Test
    void storeLocationWritesGeoHashAndPublishesLocationInOrder() throws Exception {
        var service = service(Duration.ofMinutes(2));
        when(redissonClient.<String>getGeo(GEO_KEY)).thenReturn(geo);
        when(redissonClient.<String, String>getMap(UPDATED_KEY)).thenReturn(updatedMap);
        when(redissonClient.getTopic(EVENTS_TOPIC)).thenReturn(topic);
        var updatedAt = Instant.parse("2026-12-19T20:00:30Z");

        service.storeLocation(2L, "Sipho Driver", -26.2041, 28.0473, updatedAt);

        InOrder order = inOrder(geo, updatedMap, topic);
        order.verify(geo).add(28.0473, -26.2041, "2");
        order.verify(updatedMap).put("2", updatedAt.toString());
        ArgumentCaptor<String> payloadCaptor = ArgumentCaptor.forClass(String.class);
        order.verify(topic).publish(payloadCaptor.capture());
        var frame = objectMapper.readTree(payloadCaptor.getValue());
        assertThat(frame.get("type").asText()).isEqualTo("LOCATION");
        var location = frame.get("location");
        assertThat(location.get("driverId").asLong()).isEqualTo(2L);
        assertThat(location.get("driverName").asText()).isEqualTo("Sipho Driver");
        assertThat(location.get("latitude").asDouble()).isEqualTo(-26.2041);
        assertThat(location.get("longitude").asDouble()).isEqualTo(28.0473);
        assertThat(location.get("updatedAt").asText()).isEqualTo("2026-12-19T20:00:30Z");
    }

    @Test
    void storeLocationPublishFailureThrowsAndCleansPartialEntries() {
        var service = service(Duration.ofMinutes(2));
        when(redissonClient.<String>getGeo(GEO_KEY)).thenReturn(geo);
        when(redissonClient.<String, String>getMap(UPDATED_KEY)).thenReturn(updatedMap);
        when(redissonClient.getTopic(EVENTS_TOPIC)).thenReturn(topic);
        when(topic.publish(anyString())).thenThrow(new IllegalStateException("redis down"));

        assertThatThrownBy(() -> service.storeLocation(
                2L,
                "Sipho Driver",
                -26.2041,
                28.0473,
                Instant.parse("2026-12-19T20:00:30Z")
        ))
                .isInstanceOf(FleetStorageException.class)
                .hasMessage("Unable to store fleet location");

        verify(geo).add(28.0473, -26.2041, "2");
        verify(updatedMap).put("2", "2026-12-19T20:00:30Z");
        verify(geo).remove("2");
        verify(updatedMap).remove("2");
    }

    @Test
    void storeLocationRedisWriteFailureThrowsFleetStorageException() {
        var service = service(Duration.ofMinutes(2));
        when(redissonClient.<String>getGeo(GEO_KEY)).thenReturn(geo);
        when(redissonClient.<String, String>getMap(UPDATED_KEY)).thenReturn(updatedMap);
        when(geo.add(28.0473, -26.2041, "2")).thenThrow(new IllegalStateException("redis down"));

        assertThatThrownBy(() -> service.storeLocation(
                2L,
                "Sipho Driver",
                -26.2041,
                28.0473,
                Instant.parse("2026-12-19T20:00:30Z")
        ))
                .isInstanceOf(FleetStorageException.class)
                .hasMessage("Unable to store fleet location");

        verify(geo).remove("2");
        verify(updatedMap).remove("2");
    }

    @Test
    void removeLocationRemovesKeysAndPublishesRemovedIdempotently() throws Exception {
        var service = service(Duration.ofMinutes(2));
        when(redissonClient.<String>getGeo(GEO_KEY)).thenReturn(geo);
        when(redissonClient.<String, String>getMap(UPDATED_KEY)).thenReturn(updatedMap);
        when(redissonClient.getTopic(EVENTS_TOPIC)).thenReturn(topic);
        when(geo.remove("2")).thenReturn(false);
        when(updatedMap.remove("2")).thenReturn(null);

        service.removeLocation(2L);
        service.removeLocation(2L);

        verify(geo, org.mockito.Mockito.times(2)).remove("2");
        verify(updatedMap, org.mockito.Mockito.times(2)).remove("2");
        ArgumentCaptor<String> payloadCaptor = ArgumentCaptor.forClass(String.class);
        verify(topic, org.mockito.Mockito.times(2)).publish(payloadCaptor.capture());
        var frame = objectMapper.readTree(payloadCaptor.getAllValues()
                .get(0));
        assertThat(frame.get("type").asText()).isEqualTo("REMOVED");
        assertThat(frame.get("driverId").asLong()).isEqualTo(2L);
    }

    @Test
    void removeLocationWrapsRedisFailures() {
        var service = service(Duration.ofMinutes(2));
        when(redissonClient.<String>getGeo(GEO_KEY)).thenReturn(geo);
        when(geo.remove("2")).thenThrow(new IllegalStateException("redis down"));

        assertThatThrownBy(() -> service.removeLocation(2L))
                .isInstanceOf(FleetStorageException.class)
                .hasMessage("Unable to remove fleet location");
    }

    @Test
    void findLocationsQueriesGeoEnrichesNamesExcludesMissingAndSoftDeletedAndSorts() throws Exception {
        var service = service(Duration.ofMinutes(2));
        var viewport = new FleetViewport(-26.2041, 28.0473, 15);
        var now = Instant.now();
        var freshTimestamp = now.minusSeconds(10)
                .toString();
        var positions = new LinkedHashMap<String, GeoPosition>();
        positions.put("3", new GeoPosition(28.05, -26.20));
        positions.put("2", new GeoPosition(28.0473, -26.2041));
        positions.put("4", new GeoPosition(28.05, -26.20));
        positions.put("9999", new GeoPosition(28.05, -26.20));
        var updatedValues = new HashMap<String, String>();
        updatedValues.put("3", freshTimestamp);
        updatedValues.put("2", freshTimestamp);
        updatedValues.put("4", freshTimestamp);
        updatedValues.put("9999", freshTimestamp);
        when(redissonClient.<String>getGeo(GEO_KEY)).thenReturn(geo);
        when(geo.searchWithPosition(any(GeoSearchArgs.class))).thenReturn(positions);
        when(redissonClient.<String, String>getMap(UPDATED_KEY)).thenReturn(updatedMap);
        when(updatedMap.getAll(anySet())).thenReturn(updatedValues);
        var userTwo = user(2L, "Thabo Mokoena", null);
        var userThree = user(3L, "Pieter van der Merwe", null);
        var softDeletedUser = user(4L, "Lerato Dlamini", LocalDateTime.now());
        when(userRepository.findAllById(anyIterable())).thenReturn(List.of(userThree, softDeletedUser, userTwo));

        var result = service.findLocationsInViewport(viewport);

        assertThat(result).extracting(FleetLocation::driverId)
                .containsExactly(2L, 3L);
        assertThat(result).extracting(FleetLocation::driverName)
                .containsExactly("Thabo Mokoena", "Pieter van der Merwe");
        assertThat(result.get(0)
                .latitude()).isEqualTo(-26.2041);
        assertThat(result.get(0)
                .longitude()).isEqualTo(28.0473);
        assertThat(result.get(0)
                .updatedAt()).isEqualTo(Instant.parse(freshTimestamp));
        assertThat(result.get(1)
                .latitude()).isEqualTo(-26.20);
        assertThat(result.get(1)
                .longitude()).isEqualTo(28.05);
        ArgumentCaptor<GeoSearchArgs> searchCaptor = ArgumentCaptor.forClass(GeoSearchArgs.class);
        verify(geo).searchWithPosition(searchCaptor.capture());
        var params = (GeoSearchParams) searchCaptor.getValue();
        assertThat(params.getLongitude()).isEqualTo(28.0473);
        assertThat(params.getLatitude()).isEqualTo(-26.2041);
        assertThat(params.getRadius()).isEqualTo(15);
        assertThat(params.getUnit()).isEqualTo(GeoUnit.KILOMETERS);
        verify(geo, never()).remove(anyString());
    }

    @Test
    void findLocationsExcludesAndPrunesMalformedAndMissingEntries() {
        var service = service(Duration.ofMinutes(2));
        var viewport = new FleetViewport(-26.2041, 28.0473, 15);
        var freshTimestamp = Instant.now()
                .minusSeconds(10)
                .toString();
        var positions = new LinkedHashMap<String, GeoPosition>();
        positions.put("bad", new GeoPosition(28.05, -26.20));
        positions.put("2", new GeoPosition(28.05, -26.20));
        positions.put("3", new GeoPosition(28.05, -26.20));
        positions.put("4", new GeoPosition(28.05, -26.20));
        var updatedValues = new HashMap<String, String>();
        updatedValues.put("bad", freshTimestamp);
        updatedValues.put("2", "not-an-instant");
        updatedValues.put("3", freshTimestamp);
        when(redissonClient.<String>getGeo(GEO_KEY)).thenReturn(geo);
        when(geo.searchWithPosition(any(GeoSearchArgs.class))).thenReturn(positions);
        when(redissonClient.<String, String>getMap(UPDATED_KEY)).thenReturn(updatedMap);
        when(updatedMap.getAll(anySet())).thenReturn(updatedValues);
        when(userRepository.findAllById(anyIterable())).thenReturn(List.of(user(3L, "Valid Driver", null)));

        var result = service.findLocationsInViewport(viewport);

        assertThat(result).extracting(FleetLocation::driverId)
                .containsExactly(3L);
        verify(geo).remove("bad");
        verify(updatedMap).remove("bad");
        verify(geo).remove("2");
        verify(updatedMap).remove("2");
        verify(geo).remove("4");
        verify(updatedMap).remove("4");
        verify(geo, never()).remove("3");
    }

    @Test
    void findLocationsExcludesAndPrunesEntriesOlderThanConfiguredStaleAfter() {
        var service = service(Duration.ofSeconds(30));
        var viewport = new FleetViewport(-26.2041, 28.0473, 15);
        var freshTimestamp = Instant.now()
                .minusSeconds(20)
                .toString();
        var staleTimestamp = Instant.now()
                .minusSeconds(40)
                .toString();
        var positions = new LinkedHashMap<String, GeoPosition>();
        positions.put("2", new GeoPosition(28.0473, -26.2041));
        positions.put("3", new GeoPosition(28.0473, -26.2041));
        var updatedValues = new HashMap<String, String>();
        updatedValues.put("2", freshTimestamp);
        updatedValues.put("3", staleTimestamp);
        when(redissonClient.<String>getGeo(GEO_KEY)).thenReturn(geo);
        when(geo.searchWithPosition(any(GeoSearchArgs.class))).thenReturn(positions);
        when(redissonClient.<String, String>getMap(UPDATED_KEY)).thenReturn(updatedMap);
        when(updatedMap.getAll(anySet())).thenReturn(updatedValues);
        when(userRepository.findAllById(anyIterable())).thenReturn(List.of(
                user(2L, "Fresh Driver", null),
                user(3L, "Stale Driver", null)
        ));

        var result = service.findLocationsInViewport(viewport);

        assertThat(result).extracting(FleetLocation::driverId)
                .containsExactly(2L);
        verify(geo).remove("3");
        verify(updatedMap).remove("3");
        verify(geo, never()).remove("2");
    }

    @Test
    void findLocationsDoesNotFailSnapshotWhenPruningFails() {
        var service = service(Duration.ofSeconds(30));
        var viewport = new FleetViewport(-26.2041, 28.0473, 15);
        var positions = new LinkedHashMap<String, GeoPosition>();
        positions.put("2", new GeoPosition(28.0473, -26.2041));
        positions.put("3", new GeoPosition(28.0473, -26.2041));
        var updatedValues = new HashMap<String, String>();
        updatedValues.put("2", Instant.now()
                .minusSeconds(10)
                .toString());
        updatedValues.put("3", Instant.now()
                .minusSeconds(40)
                .toString());
        when(redissonClient.<String>getGeo(GEO_KEY)).thenReturn(geo);
        when(geo.searchWithPosition(any(GeoSearchArgs.class))).thenReturn(positions);
        when(redissonClient.<String, String>getMap(UPDATED_KEY)).thenReturn(updatedMap);
        when(updatedMap.getAll(anySet())).thenReturn(updatedValues);
        when(userRepository.findAllById(anyIterable())).thenReturn(List.of(user(2L, "Fresh Driver", null)));
        doThrow(new IllegalStateException("prune failed")).when(geo)
                .remove("3");

        var result = service.findLocationsInViewport(viewport);

        assertThat(result).extracting(FleetLocation::driverId)
                .containsExactly(2L);
        verify(updatedMap).remove("3");
    }

    @Test
    void findLocationsReturnsEmptyWithoutUserLookupWhenNoPositions() {
        var service = service(Duration.ofMinutes(2));
        when(redissonClient.<String>getGeo(GEO_KEY)).thenReturn(geo);
        when(geo.searchWithPosition(any(GeoSearchArgs.class))).thenReturn(Map.of());

        var result = service.findLocationsInViewport(new FleetViewport(-26.2041, 28.0473, 15));

        assertThat(result).isEmpty();
        verifyNoInteractions(updatedMap, userRepository);
    }

    @Test
    void findLocationsWrapsRedisReadFailure() {
        var service = service(Duration.ofMinutes(2));
        when(redissonClient.<String>getGeo(GEO_KEY)).thenReturn(geo);
        when(geo.searchWithPosition(any(GeoSearchArgs.class)))
                .thenThrow(new IllegalStateException("redis down"));

        assertThatThrownBy(() -> service.findLocationsInViewport(new FleetViewport(-26.2041, 28.0473, 15)))
                .isInstanceOf(FleetStorageException.class)
                .hasMessage("Unable to read fleet locations");
    }

    @Test
    void findLocationsWrapsUserReadFailure() {
        var service = service(Duration.ofMinutes(2));
        var positions = new LinkedHashMap<String, GeoPosition>();
        positions.put("2", new GeoPosition(28.0473, -26.2041));
        var updatedValues = new HashMap<String, String>();
        updatedValues.put("2", Instant.now()
                .toString());
        when(redissonClient.<String>getGeo(GEO_KEY)).thenReturn(geo);
        when(geo.searchWithPosition(any(GeoSearchArgs.class))).thenReturn(positions);
        when(redissonClient.<String, String>getMap(UPDATED_KEY)).thenReturn(updatedMap);
        when(updatedMap.getAll(anySet())).thenReturn(updatedValues);
        when(userRepository.findAllById(anyIterable())).thenThrow(new IllegalStateException("db down"));

        assertThatThrownBy(() -> service.findLocationsInViewport(new FleetViewport(-26.2041, 28.0473, 15)))
                .isInstanceOf(FleetStorageException.class)
                .hasMessage("Unable to read fleet locations");
    }

    private FleetLocationService service(Duration staleAfter) {
        var properties = new FleetProperties(
                staleAfter,
                Duration.ofSeconds(30),
                50
        );
        return new FleetLocationService(redissonClient, objectMapper, properties, userRepository);
    }

    private User user(Long id, String name, LocalDateTime deletedAt) {
        var user = new User();
        user.setId(id);
        user.setName(name);
        user.setDeletedAt(deletedAt);
        return user;
    }
}
