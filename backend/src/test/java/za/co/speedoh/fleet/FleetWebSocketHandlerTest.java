package za.co.speedoh.fleet;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import za.co.speedoh.config.FleetProperties;
import za.co.speedoh.exceptions.FleetStorageException;
import za.co.speedoh.fleet.model.FleetLocation;
import za.co.speedoh.fleet.model.FleetViewport;
import za.co.speedoh.service.FleetLocationService;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FleetWebSocketHandlerTest {

    private final ObjectMapper objectMapper = JsonMapper.builder()
            .addModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .build();

    @Mock
    private FleetSessionRegistry registry;

    @Mock
    private FleetLocationService fleetLocationService;

    @Test
    void rejectedHandshakeClosesImmediatelyWithoutSideEffects() {
        var handler = handler();
        var session = new StubWebSocketSession("rejected");
        session.getAttributes()
                .put(FleetHandshakeInterceptor.ATTR_REJECTION_CODE, 4001);
        session.getAttributes()
                .put(FleetHandshakeInterceptor.ATTR_REJECTION_REASON, "Unauthorized");

        handler.afterConnectionEstablished(session);

        assertThat(session.closeStatus()).isNotNull();
        assertThat(session.closeStatus()
                .getCode()).isEqualTo(4001);
        assertThat(session.sentPayloads()).isEmpty();
        verifyNoInteractions(registry, fleetLocationService);
    }

    @Test
    void missingHandshakeAttributesCloseWith4001() {
        var handler = handler();
        var session = new StubWebSocketSession("missing-attrs");

        handler.afterConnectionEstablished(session);

        assertThat(session.closeStatus()).isNotNull();
        assertThat(session.closeStatus()
                .getCode()).isEqualTo(4001);
        assertThat(session.sentPayloads()).isEmpty();
        verifyNoInteractions(registry, fleetLocationService);
    }

    @Test
    void blankUserIdClosesWith4001() {
        var handler = handler();
        var session = new StubWebSocketSession("blank-user");
        session.getAttributes()
                .put(FleetHandshakeInterceptor.ATTR_USER_ID, "  ");

        handler.afterConnectionEstablished(session);

        assertThat(session.closeStatus()).isNotNull();
        assertThat(session.closeStatus()
                .getCode()).isEqualTo(4001);
        assertThat(session.sentPayloads()).isEmpty();
        verifyNoInteractions(registry, fleetLocationService);
    }

    @Test
    @SuppressWarnings("unchecked")
    void registrationFailureClosesWith1011() {
        var handler = handler();
        var session = new StubWebSocketSession("register-fail");
        session.getAttributes()
                .put(FleetHandshakeInterceptor.ATTR_USER_ID, "1");
        when(registry.register(eq(session), eq("1"), any(Consumer.class)))
                .thenThrow(new FleetStorageException("subscribe failed"));

        handler.afterConnectionEstablished(session);

        assertThat(session.closeStatus()).isNotNull();
        assertThat(session.closeStatus()
                .getCode()).isEqualTo(1011);
        assertThat(session.sentPayloads()).isEmpty();
        verifyNoInteractions(fleetLocationService);
    }

    @Test
    void validViewportSendsSnapshotAndReplacesVisibleSet() throws Exception {
        var handler = handler();
        var session = new StubWebSocketSession("snapshot");
        var fleetSession = registerSession(handler, session);
        assertThat(session.sentPayloads()).isEmpty();
        var firstViewport = new FleetViewport(-26.2041, 28.0473, 15);
        var locationTwo = location(2L, "Thabo Mokoena", -26.2041, 28.0473, "2026-12-19T20:00:00Z");
        var locationThree = location(3L, "Pieter van der Merwe", -26.20, 28.05, "2026-12-19T20:00:01Z");
        when(fleetLocationService.findLocationsInViewport(firstViewport))
                .thenReturn(List.of(locationTwo, locationThree));

        handler.handleTextMessage(
                session,
                new TextMessage(
                        "{\"type\":\"VIEWPORT\",\"latitude\":-26.2041,\"longitude\":28.0473,\"radiusKm\":15}"
                )
        );

        assertThat(session.sentPayloads()).hasSize(1);
        var snapshot = readTree(session.sentPayloads()
                .get(0));
        assertThat(snapshot.get("type")
                .asText()).isEqualTo("SNAPSHOT");
        assertThat(snapshot.get("locations")
                .size()).isEqualTo(2);
        assertThat(snapshot.get("locations")
                .get(0)
                .get("driverId")
                .asLong()).isEqualTo(2L);
        assertThat(snapshot.get("locations")
                .get(1)
                .get("driverId")
                .asLong()).isEqualTo(3L);
        assertThat(fleetSession.viewport()).contains(firstViewport);
        assertThat(fleetSession.visibleDriverIds()).containsExactlyInAnyOrder(2L, 3L);
        assertThat(session.isOpen()).isTrue();

        session.clearSentPayloads();
        var emptyViewport = new FleetViewport(0, 0, 15);
        when(fleetLocationService.findLocationsInViewport(emptyViewport)).thenReturn(List.of());

        handler.handleTextMessage(
                session,
                new TextMessage("{\"type\":\"VIEWPORT\",\"latitude\":0,\"longitude\":0,\"radiusKm\":15}")
        );

        assertThat(session.sentPayloads()).hasSize(1);
        var emptySnapshot = readTree(session.sentPayloads()
                .get(0));
        assertThat(emptySnapshot.get("type")
                .asText()).isEqualTo("SNAPSHOT");
        assertThat(emptySnapshot.get("locations")
                .isArray()).isTrue();
        assertThat(emptySnapshot.get("locations")
                .size()).isZero();
        assertThat(fleetSession.viewport()).contains(emptyViewport);
        assertThat(fleetSession.visibleDriverIds()).isEmpty();
    }

    @Test
    void invalidViewportSendsErrorAndKeepsPriorState() throws Exception {
        var handler = handler();
        var session = new StubWebSocketSession("invalid-viewport");
        var fleetSession = registerSession(handler, session);
        var validViewport = new FleetViewport(-26.2041, 28.0473, 15);
        var location = location(2L, "Thabo Mokoena", -26.2041, 28.0473, "2026-12-19T20:00:00Z");
        when(fleetLocationService.findLocationsInViewport(validViewport)).thenReturn(List.of(location));
        handler.handleTextMessage(
                session,
                new TextMessage(
                        "{\"type\":\"VIEWPORT\",\"latitude\":-26.2041,\"longitude\":28.0473,\"radiusKm\":15}"
                )
        );
        session.clearSentPayloads();
        var invalidFrames = List.of(
                "{\"type\":\"VIEWPORT\",\"latitude\":-26.2041,\"longitude\":28.0473,\"radiusKm\":51}",
                "{\"type\":\"VIEWPORT\",\"latitude\":91,\"longitude\":28.0473,\"radiusKm\":15}",
                "{\"type\":\"VIEWPORT\",\"latitude\":\"-26.2041\",\"longitude\":28.0473,\"radiusKm\":15}",
                "{\"type\":\"VIEWPORT\",\"latitude\":-26.2041,\"longitude\":28.0473}"
        );

        invalidFrames.forEach(frame -> handler.handleTextMessage(session, new TextMessage(frame)));

        assertThat(session.sentPayloads()).hasSize(invalidFrames.size());
        assertThat(session.sentPayloads()).allSatisfy(raw -> {
            var error = readTree(raw);
            assertThat(error.get("type")
                    .asText()).isEqualTo("ERROR");
            assertThat(error.get("code")
                    .asText()).isEqualTo("INVALID_VIEWPORT");
            assertThat(error.get("message")
                    .asText()).isEqualTo("Invalid viewport");
        });
        assertThat(session.isOpen()).isTrue();
        assertThat(fleetSession.viewport()).contains(validViewport);
        assertThat(fleetSession.visibleDriverIds()).containsExactly(2L);
        verify(fleetLocationService, times(1)).findLocationsInViewport(validViewport);
    }

    @Test
    void malformedUnknownAndArrayFramesReturnInvalidFrameAndKeepOpen() throws Exception {
        var handler = handler();
        var session = new StubWebSocketSession("invalid-frame");
        registerSession(handler, session);
        var payloads = List.of(
                "{not json",
                "{\"type\":\"UNKNOWN\"}",
                "{}",
                "[]",
                "{\"type\":123}",
                "\"text\""
        );

        payloads.forEach(payload -> handler.handleTextMessage(session, new TextMessage(payload)));

        assertThat(session.sentPayloads()).hasSize(payloads.size());
        assertThat(session.sentPayloads()).allSatisfy(raw -> {
            var error = readTree(raw);
            assertThat(error.get("type")
                    .asText()).isEqualTo("ERROR");
            assertThat(error.get("code")
                    .asText()).isEqualTo("INVALID_FRAME");
            assertThat(error.get("message")
                    .asText()).isEqualTo("Invalid frame");
        });
        assertThat(session.isOpen()).isTrue();
        assertThat(session.closeStatus()).isNull();
        verifyNoInteractions(fleetLocationService);
    }

    @Test
    void pingProducesNoReply() {
        var handler = handler();
        var session = new StubWebSocketSession("ping");
        registerSession(handler, session);

        handler.handleTextMessage(session, new TextMessage("{\"type\":\"PING\"}"));

        assertThat(session.sentPayloads()).isEmpty();
        assertThat(session.isOpen()).isTrue();
        assertThat(session.closeStatus()).isNull();
        verifyNoInteractions(fleetLocationService);
    }

    @Test
    void snapshotStorageFailureSendsErrorKeepsStateAndRecoversOnNextViewport() throws Exception {
        var handler = handler();
        var session = new StubWebSocketSession("storage-failure");
        var fleetSession = registerSession(handler, session);
        var firstViewport = new FleetViewport(-26.2041, 28.0473, 15);
        var failingViewport = new FleetViewport(-26.2041, 28.0473, 10);
        var recoveryViewport = new FleetViewport(-26.2041, 28.0473, 5);
        var firstLocation = location(2L, "Thabo Mokoena", -26.2041, 28.0473, "2026-12-19T20:00:00Z");
        var recoveryLocation = location(3L, "Pieter van der Merwe", -26.2041, 28.0473, "2026-12-19T20:00:01Z");
        when(fleetLocationService.findLocationsInViewport(firstViewport)).thenReturn(List.of(firstLocation));
        when(fleetLocationService.findLocationsInViewport(failingViewport))
                .thenThrow(new FleetStorageException("redis down"));
        when(fleetLocationService.findLocationsInViewport(recoveryViewport)).thenReturn(List.of(recoveryLocation));

        handler.handleTextMessage(
                session,
                new TextMessage(
                        "{\"type\":\"VIEWPORT\",\"latitude\":-26.2041,\"longitude\":28.0473,\"radiusKm\":15}"
                )
        );
        session.clearSentPayloads();

        handler.handleTextMessage(
                session,
                new TextMessage(
                        "{\"type\":\"VIEWPORT\",\"latitude\":-26.2041,\"longitude\":28.0473,\"radiusKm\":10}"
                )
        );

        assertThat(session.sentPayloads()).hasSize(1);
        var error = readTree(session.sentPayloads()
                .get(0));
        assertThat(error.get("type")
                .asText()).isEqualTo("ERROR");
        assertThat(error.get("code")
                .asText()).isEqualTo("STORAGE_UNAVAILABLE");
        assertThat(error.get("message")
                .asText()).isEqualTo("Fleet storage is unavailable");
        assertThat(session.isOpen()).isTrue();
        assertThat(fleetSession.viewport()).contains(firstViewport);
        assertThat(fleetSession.visibleDriverIds()).containsExactly(2L);

        session.clearSentPayloads();
        handler.handleTextMessage(
                session,
                new TextMessage(
                        "{\"type\":\"VIEWPORT\",\"latitude\":-26.2041,\"longitude\":28.0473,\"radiusKm\":5}"
                )
        );

        assertThat(session.sentPayloads()).hasSize(1);
        var snapshot = readTree(session.sentPayloads()
                .get(0));
        assertThat(snapshot.get("type")
                .asText()).isEqualTo("SNAPSHOT");
        assertThat(snapshot.get("locations")
                .get(0)
                .get("driverId")
                .asLong()).isEqualTo(3L);
        assertThat(fleetSession.viewport()).contains(recoveryViewport);
        assertThat(fleetSession.visibleDriverIds()).containsExactly(3L);
        assertThat(session.isOpen()).isTrue();
    }

    @Test
    void unexpectedFrameHandlingFailureSendsErrorFrameAndKeepsOpen() throws Exception {
        var handler = handler();
        var session = new StubWebSocketSession("unexpected");
        registerSession(handler, session);
        var viewport = new FleetViewport(-26.2041, 28.0473, 15);
        when(fleetLocationService.findLocationsInViewport(viewport))
                .thenThrow(new IllegalStateException("boom"));

        handler.handleTextMessage(
                session,
                new TextMessage(
                        "{\"type\":\"VIEWPORT\",\"latitude\":-26.2041,\"longitude\":28.0473,\"radiusKm\":15}"
                )
        );

        assertThat(session.sentPayloads()).hasSize(1);
        var error = readTree(session.sentPayloads()
                .get(0));
        assertThat(error.get("type")
                .asText()).isEqualTo("ERROR");
        assertThat(error.get("code")
                .asText()).isEqualTo("INVALID_FRAME");
        assertThat(session.isOpen()).isTrue();
    }

    @Test
    void transportErrorCleansUpOnceAndClosesWith1011() {
        var handler = handler();
        var session = new StubWebSocketSession("transport-error");
        var fleetSession = registerSession(handler, session);

        handler.handleTransportError(session, new RuntimeException("boom"));
        handler.afterConnectionClosed(session, new CloseStatus(1006, "abnormal"));

        verify(registry, times(1)).removeSession(fleetSession);
        assertThat(session.closeStatus()).isNotNull();
        assertThat(session.closeStatus()
                .getCode()).isEqualTo(1011);
    }

    @Test
    void normalCloseCleansUpOnceWithClientStatus() {
        var handler = handler();
        var session = new StubWebSocketSession("normal-close");
        var fleetSession = registerSession(handler, session);

        handler.afterConnectionClosed(session, CloseStatus.NORMAL);

        verify(registry, times(1)).removeSession(fleetSession);
        assertThat(session.closeStatus()).isNotNull();
        assertThat(session.closeStatus()
                .getCode()).isEqualTo(1000);
        verify(fleetLocationService, never()).findLocationsInViewport(any());
    }

    @SuppressWarnings("unchecked")
    private FleetSession registerSession(FleetWebSocketHandler handler, StubWebSocketSession session) {
        session.getAttributes()
                .put(FleetHandshakeInterceptor.ATTR_USER_ID, "1");
        var fleetSession = new FleetSession(session, "1", failed -> {
        });
        when(registry.register(eq(session), eq("1"), any(Consumer.class)))
                .thenReturn(fleetSession);
        handler.afterConnectionEstablished(session);
        return fleetSession;
    }

    private FleetWebSocketHandler handler() {
        var properties = new FleetProperties(
                Duration.ofMinutes(2),
                Duration.ofSeconds(30),
                50
        );
        return new FleetWebSocketHandler(registry, fleetLocationService, properties, objectMapper);
    }

    private FleetLocation location(Long driverId,
                                   String driverName,
                                   double latitude,
                                   double longitude,
                                   String updatedAt) {
        return new FleetLocation(
                driverId,
                driverName,
                latitude,
                longitude,
                Instant.parse(updatedAt)
        );
    }

    private JsonNode readTree(String raw) {
        try {
            return objectMapper.readTree(raw);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
