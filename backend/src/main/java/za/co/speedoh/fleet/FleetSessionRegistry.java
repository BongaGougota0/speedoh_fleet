package za.co.speedoh.fleet;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.redisson.api.RTopic;
import org.redisson.api.RedissonClient;
import org.redisson.api.listener.MessageListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketSession;
import za.co.speedoh.chat.ChatValidation;
import za.co.speedoh.exceptions.FleetStorageException;
import za.co.speedoh.fleet.model.FleetLocation;
import za.co.speedoh.fleet.model.RemovedFrame;

import java.time.DateTimeException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

@Component
public class FleetSessionRegistry {

    private static final Logger log = LoggerFactory.getLogger(FleetSessionRegistry.class);
    private static final String FRAME_LOCATION = "LOCATION";
    private static final String FRAME_REMOVED = "REMOVED";

    private final RedissonClient redissonClient;
    private final ObjectMapper objectMapper;
    private final Object lifecycleLock = new Object();
    private final Map<String, FleetSession> sessions = new LinkedHashMap<>();
    private RTopic eventsTopic;
    private Integer listenerId;

    public FleetSessionRegistry(RedissonClient redissonClient,
                                ObjectMapper objectMapper) {
        this.redissonClient = redissonClient;
        this.objectMapper = objectMapper;
    }

    public FleetSession register(WebSocketSession session,
                                 String userId,
                                 Consumer<FleetSession> failureListener) {
        ChatValidation.requireValidUserId(userId);
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(failureListener, "failureListener");
        var fleetSession = new FleetSession(
                session,
                userId,
                failed -> {
                    removeSession(failed);
                    failureListener.accept(failed);
                }
        );
        synchronized (lifecycleLock) {
            if (sessions.isEmpty()) {
                subscribe();
            }
            sessions.put(fleetSession.sessionId(), fleetSession);
        }
        return fleetSession;
    }

    public void removeSession(FleetSession fleetSession) {
        RTopic topicToUnsubscribe = null;
        Integer listenerToRemove = null;
        synchronized (lifecycleLock) {
            var removed = sessions.remove(fleetSession.sessionId(), fleetSession);
            if (removed && sessions.isEmpty() && Objects.nonNull(listenerId)) {
                topicToUnsubscribe = eventsTopic;
                listenerToRemove = listenerId;
                eventsTopic = null;
                listenerId = null;
            }
        }
        if (Objects.nonNull(topicToUnsubscribe) && Objects.nonNull(listenerToRemove)) {
            try {
                topicToUnsubscribe.removeListener(listenerToRemove);
            } catch (RuntimeException ex) {
                log.error("Failed to remove fleet events listener", ex);
            }
        }
    }

    int localSessionCount() {
        synchronized (lifecycleLock) {
            return sessions.size();
        }
    }

    private void subscribe() {
        if (Objects.nonNull(listenerId)) {
            return;
        }
        try {
            var topic = redissonClient.getTopic(FleetKeys.events());
            MessageListener<String> listener = (channel, message) -> onTopicMessage(message);
            var id = topic.addListener(String.class, listener);
            eventsTopic = topic;
            listenerId = id;
        } catch (RuntimeException ex) {
            log.error("Failed to subscribe to fleet events topic", ex);
            throw new FleetStorageException("Unable to subscribe to fleet events", ex);
        }
    }

    private void onTopicMessage(String payload) {
        JsonNode root;
        try {
            root = objectMapper.readTree(payload);
        } catch (JsonProcessingException ex) {
            log.warn("Ignoring malformed fleet topic frame");
            return;
        }
        if (Objects.isNull(root) || !root.isObject()) {
            log.warn("Ignoring malformed fleet topic frame");
            return;
        }
        var typeNode = root.get("type");
        if (Objects.isNull(typeNode) || !typeNode.isTextual()) {
            log.warn("Ignoring malformed fleet topic frame");
            return;
        }
        switch (typeNode.asText()) {
            case FRAME_LOCATION -> handleLocationTopic(payload, root);
            case FRAME_REMOVED -> handleRemovedTopic(payload, root);
            default -> log.warn("Ignoring unknown fleet topic frame type");
        }
    }

