package za.co.speedoh.chat;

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
import za.co.speedoh.chat.model.ChatMessage;
import za.co.speedoh.chat.model.ErrorFrame;
import za.co.speedoh.chat.model.HistoryFrame;
import za.co.speedoh.chat.model.OnlineUsersFrame;
import za.co.speedoh.exceptions.ChatStorageException;
import za.co.speedoh.exceptions.InvalidChatMessageException;
import za.co.speedoh.service.ChatService;

import java.io.IOException;
import java.util.Objects;
import java.util.stream.Collectors;

@Component
public class ChatWebSocketHandler extends TextWebSocketHandler {

    private static final String ATTR_SESSION = "chat.session";
    private static final String FRAME_MESSAGE = "MESSAGE";
    private static final String FRAME_PING = "PING";
    private static final Logger log = LoggerFactory.getLogger(ChatWebSocketHandler.class);

    private final ChatService chatService;
    private final ChatRoomRegistry registry;
    private final ObjectMapper objectMapper;

    public ChatWebSocketHandler(ChatService chatService,
                                ChatRoomRegistry registry,
                                ObjectMapper objectMapper) {
        this.chatService = chatService;
        this.registry = registry;
        this.objectMapper = objectMapper;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        var attributes = session.getAttributes();
        if (attributes.get(ChatHandshakeInterceptor.ATTR_REJECTION_CODE) instanceof Integer rejectionCode) {
            var reason = attributes.get(ChatHandshakeInterceptor.ATTR_REJECTION_REASON) instanceof String value
                    ? value
                    : "Rejected";
            log.info("Closing rejected chat session id={} closeCode={}", session.getId(), rejectionCode);
            closeSession(session, new CloseStatus(rejectionCode, reason));
            return;
        }
        if (!(attributes.get(ChatHandshakeInterceptor.ATTR_USER_ID) instanceof String userId)
                || !(attributes.get(ChatHandshakeInterceptor.ATTR_ROOM_ID) instanceof String roomId)
                || !ChatValidation.isValidRoomId(roomId)) {
            log.warn("Closing chat session without valid handshake attributes id={}", session.getId());
            closeSession(session, new CloseStatus(ChatCloseCodes.UNAUTHORIZED, ChatCloseCodes.REASON_UNAUTHORIZED));
            return;
        }
        ChatSession chatSession;
        try {
            chatSession = registry.register(session, roomId, userId, this::onSessionFailure);
        } catch (RuntimeException ex) {
            log.error("Chat session registration failed room={} userId={}", roomId, userId, ex);
            closeSession(session, new CloseStatus(ChatCloseCodes.SERVER_ERROR, ChatCloseCodes.REASON_SERVER_ERROR));
            return;
        }
        attributes.put(ATTR_SESSION, chatSession);
        try {
            chatService.markOnline(roomId, userId);
            chatSession.markPresenceActive();
            var onlineUsers = chatService.getOnlineUsers(roomId);
            var history = chatService.getHistory(roomId);
            var onlineUsersPayload = serialize(OnlineUsersFrame.of(onlineUsers));
            var historyPayload = serialize(HistoryFrame.of(history));
            var historyIds = history.stream()
                    .map(ChatMessage::id)
                    .collect(Collectors.toUnmodifiableSet());
            var joined = registry.completeJoin(chatSession, onlineUsersPayload, historyPayload, historyIds);
            if (!joined) {
                log.warn("Chat session join delivery failed room={} userId={}", roomId, userId);
                cleanupSession(chatSession, closeStatusServerError());
                closeSession(session, closeStatusServerError());
                return;
            }
            log.info("Chat session joined room={} userId={}", roomId, userId);
        } catch (RuntimeException ex) {
            log.error("Chat session setup failed room={} userId={}", roomId, userId, ex);
            cleanupSession(chatSession, closeStatusServerError());
            closeSession(session, closeStatusServerError());
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        if (!(session.getAttributes().get(ATTR_SESSION) instanceof ChatSession chatSession)) {
            log.warn("Ignoring chat frame on unregistered session id={}", session.getId());
            return;
        }
        refreshPresence(chatSession);
        try {
            handleFrame(chatSession, message.getPayload());
        } catch (RuntimeException ex) {
            log.error("Unexpected chat frame handling failure room={} userId={}",
                    chatSession.roomId(), chatSession.userId(), ex);
            sendError(chatSession, ChatErrorCodes.SERVER_FAILURE, ChatErrorCodes.SERVER_FAILURE_TEXT);
        }
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        if (session.getAttributes().get(ATTR_SESSION) instanceof ChatSession chatSession) {
            log.warn("Chat transport error room={} userId={}", chatSession.roomId(), chatSession.userId());
            cleanupSession(chatSession, closeStatusServerError());
        } else {
            log.warn("Chat transport error on unregistered session id={}", session.getId());
            closeSession(session, closeStatusServerError());
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        if (session.getAttributes().get(ATTR_SESSION) instanceof ChatSession chatSession) {
            cleanupSession(chatSession, status);
        } else {
            log.debug("Closed chat session without registration id={} closeCode={}", session.getId(),
                    status.getCode());
        }
    }

    private void handleFrame(ChatSession chatSession, String payload) {
        JsonNode root;
        try {
            root = objectMapper.readTree(payload);
        } catch (JsonProcessingException ex) {
            sendInvalidMessage(chatSession);
            return;
        }
        if (Objects.isNull(root) || !root.isObject()) {
            sendInvalidMessage(chatSession);
            return;
        }
        var typeNode = root.get("type");
        if (Objects.isNull(typeNode) || !typeNode.isTextual()) {
            sendInvalidMessage(chatSession);
            return;
        }
        switch (typeNode.asText()) {
            case FRAME_PING -> {
                // Presence TTL was refreshed before frame parsing; PING has no reply.
            }
            case FRAME_MESSAGE -> handleMessageFrame(chatSession, root);
            default -> sendInvalidMessage(chatSession);
        }
    }

    private void handleMessageFrame(ChatSession chatSession, JsonNode root) {
        var contentNode = root.get("content");
        if (Objects.isNull(contentNode) || !contentNode.isTextual()) {
            sendInvalidMessage(chatSession);
            return;
        }
        try {
            chatService.sendMessage(chatSession.roomId(), chatSession.userId(), contentNode.asText());
        } catch (InvalidChatMessageException ex) {
            sendError(chatSession, ex.getCode(), ex.getMessage());
        } catch (ChatStorageException ex) {
            sendError(chatSession, ChatErrorCodes.SERVER_FAILURE, ChatErrorCodes.SERVER_FAILURE_TEXT);
        }
    }

    private void sendInvalidMessage(ChatSession chatSession) {
        sendError(chatSession, ChatErrorCodes.INVALID_MESSAGE, ChatErrorCodes.INVALID_MESSAGE_TEXT);
    }

    private void sendError(ChatSession chatSession, String code, String message) {
        try {
            var payload = serialize(ErrorFrame.of(code, message));
            chatSession.sendDirect(payload);
        } catch (RuntimeException ex) {
            log.error("Failed to send chat error frame room={} userId={}",
                    chatSession.roomId(), chatSession.userId(), ex);
        }
    }

    private void refreshPresence(ChatSession chatSession) {
        try {
            chatService.refreshPresence(chatSession.roomId(), chatSession.userId());
        } catch (RuntimeException ex) {
            log.warn("Chat presence refresh failed room={} userId={}", chatSession.roomId(), chatSession.userId());
        }
    }

    private void onSessionFailure(ChatSession chatSession) {
        log.warn("Chat session transport failure room={} userId={}", chatSession.roomId(), chatSession.userId());
        cleanupSession(chatSession, closeStatusServerError());
    }

    private void cleanupSession(ChatSession chatSession, CloseStatus closeStatus) {
        if (!chatSession.claimCleanup()) {
            return;
        }
        chatSession.markClosed();
        var session = chatSession.webSocketSession();
        try {
            registry.removeSession(chatSession);
        } catch (RuntimeException ex) {
            log.error("Failed to remove chat session from registry room={} userId={}",
                    chatSession.roomId(), chatSession.userId(), ex);
        } finally {
            try {
                if (chatSession.isPresenceActive()) {
                    chatService.markOffline(chatSession.roomId(), chatSession.userId());
                }
            } catch (RuntimeException ex) {
                log.error("Failed to decrement chat presence room={} userId={}",
                        chatSession.roomId(), chatSession.userId(), ex);
            } finally {
                if (session.isOpen()) {
                    closeSession(session, closeStatus);
                }
                log.info("Chat session closed room={} userId={} closeCode={}",
                        chatSession.roomId(), chatSession.userId(), closeStatus.getCode());
            }
        }
    }

    private void closeSession(WebSocketSession session, CloseStatus closeStatus) {
        try {
            if (session.isOpen()) {
                session.close(closeStatus);
            }
        } catch (IOException ex) {
            log.warn("Failed to close chat session id={} closeCode={}", session.getId(), closeStatus.getCode(), ex);
        } catch (RuntimeException ex) {
            log.warn("Failed to close chat session id={} closeCode={}", session.getId(), closeStatus.getCode(), ex);
        }
    }

    private String serialize(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new ChatStorageException("Unable to serialize chat frame");
        }
    }

    private CloseStatus closeStatusServerError() {
        return new CloseStatus(ChatCloseCodes.SERVER_ERROR, ChatCloseCodes.REASON_SERVER_ERROR);
    }
}
