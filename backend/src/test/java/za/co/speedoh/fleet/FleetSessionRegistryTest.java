package za.co.speedoh.fleet;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RTopic;
import org.redisson.api.RedissonClient;
import org.redisson.api.listener.MessageListener;
import za.co.speedoh.exceptions.FleetStorageException;
import za.co.speedoh.fleet.model.FleetLocation;
import za.co.speedoh.fleet.model.FleetViewport;
import za.co.speedoh.fleet.model.LocationFrame;
import za.co.speedoh.fleet.model.RemovedFrame;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FleetSessionRegistryTest {

    private static final String EVENTS_TOPIC = "fleet:events";
    private static final FleetViewport JOHANNESBURG = new FleetViewport(-26.2041, 28.0473, 15);
    private static final FleetViewport CAPE_TOWN = new FleetViewport(-33.9249, 18.4241, 15);

    private final ObjectMapper objectMapper = JsonMapper.builder()
            .addModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .build();

    @Mock
    private RedissonClient redissonClient;

    @Mock
    private RTopic topic;

    private FleetSessionRegistry registry;

    @BeforeEach
    void setUp() {
        registry = new FleetSessionRegistry(redissonClient, objectMapper);
    }

    @Test
    @SuppressWarnings("unchecked")
    void registersOneListenerPerInstanceRegardlessOfSessionCount() {
        when(redissonClient.getTopic(EVENTS_TOPIC)).thenReturn(topic);
        when(topic.addListener(eq(String.class), any())).thenReturn(11);

        registry.register(new StubWebSocketSession("s1"), "1", session -> {
        });
        registry.register(new StubWebSocketSession("s2"), "2", session -> {
        });
        registry.register(new StubWebSocketSession("s3"), "3", session -> {
        });

        verify(redissonClient, times(1)).getTopic(EVENTS_TOPIC);
        verify(topic, times(1)).addListener(eq(String.class), any());
        assertThat(registry.localSessionCount()).isEqualTo(3);
    }

    @Test
    @SuppressWarnings("unchecked")
    void removesListenerWhenLastSessionLeavesAndResubscribesLater() {
        when(redissonClient.getTopic(EVENTS_TOPIC)).thenReturn(topic);
        when(topic.addListener(eq(String.class), any())).thenReturn(11);
        var sessionOne = registry.register(new StubWebSocketSession("s1"), "1", session -> {
        });
        var sessionTwo = registry.register(new StubWebSocketSession("s2"), "2", session -> {
        });

        registry.removeSession(sessionOne);
        verify(topic, never()).removeListener(any(Integer[].class));
        assertThat(registry.localSessionCount()).isEqualTo(1);

        registry.removeSession(sessionTwo);
        verify(topic).removeListener(11);
        assertThat(registry.localSessionCount()).isZero();

        registry.register(new StubWebSocketSession("s3"), "3", session -> {
        });
        verify(topic, times(2)).addListener(eq(String.class), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void listenerRemovalFailureDoesNotBlockCleanup() {
        when(redissonClient.getTopic(EVENTS_TOPIC)).thenReturn(topic);
        when(topic.addListener(eq(String.class), any())).thenReturn(11);
        doThrow(new IllegalStateException("remove failed")).when(topic)
                .removeListener(11);
        var session = registry.register(new StubWebSocketSession("s1"), "1", failed -> {
        });

        registry.removeSession(session);

        assertThat(registry.localSessionCount()).isZero();
        verify(topic).removeListener(11);
    }

    @Test
    @SuppressWarnings("unchecked")
    void ignoresMalformedTopicEventsAndFansOutValidLocationEvents() throws Exception {
        when(redissonClient.getTopic(EVENTS_TOPIC)).thenReturn(topic);
        when(topic.addListener(eq(String.class), any())).thenReturn(11);
        var stubSession = new StubWebSocketSession("s1");
        var fleetSession = registry.register(stubSession, "1", session -> {
        });
        fleetSession.applySnapshot(JOHANNESBURG, Set.of(), "{\"type\":\"SNAPSHOT\",\"locations\":[]}");
        stubSession.clearSentPayloads();
        var listener = captureListener();

        var malformed = List.of(
                "{not json",
                "[]",
                "{}",
                "{\"type\":\"UNKNOWN\"}",
                "{\"type\":\"LOCATION\"}",
                "{\"type\":\"LOCATION\",\"location\":{}}",
                "{\"type\":\"LOCATION\",\"location\":{\"driverId\":0,\"driverName\":\"X\","
                        + "\"latitude\":-26.2041,\"longitude\":28.0473,\"updatedAt\":\"2026-12-19T20:00:00Z\"}}",
                "{\"type\":\"LOCATION\",\"location\":{\"driverId\":2,\"driverName\":\"  \","
                        + "\"latitude\":-26.2041,\"longitude\":28.0473,\"updatedAt\":\"2026-12-19T20:00:00Z\"}}",
                "{\"type\":\"LOCATION\",\"location\":{\"driverId\":2,\"driverName\":\"X\","
                        + "\"latitude\":91,\"longitude\":28.0473,\"updatedAt\":\"2026-12-19T20:00:00Z\"}}",
                "{\"type\":\"LOCATION\",\"location\":{\"driverId\":2,\"driverName\":\"X\","
                        + "\"latitude\":-26.2041,\"longitude\":28.0473,\"updatedAt\":\"bad\"}}",
                "{\"type\":\"REMOVED\"}",
                "{\"type\":\"REMOVED\",\"driverId\":\"2\"}",
                "{\"type\":\"REMOVED\",\"driverId\":-1}"
        );
        malformed.forEach(payload -> listener.onMessage(EVENTS_TOPIC, payload));

        assertThat(stubSession.sentPayloads()).isEmpty();

        var location = new FleetLocation(
                2L,
                "Thabo Mokoena",
                -26.2041,
                28.0473,
                Instant.parse("2026-12-19T20:00:00Z")
        );
        var locationJson = objectMapper.writeValueAsString(LocationFrame.of(location));
        listener.onMessage(EVENTS_TOPIC, locationJson);

        assertThat(stubSession.sentPayloads()).containsExactly(locationJson);
    }

    @Test
    @SuppressWarnings("unchecked")
    void locationFanOutRespectsEachViewportRadiusAndEnterLeave() throws Exception {
        when(redissonClient.getTopic(EVENTS_TOPIC)).thenReturn(topic);
        when(topic.addListener(eq(String.class), any())).thenReturn(11);
        var nearStub = new StubWebSocketSession("near");
        var farStub = new StubWebSocketSession("far");
        var noViewportStub = new StubWebSocketSession("no-viewport");
        var nearSession = registry.register(nearStub, "1", session -> {
        });
        var farSession = registry.register(farStub, "2", session -> {
        });
        registry.register(noViewportStub, "3", session -> {
        });
        nearSession.applySnapshot(JOHANNESBURG, Set.of(), "{\"type\":\"SNAPSHOT\",\"locations\":[]}");
        farSession.applySnapshot(CAPE_TOWN, Set.of(), "{\"type\":\"SNAPSHOT\",\"locations\":[]}");
        nearStub.clearSentPayloads();
        farStub.clearSentPayloads();
        var listener = captureListener();

        var johannesburgLocation = location(2L, "Thabo Mokoena", -26.2041, 28.0473);
        var johannesburgJson = objectMapper.writeValueAsString(LocationFrame.of(johannesburgLocation));
        listener.onMessage(EVENTS_TOPIC, johannesburgJson);

        assertThat(nearStub.sentPayloads()).containsExactly(johannesburgJson);
        assertThat(farStub.sentPayloads()).isEmpty();
        assertThat(noViewportStub.sentPayloads()).isEmpty();

        var durbanLocation = location(3L, "Lerato Dlamini", -29.8587, 31.0218);
        var durbanJson = objectMapper.writeValueAsString(LocationFrame.of(durbanLocation));
        listener.onMessage(EVENTS_TOPIC, durbanJson);

        assertThat(nearStub.sentPayloads()).containsExactly(johannesburgJson);
        assertThat(farStub.sentPayloads()).isEmpty();
        assertThat(noViewportStub.sentPayloads()).isEmpty();

        var capeTownLocation = location(2L, "Thabo Mokoena", -33.9249, 18.4241);
        var capeTownJson = objectMapper.writeValueAsString(LocationFrame.of(capeTownLocation));
        var removedJson = objectMapper.writeValueAsString(RemovedFrame.of(2L));
        listener.onMessage(EVENTS_TOPIC, capeTownJson);

        assertThat(nearStub.sentPayloads()).containsExactly(johannesburgJson, removedJson);
        assertThat(farStub.sentPayloads()).containsExactly(capeTownJson);
        assertThat(noViewportStub.sentPayloads()).isEmpty();
    }

    @Test
    @SuppressWarnings("unchecked")
    void removedEventOnlyNotifiesSessionsWithVisibleDriver() throws Exception {
        when(redissonClient.getTopic(EVENTS_TOPIC)).thenReturn(topic);
        when(topic.addListener(eq(String.class), any())).thenReturn(11);
        var visibleStub = new StubWebSocketSession("visible");
        var hiddenStub = new StubWebSocketSession("hidden");
        var visibleSession = registry.register(visibleStub, "1", session -> {
        });
        var hiddenSession = registry.register(hiddenStub, "2", session -> {
        });
        visibleSession.applySnapshot(JOHANNESBURG, Set.of(2L, 3L), "{\"type\":\"SNAPSHOT\",\"locations\":[]}");
        hiddenSession.applySnapshot(JOHANNESBURG, Set.of(), "{\"type\":\"SNAPSHOT\",\"locations\":[]}");
        visibleStub.clearSentPayloads();
        hiddenStub.clearSentPayloads();
        var listener = captureListener();
        var removedJson = objectMapper.writeValueAsString(RemovedFrame.of(2L));

        listener.onMessage(EVENTS_TOPIC, removedJson);
        listener.onMessage(EVENTS_TOPIC, removedJson);

        assertThat(visibleStub.sentPayloads()).containsExactly(removedJson);
        assertThat(hiddenStub.sentPayloads()).isEmpty();
    }

    @Test
    @SuppressWarnings("unchecked")
    void snapshotReplacesVisibleDriverSetWholesale() throws Exception {
        when(redissonClient.getTopic(EVENTS_TOPIC)).thenReturn(topic);
        when(topic.addListener(eq(String.class), any())).thenReturn(11);
        var stubSession = new StubWebSocketSession("s1");
        var fleetSession = registry.register(stubSession, "1", session -> {
        });
        fleetSession.applySnapshot(JOHANNESBURG, Set.of(2L), "{\"type\":\"SNAPSHOT\",\"locations\":[]}");
        stubSession.clearSentPayloads();
        fleetSession.applySnapshot(JOHANNESBURG, Set.of(3L), "{\"type\":\"SNAPSHOT\",\"locations\":[]}");
        assertThat(stubSession.sentPayloads()).containsExactly("{\"type\":\"SNAPSHOT\",\"locations\":[]}");
        stubSession.clearSentPayloads();
        var listener = captureListener();

        var removedTwo = objectMapper.writeValueAsString(RemovedFrame.of(2L));
        var removedThree = objectMapper.writeValueAsString(RemovedFrame.of(3L));
        listener.onMessage(EVENTS_TOPIC, removedTwo);
        assertThat(stubSession.sentPayloads()).isEmpty();

        listener.onMessage(EVENTS_TOPIC, removedThree);
        assertThat(stubSession.sentPayloads()).containsExactly(removedThree);
    }

    @Test
    @SuppressWarnings("unchecked")
    void serializesConcurrentDeliveriesToASingleSession() throws Exception {
        when(redissonClient.getTopic(EVENTS_TOPIC)).thenReturn(topic);
        when(topic.addListener(eq(String.class), any())).thenReturn(11);
        var stubSession = new StubWebSocketSession("s1");
        stubSession.setSendDelayIterations(50);
        var fleetSession = registry.register(stubSession, "1", session -> {
        });
        fleetSession.applySnapshot(JOHANNESBURG, Set.of(), "{\"type\":\"SNAPSHOT\",\"locations\":[]}");
        stubSession.clearSentPayloads();
        var listener = captureListener();
        var locationJson = objectMapper.writeValueAsString(
                LocationFrame.of(location(2L, "Thabo Mokoena", -26.2041, 28.0473))
        );
        var delivered = 40;
        var start = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(8);
        try {
            var futures = IntStream.range(0, delivered)
                    .mapToObj(index -> executor.submit(() -> {
                        try {
                            start.await();
                        } catch (InterruptedException ex) {
                            Thread.currentThread()
                                    .interrupt();
                        }
                        listener.onMessage(EVENTS_TOPIC, locationJson);
                    }))
                    .toList();
            start.countDown();
            for (var future : futures) {
                future.get(5, TimeUnit.SECONDS);
            }
        } finally {
            executor.shutdownNow();
        }

        assertThat(stubSession.maxConcurrentSends()).isEqualTo(1);
        assertThat(stubSession.sentPayloads()).hasSize(delivered);
    }

    @Test
    @SuppressWarnings("unchecked")
    void deadSessionRemovedOnSendFailureWhileOthersContinue() throws Exception {
        when(redissonClient.getTopic(EVENTS_TOPIC)).thenReturn(topic);
        when(topic.addListener(eq(String.class), any())).thenReturn(11);
        var deadStub = new StubWebSocketSession("dead");
        var liveStub = new StubWebSocketSession("live");
        var failures = new CopyOnWriteArrayList<FleetSession>();
        var deadSession = registry.register(deadStub, "1", failures::add);
        var liveSession = registry.register(liveStub, "2", session -> {
        });
        deadSession.applySnapshot(JOHANNESBURG, Set.of(), "{\"type\":\"SNAPSHOT\",\"locations\":[]}");
        liveSession.applySnapshot(JOHANNESBURG, Set.of(), "{\"type\":\"SNAPSHOT\",\"locations\":[]}");
        deadStub.failSends();
        deadStub.clearSentPayloads();
        liveStub.clearSentPayloads();
        var listener = captureListener();
        var locationJson = objectMapper.writeValueAsString(
                LocationFrame.of(location(2L, "Thabo Mokoena", -26.2041, 28.0473))
        );

        listener.onMessage(EVENTS_TOPIC, locationJson);

        assertThat(failures).containsExactly(deadSession);
        assertThat(registry.localSessionCount()).isEqualTo(1);
        assertThat(deadStub.sentPayloads()).isEmpty();
        assertThat(liveStub.sentPayloads()).containsExactly(locationJson);

        listener.onMessage(EVENTS_TOPIC, locationJson);
        assertThat(deadStub.sentPayloads()).isEmpty();
        assertThat(liveStub.sentPayloads()).containsExactly(locationJson, locationJson);
        verify(topic, never()).removeListener(any(Integer[].class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void subscriptionFailurePreventsRegistration() {
        when(redissonClient.getTopic(EVENTS_TOPIC)).thenReturn(topic);
        when(topic.addListener(eq(String.class), any()))
                .thenThrow(new IllegalStateException("subscribe failed"));

        assertThatThrownBy(() -> registry.register(new StubWebSocketSession("s1"), "1", session -> {
        }))
                .isInstanceOf(FleetStorageException.class)
                .hasMessage("Unable to subscribe to fleet events");
        assertThat(registry.localSessionCount()).isZero();
    }

    private FleetLocation location(Long driverId,
                                   String driverName,
                                   double latitude,
                                   double longitude) {
        return new FleetLocation(
                driverId,
                driverName,
                latitude,
                longitude,
                Instant.parse("2026-12-19T20:00:00Z")
        );
    }

    @SuppressWarnings("unchecked")
    private MessageListener<String> captureListener() {
        ArgumentCaptor<MessageListener<String>> captor = ArgumentCaptor.forClass(MessageListener.class);
        verify(topic).addListener(eq(String.class), captor.capture());
        return captor.getValue();
    }
}