    private void handleLocationTopic(String payload, JsonNode root) {
        var location = parseLocation(root.get("location"));
        if (location.isEmpty()) {
            log.warn("Ignoring malformed fleet LOCATION topic frame");
            return;
        }
        var eventLocation = location.get();
        List<FleetSession> snapshot;
        synchronized (lifecycleLock) {
            snapshot = List.copyOf(sessions.values());
        }
        var removedPayload = serialize(RemovedFrame.of(eventLocation.driverId()));
        log.debug("Fleet LOCATION event driverId={} localSessions={}", eventLocation.driverId(), snapshot.size());
        snapshot.forEach(fleetSession -> deliverLocation(
                fleetSession,
                eventLocation,
                payload,
                removedPayload
        ));
    }

    private void handleRemovedTopic(String payload, JsonNode root) {
        var driverId = parsePositiveLong(root.get("driverId"));
        if (driverId.isEmpty()) {
            log.warn("Ignoring malformed fleet REMOVED topic frame");
            return;
        }
        var removedDriverId = driverId.get();
        List<FleetSession> snapshot;
        synchronized (lifecycleLock) {
            snapshot = List.copyOf(sessions.values());
        }
        log.debug("Fleet REMOVED event driverId={} localSessions={}", removedDriverId, snapshot.size());
        snapshot.forEach(fleetSession -> deliverRemoved(fleetSession, removedDriverId, payload));
    }

    private void deliverLocation(FleetSession fleetSession,
                                 FleetLocation location,
                                 String locationPayload,
                                 String removedPayload) {
        var failedNow = false;
        synchronized (fleetSession) {
            if (!fleetSession.isActive()) {
                return;
            }
            var viewport = fleetSession.viewport();
            if (viewport.isEmpty()) {
                return;
            }
            var activeViewport = viewport.get();
            var distance = FleetGeoDistance.distanceKm(
                    activeViewport.latitude(),
                    activeViewport.longitude(),
                    location.latitude(),
                    location.longitude()
            );
            if (distance <= activeViewport.radiusKm()) {
                fleetSession.markVisible(location.driverId());
                failedNow = !fleetSession.sendUnlocked(locationPayload);
            } else if (fleetSession.unmarkVisible(location.driverId())) {
                failedNow = !fleetSession.sendUnlocked(removedPayload);
            }
        }
        if (failedNow) {
            fleetSession.notifyFailure();
        }
    }

    private void deliverRemoved(FleetSession fleetSession, Long driverId, String removedPayload) {
        var failedNow = false;
        synchronized (fleetSession) {
            if (!fleetSession.isActive()) {
                return;
            }
            if (fleetSession.unmarkVisible(driverId)) {
                failedNow = !fleetSession.sendUnlocked(removedPayload);
            }
        }
        if (failedNow) {
            fleetSession.notifyFailure();
        }
    }

    private Optional<FleetLocation> parseLocation(JsonNode node) {
        if (Objects.isNull(node) || !node.isObject()) {
            return Optional.empty();
        }
        var driverId = parsePositiveLong(node.get("driverId"));
        var driverNameNode = node.get("driverName");
        var latitude = parseFiniteDouble(node.get("latitude"));
        var longitude = parseFiniteDouble(node.get("longitude"));
        var updatedAtNode = node.get("updatedAt");
        if (driverId.isEmpty()
                || Objects.isNull(driverNameNode)
                || !driverNameNode.isTextual()
                || driverNameNode.asText()
                        .isBlank()
                || latitude.isEmpty()
                || longitude.isEmpty()
                || Objects.isNull(updatedAtNode)
                || !updatedAtNode.isTextual()) {
            return Optional.empty();
        }
        var lat = latitude.get();
        var lng = longitude.get();
        if (lat < -90 || lat > 90 || lng < -180 || lng > 180) {
            return Optional.empty();
        }
        try {
            var updatedAt = Instant.parse(updatedAtNode.asText());
            return Optional.of(new FleetLocation(
                    driverId.get(),
                    driverNameNode.asText(),
                    lat,
                    lng,
                    updatedAt
            ));
        } catch (DateTimeException ex) {
            return Optional.empty();
        }
    }

    private Optional<Long> parsePositiveLong(JsonNode node) {
        if (Objects.isNull(node) || !node.isIntegralNumber() || !node.canConvertToLong()) {
            return Optional.empty();
        }
        var value = node.longValue();
        if (value <= 0) {
            return Optional.empty();
        }
        return Optional.of(value);
    }

    private Optional<Double> parseFiniteDouble(JsonNode node) {
        if (Objects.isNull(node) || !node.isNumber()) {
            return Optional.empty();
        }
        var value = node.doubleValue();
        if (!Double.isFinite(value)) {
            return Optional.empty();
        }
        return Optional.of(value);
    }

    private String serialize(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new FleetStorageException("Unable to serialize fleet event", ex);
        }
    }
}
