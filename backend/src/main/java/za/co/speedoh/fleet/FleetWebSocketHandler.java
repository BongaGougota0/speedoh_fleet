package za.co.speedoh.fleet;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import za.co.speedoh.chat.ChatCloseCodes;
import za.co.speedoh.config.FleetProperties;
import za.co.speedoh.exceptions.FleetStorageException;
import za.co.speedoh.fleet.model.FleetLocation;
import za.co.speedoh.fleet.model.FleetViewport;
import za.co.speedoh.fleet.model.SnapshotFrame;
import za.co.speedoh.service.FleetLocationService;

import java.io.IOException;
import java.util.Objects;
import java.util.stream.Collectors;

@Component
public class FleetWebSocketHandler extends TextWebSocketHandler {

    private static final String ATTR_SESSION = "fleet.session";
    private static final String FRAME_TYPE = "type";
    private static final String FRAME_PING = "PING";
    private static final String FRAME_VIEWPORT = "VIEWPORT";
    private static final Logger log = LoggerFactory.getLogger(FleetWebSocketHandler.class);

    private final FleetSessionRegistry registry;
    private final FleetLocationService fleetLocationService;
    private final FleetProperties fleetProperties;
    private final ObjectMapper objectMapper;

    public FleetWebSocketHandler(FleetSessionRegistry registry,
                                 FleetLocationService fleetLocationService,
                                 FleetProperties fleetProperties,
                                 ObjectMapper objectMapper) {
        this.registry = registry;
        this.fleetLocationService = fleetLocationService;
        this.fleetProperties = fleetProperties;
        this.objectMapper = objectMapper;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        var attributes = session.getAttributes();
        if (attributes.get(FleetHandshakeInterceptor.ATTR_REJECTION_CODE) instanceof Integer rejectionCode) {
            var reason = attributes.get(FleetHandshakeInterceptor.ATTR_REJECTION_REASON) instanceof String value
                    ? value
                    : "Rejected";
            log.info("Closing rejected fleet session id={} closeCode={}", session.getId(), rejectionCode);
            closeSession(session, new CloseStatus(rejectionCode, reason));
            return;
        }
        if (!(attributes.get(FleetHandshakeInterceptor.ATTR_USER_ID) instanceof String userId)
                || userId.isBlank()) {
            log.warn("Closing fleet session without valid handshake attributes id={}", session.getId());
            closeSession(session, new CloseStatus(ChatCloseCodes.UNAUTHORIZED, ChatCloseCodes.REASON_UNAUTHORIZED));
            return;
        }
        FleetSession fleetSession;
        try {
            fleetSession = registry.register(session, userId, this::onSessionFailure);
        } catch (RuntimeException ex) {
            log.error("Fleet session registration failed userId={}", userId, ex);
            closeSession(session, closeStatusServerError());
            return;
        }
        try {
            attributes.put(ATTR_SESSION, fleetSession);
            log.info("Fleet session joined userId={}", userId);
        } catch (RuntimeException ex) {
            log.error("Fleet session setup failed userId={}", userId, ex);
            cleanupSession(fleetSession, closeStatusServerError());
            closeSession(session, closeStatusServerError());
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        if (!(session.getAttributes().get(ATTR_SESSION) instanceof FleetSession fleetSession)) {
            log.warn("Ignoring fleet frame on unregistered session id={}", session.getId());
            return;
        }
        try {
            handleFrame(fleetSession, message.getPayload());
        } catch (RuntimeException ex) {
            log.error("Unexpected fleet frame handling failure userId={}", fleetSession.userId(), ex);
            fleetSession.sendError(FleetErrorCodes.INVALID_FRAME, FleetErrorCodes.INVALID_FRAME_TEXT);
        }
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        if (session.getAttributes().get(ATTR_SESSION) instanceof FleetSession fleetSession) {
            log.warn("Fleet transport error userId={}", fleetSession.userId());
            cleanupSession(fleetSession, closeStatusServerError());
        } else {
            log.warn("Fleet transport error on unregistered session id={}", session.getId());
            closeSession(session, closeStatusServerError());
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        if (session.getAttributes().get(ATTR_SESSION) instanceof FleetSession fleetSession) {
            cleanupSession(fleetSession, status);
        } else {
            log.debug("Closed fleet session without registration id={} closeCode={}", session.getId(),
                    status.getCode());
        }
    }

    private void handleFrame(FleetSession fleetSession, String payload) {
        JsonNode root;
        try {
            root = objectMapper.readTree(payload);
        } catch (JsonProcessingException ex) {
            sendInvalidFrame(fleetSession);
            return;
        }
        if (Objects.isNull(root) || !root.isObject()) {
            sendInvalidFrame(fleetSession);
            return;
        }
        var typeNode = root.get(FRAME_TYPE);
        if (Objects.isNull(typeNode) || !typeNode.isTextual()) {
            sendInvalidFrame(fleetSession);
            return;
        }
        switch (typeNode.asText()) {
            case FRAME_PING -> {
                // PING is accepted and ignored; there is no reply frame.
            }
            case FRAME_VIEWPORT -> handleViewportFrame(fleetSession, root);
            default -> sendInvalidFrame(fleetSession);
        }
    }

    private void handleViewportFrame(FleetSession fleetSession, JsonNode root) {
        var viewport = FleetValidation.parseViewport(root, fleetProperties.maxRadiusKm());
        if (viewport.isEmpty()) {
            fleetSession.sendError(FleetErrorCodes.INVALID_VIEWPORT, FleetErrorCodes.INVALID_VIEWPORT_TEXT);
            return;
        }
        handleViewport(fleetSession, viewport.get());
    }

    private void handleViewport(FleetSession fleetSession, FleetViewport viewport) {
        synchronized (fleetSession) {
            try {
                var locations = fleetLocationService.findLocationsInViewport(viewport);
                var snapshotPayload = serialize(SnapshotFrame.of(locations));
                var visibleIds = locations.stream()
                        .map(FleetLocation::driverId)
                        .collect(Collectors.toUnmodifiableSet());
                fleetSession.applySnapshot(viewport, visibleIds, snapshotPayload);
                log.debug("Fleet snapshot sent userId={} locationCount={}", fleetSession.userId(), locations.size());
            } catch (FleetStorageException ex) {
                log.warn("Fleet snapshot failed userId={}", fleetSession.userId(), ex);
                fleetSession.sendError(
                        FleetErrorCodes.STORAGE_UNAVAILABLE,
                        FleetErrorCodes.STORAGE_UNAVAILABLE_TEXT
                );
            }
        }
    }

    private void sendInvalidFrame(FleetSession fleetSession) {
        fleetSession.sendError(FleetErrorCodes.INVALID_FRAME, FleetErrorCodes.INVALID_FRAME_TEXT);
    }

    private void onSessionFailure(FleetSession fleetSession) {
        log.warn("Fleet session transport failure userId={}", fleetSession.userId());
        cleanupSession(fleetSession, closeStatusServerError());
    }

    private void cleanupSession(FleetSession fleetSession, CloseStatus closeStatus) {
        if (!fleetSession.claimCleanup()) {
            return;
        }
        fleetSession.markClosed();
        var session = fleetSession.webSocketSession();
        try {
            registry.removeSession(fleetSession);
        } catch (RuntimeException ex) {
            log.error("Failed to remove fleet session from registry userId={}", fleetSession.userId(), ex);
        } finally {
            if (session.isOpen()) {
                closeSession(session, closeStatus);
            }
            log.info("Fleet session closed userId={} closeCode={}", fleetSession.userId(), closeStatus.getCode());
        }
    }

    private void closeSession(WebSocketSession session, CloseStatus closeStatus) {
        try {
            if (session.isOpen()) {
                session.close(closeStatus);
            }
        } catch (IOException ex) {
            log.warn("Failed to close fleet session id={} closeCode={}", session.getId(), closeStatus.getCode(), ex);
        } catch (RuntimeException ex) {
            log.warn("Failed to close fleet session id={} closeCode={}", session.getId(), closeStatus.getCode(), ex);
        }
    }

    private String serialize(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new FleetStorageException("Unable to serialize fleet frame", ex);
        }
    }

    private CloseStatus closeStatusServerError() {
        return new CloseStatus(ChatCloseCodes.SERVER_ERROR, ChatCloseCodes.REASON_SERVER_ERROR);
    }
}
