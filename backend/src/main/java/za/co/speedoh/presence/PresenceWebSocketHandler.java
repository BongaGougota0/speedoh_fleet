package za.co.speedoh.presence;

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
import za.co.speedoh.chat.ChatErrorCodes;
import za.co.speedoh.chat.model.ErrorFrame;
import za.co.speedoh.chat.model.OnlineUsersFrame;
import za.co.speedoh.exceptions.ChatStorageException;
import za.co.speedoh.service.PresenceService;

import java.io.IOException;
import java.util.Objects;

@Component
public class PresenceWebSocketHandler extends TextWebSocketHandler {

    private static final String ATTR_SESSION = "presence.session";
    private static final String FRAME_TYPE = "type";
    private static final String FRAME_PING = "PING";
    private static final Logger log = LoggerFactory.getLogger(PresenceWebSocketHandler.class);

    private final PresenceSessionRegistry registry;
    private final PresenceService presenceService;
    private final ObjectMapper objectMapper;

    public PresenceWebSocketHandler(PresenceSessionRegistry registry,
                                    PresenceService presenceService,
                                    ObjectMapper objectMapper) {
        this.registry = registry;
        this.presenceService = presenceService;
        this.objectMapper = objectMapper;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        var attributes = session.getAttributes();
        if (attributes.get(PresenceHandshakeInterceptor.ATTR_REJECTION_CODE) instanceof Integer rejectionCode) {
            var reason = attributes.get(PresenceHandshakeInterceptor.ATTR_REJECTION_REASON) instanceof String value
                    ? value
                    : "Rejected";
            log.info("Closing rejected presence session id={} closeCode={}", session.getId(), rejectionCode);
            closeSession(session, new CloseStatus(rejectionCode, reason));
            return;
        }
        if (!(attributes.get(PresenceHandshakeInterceptor.ATTR_USER_ID) instanceof String userId)
                || !isValidUserId(userId)) {
            log.warn("Closing presence session without valid handshake attributes id={}", session.getId());
            closeSession(session, new CloseStatus(ChatCloseCodes.UNAUTHORIZED, ChatCloseCodes.REASON_UNAUTHORIZED));
            return;
        }
        PresenceSession presenceSession;
        try {
            presenceSession = registry.register(session, userId, this::onSessionFailure);
        } catch (RuntimeException ex) {
            log.error("Presence session registration failed userId={}", userId, ex);
            closeSession(session, closeStatusServerError());
            return;
        }
        attributes.put(ATTR_SESSION, presenceSession);
        try {
            presenceService.markOnline(userId);
            presenceSession.markPresenceMarked();
            var snapshotPayload = serialize(OnlineUsersFrame.of(presenceService.getOnlineUserIds()));
            var joined = registry.completeJoin(presenceSession, snapshotPayload);
            if (!joined) {
                log.warn("Presence session join delivery failed userId={}", userId);
                cleanupSession(presenceSession, closeStatusServerError());
                closeSession(session, closeStatusServerError());
                return;
            }
            log.info("Presence session joined userId={}", userId);
        } catch (RuntimeException ex) {
            log.error("Presence session setup failed userId={}", userId, ex);
            cleanupSession(presenceSession, closeStatusServerError());
            closeSession(session, closeStatusServerError());
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        if (!(session.getAttributes().get(ATTR_SESSION) instanceof PresenceSession presenceSession)) {
            log.warn("Ignoring presence frame on unregistered session id={}", session.getId());
            return;
        }
        try {
            handleFrame(presenceSession, message.getPayload());
        } catch (RuntimeException ex) {
            log.error("Unexpected presence frame handling failure userId={}", presenceSession.userId(), ex);
            sendInvalidMessage(presenceSession);
        }
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        if (session.getAttributes().get(ATTR_SESSION) instanceof PresenceSession presenceSession) {
            log.warn("Presence transport error userId={}", presenceSession.userId());
            cleanupSession(presenceSession, closeStatusServerError());
        } else {
            log.warn("Presence transport error on unregistered session id={}", session.getId());
            closeSession(session, closeStatusServerError());
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        if (session.getAttributes().get(ATTR_SESSION) instanceof PresenceSession presenceSession) {
            cleanupSession(presenceSession, status);
        } else {
            log.debug("Closed presence session without registration id={} closeCode={}", session.getId(),
                    status.getCode());
        }
    }

    private void handleFrame(PresenceSession presenceSession, String payload) {
        JsonNode root;
        try {
            root = objectMapper.readTree(payload);
        } catch (JsonProcessingException ex) {
            sendInvalidMessage(presenceSession);
            return;
        }
        if (Objects.isNull(root) || !root.isObject()) {
            sendInvalidMessage(presenceSession);
            return;
        }
        var typeNode = root.get(FRAME_TYPE);
        if (Objects.isNull(typeNode) || !typeNode.isTextual()) {
            sendInvalidMessage(presenceSession);
            return;
        }
        if (!FRAME_PING.equals(typeNode.asText())) {
            sendInvalidMessage(presenceSession);
            return;
        }
        try {
            presenceService.refresh(presenceSession.userId());
        } catch (RuntimeException ex) {
            log.warn("Presence refresh failed userId={}", presenceSession.userId(), ex);
        }
    }

    private boolean isValidUserId(String userId) {
        return Objects.nonNull(userId) && !userId.isBlank();
    }

    private void sendInvalidMessage(PresenceSession presenceSession) {
        sendError(presenceSession, ChatErrorCodes.INVALID_MESSAGE, ChatErrorCodes.INVALID_MESSAGE_TEXT);
    }

    private void sendError(PresenceSession presenceSession, String code, String message) {
        try {
            var payload = serialize(ErrorFrame.of(code, message));
            presenceSession.sendDirect(payload);
        } catch (RuntimeException ex) {
            log.error("Failed to send presence error frame userId={}", presenceSession.userId(), ex);
        }
    }

    private void onSessionFailure(PresenceSession presenceSession) {
        log.warn("Presence session transport failure userId={}", presenceSession.userId());
        cleanupSession(presenceSession, closeStatusServerError());
    }

    private void cleanupSession(PresenceSession presenceSession, CloseStatus closeStatus) {
        if (!presenceSession.claimCleanup()) {
            return;
        }
        presenceSession.markClosed();
        var session = presenceSession.webSocketSession();
        try {
            registry.removeSession(presenceSession);
        } catch (RuntimeException ex) {
            log.error("Failed to remove presence session from registry userId={}", presenceSession.userId(), ex);
        } finally {
            try {
                if (presenceSession.isPresenceMarked()) {
                    presenceService.markOffline(presenceSession.userId());
                }
            } catch (RuntimeException ex) {
                log.error("Failed to mark presence offline userId={}", presenceSession.userId(), ex);
            } finally {
                if (session.isOpen()) {
                    closeSession(session, closeStatus);
                }
                log.info("Presence session closed userId={} closeCode={}", presenceSession.userId(),
                        closeStatus.getCode());
            }
        }
    }

    private void closeSession(WebSocketSession session, CloseStatus closeStatus) {
        try {
            if (session.isOpen()) {
                session.close(closeStatus);
            }
        } catch (IOException ex) {
            log.warn("Failed to close presence session id={} closeCode={}", session.getId(), closeStatus.getCode(), ex);
        } catch (RuntimeException ex) {
            log.warn("Failed to close presence session id={} closeCode={}", session.getId(), closeStatus.getCode(), ex);
        }
    }

    private String serialize(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new ChatStorageException("Unable to serialize presence frame");
        }
    }

    private CloseStatus closeStatusServerError() {
        return new CloseStatus(ChatCloseCodes.SERVER_ERROR, ChatCloseCodes.REASON_SERVER_ERROR);
    }
}
