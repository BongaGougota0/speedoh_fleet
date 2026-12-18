package za.co.speedoh.chat;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.redisson.api.RTopic;
import org.redisson.api.RedissonClient;
import org.redisson.api.listener.MessageListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketSession;
import za.co.speedoh.chat.model.PresenceEvent;
import za.co.speedoh.exceptions.ChatStorageException;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

@Component
public class ChatRoomRegistry {

    private static final Logger log = LoggerFactory.getLogger(ChatRoomRegistry.class);

    private final RedissonClient redissonClient;
    private final ObjectMapper objectMapper;
    private final Object lifecycleLock = new Object();
    private final Map<String, RoomState> rooms = new HashMap<>();

    public ChatRoomRegistry(RedissonClient redissonClient,
                            ObjectMapper objectMapper) {
        this.redissonClient = redissonClient;
        this.objectMapper = objectMapper;
    }

    public ChatSession register(WebSocketSession session,
                                String roomId,
                                String userId,
                                Consumer<ChatSession> failureListener) {
        ChatValidation.requireValidRoomId(roomId);
        ChatValidation.requireValidUserId(userId);
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(failureListener, "failureListener");
        var chatSession = new ChatSession(
                session,
                roomId,
                userId,
                failed -> {
                    removeSession(failed);
                    failureListener.accept(failed);
                }
        );
        synchronized (lifecycleLock) {
            var room = rooms.get(roomId);
            if (Objects.isNull(room)) {
                room = createRoom(roomId);
                rooms.put(roomId, room);
            }
            room.sessions.put(chatSession.sessionId(), chatSession);
        }
        return chatSession;
    }

    public boolean completeJoin(ChatSession chatSession,
                                String onlineUsersPayload,
                                String historyPayload,
                                Set<String> historyMessageIds) {
        return chatSession.completeJoin(onlineUsersPayload, historyPayload, historyMessageIds);
    }

    public void removeSession(ChatSession chatSession) {
        RTopic topicToUnsubscribe = null;
        Integer listenerToRemove = null;
        synchronized (lifecycleLock) {
            var room = rooms.get(chatSession.roomId());
            if (Objects.isNull(room)) {
                return;
            }
            var removed = room.sessions.remove(chatSession.sessionId(), chatSession);
            if (removed && room.sessions.isEmpty()) {
                rooms.remove(chatSession.roomId());
                topicToUnsubscribe = room.topic;
                listenerToRemove = room.listenerId;
            }
        }
        if (Objects.nonNull(topicToUnsubscribe) && Objects.nonNull(listenerToRemove)) {
            try {
                topicToUnsubscribe.removeListener(listenerToRemove);
            } catch (RuntimeException ex) {
                log.error("Failed to remove chat room listener room={}", chatSession.roomId(), ex);
            }
        }
    }

    int localSessionCount(String roomId) {
        synchronized (lifecycleLock) {
            var room = rooms.get(roomId);
            return Objects.isNull(room) ? 0 : room.sessions.size();
        }
    }

    private RoomState createRoom(String roomId) {
        var room = new RoomState(roomId);
        try {
            var topic = redissonClient.getTopic(ChatKeys.topic(roomId));
            MessageListener<String> listener = (channel, message) -> onTopicMessage(room, message);
            var listenerId = topic.addListener(String.class, listener);
            room.topic = topic;
            room.listenerId = listenerId;
            return room;
        } catch (RuntimeException ex) {
            log.error("Failed to subscribe to chat room topic room={}", roomId, ex);
            throw new ChatStorageException("Unable to subscribe to chat room", ex);
        }
    }

    private void onTopicMessage(RoomState room, String payload) {
        var parsed = parseTopicFrame(room.roomId, payload);
        if (parsed.isEmpty()) {
            return;
        }
        var frame = parsed.get();
        List<ChatSession> snapshot;
        synchronized (lifecycleLock) {
            snapshot = List.copyOf(room.sessions.values());
        }
        snapshot.stream()
                .forEach(chatSession -> chatSession.deliver(frame.payload(), frame.messageId()));
    }

    private Optional<LiveFrame> parseTopicFrame(String roomId, String payload) {
        try {
            var root = objectMapper.readTree(payload);
            if (Objects.isNull(root) || !root.isObject()) {
                log.warn("Ignoring chat topic frame without object room={}", roomId);
                return Optional.empty();
            }
            var typeNode = root.get("type");
            if (Objects.isNull(typeNode) || !typeNode.isTextual()) {
                log.warn("Ignoring chat topic frame without type room={}", roomId);
                return Optional.empty();
            }
            var type = typeNode.asText();
            if ("MESSAGE".equals(type)) {
                var idNode = root.path("message")
                        .path("id");
                if (!idNode.isTextual() || idNode.asText()
                        .isBlank()) {
                    log.warn("Ignoring chat MESSAGE topic frame without id room={}", roomId);
                    return Optional.empty();
                }
                return Optional.of(new LiveFrame(payload, idNode.asText()));
            }
            if (PresenceEvent.TYPE.equals(type)) {
                return Optional.of(new LiveFrame(payload, null));
            }
            log.warn("Ignoring unknown chat topic frame type room={}", roomId);
            return Optional.empty();
        } catch (JsonProcessingException ex) {
            log.warn("Ignoring malformed chat topic frame room={}", roomId);
            return Optional.empty();
        }
    }

    private static final class RoomState {

        private final String roomId;
        private final Map<String, ChatSession> sessions = new LinkedHashMap<>();
        private RTopic topic;
        private Integer listenerId;

        private RoomState(String roomId) {
            this.roomId = roomId;
        }
    }

    private record LiveFrame(String payload, String messageId) {
    }
}
