package za.co.speedoh.presence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.redisson.api.RTopic;
import org.redisson.api.RedissonClient;
import org.redisson.api.listener.MessageListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketSession;
import za.co.speedoh.chat.ChatKeys;
import za.co.speedoh.chat.ChatValidation;
import za.co.speedoh.chat.model.PresenceEvent;
import za.co.speedoh.exceptions.ChatStorageException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

@Component
public class PresenceSessionRegistry {

    private static final Logger log = LoggerFactory.getLogger(PresenceSessionRegistry.class);

    private final RedissonClient redissonClient;
    private final ObjectMapper objectMapper;
    private final Object lifecycleLock = new Object();
    private final Map<String, PresenceSession> sessions = new LinkedHashMap<>();
    private RTopic eventsTopic;
    private Integer listenerId;

    public PresenceSessionRegistry(RedissonClient redissonClient,
                                   ObjectMapper objectMapper) {
        this.redissonClient = redissonClient;
        this.objectMapper = objectMapper;
    }

    public PresenceSession register(WebSocketSession session,
                                    String userId,
                                    Consumer<PresenceSession> failureListener) {
        ChatValidation.requireValidUserId(userId);
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(failureListener, "failureListener");
        var presenceSession = new PresenceSession(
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
            sessions.put(presenceSession.sessionId(), presenceSession);
        }
        return presenceSession;
    }

    public boolean completeJoin(PresenceSession presenceSession, String snapshotPayload) {
        return presenceSession.completeJoin(snapshotPayload);
    }

    public void removeSession(PresenceSession presenceSession) {
        RTopic topicToUnsubscribe = null;
        Integer listenerToRemove = null;
        synchronized (lifecycleLock) {
            var removed = sessions.remove(presenceSession.sessionId(), presenceSession);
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
                log.error("Failed to remove presence events listener", ex);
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
            var topic = redissonClient.getTopic(ChatKeys.presenceEvents());
            MessageListener<String> listener = (channel, message) -> onTopicMessage(message);
            var id = topic.addListener(String.class, listener);
            eventsTopic = topic;
            listenerId = id;
        } catch (RuntimeException ex) {
            log.error("Failed to subscribe to presence events topic", ex);
            throw new ChatStorageException("Unable to subscribe to presence events", ex);
        }
    }

    private void onTopicMessage(String payload) {
        if (!isValidPresencePayload(payload)) {
            return;
        }
        List<PresenceSession> snapshot;
        synchronized (lifecycleLock) {
            snapshot = List.copyOf(sessions.values());
        }
        snapshot.forEach(presenceSession -> presenceSession.deliver(payload));
    }

    private boolean isValidPresencePayload(String payload) {
        try {
            var root = objectMapper.readTree(payload);
            if (Objects.isNull(root) || !root.isObject()) {
                log.warn("Ignoring malformed presence topic frame");
                return false;
            }
            var typeNode = root.get("type");
            if (Objects.isNull(typeNode) || !typeNode.isTextual()
                    || !PresenceEvent.TYPE.equals(typeNode.asText())) {
                log.warn("Ignoring unknown presence topic frame");
                return false;
            }
            var eventNode = root.get("event");
            if (Objects.isNull(eventNode) || !eventNode.isTextual()
                    || (!PresenceEvent.ONLINE.equals(eventNode.asText())
                    && !PresenceEvent.OFFLINE.equals(eventNode.asText()))) {
                log.warn("Ignoring malformed presence topic event");
                return false;
            }
            var userIdNode = root.get("userId");
            if (Objects.isNull(userIdNode) || !userIdNode.isTextual()
                    || userIdNode.asText()
                    .isBlank()) {
                log.warn("Ignoring malformed presence topic user");
                return false;
            }
            return true;
        } catch (JsonProcessingException ex) {
            log.warn("Ignoring malformed presence topic frame");
            return false;
        }
    }
}
