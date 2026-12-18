package za.co.speedoh.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import za.co.speedoh.chat.ChatKeys;
import za.co.speedoh.chat.ChatValidation;
import za.co.speedoh.chat.model.ChatMessage;
import za.co.speedoh.chat.model.MessageFrame;
import za.co.speedoh.chat.model.PresenceEvent;
import za.co.speedoh.config.ChatProperties;
import za.co.speedoh.exceptions.ChatStorageException;
import za.co.speedoh.exceptions.InvalidChatMessageException;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Service
public class ChatService {

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);

    private final RedissonClient redissonClient;
    private final ObjectMapper objectMapper;
    private final ChatProperties chatProperties;

    public ChatService(RedissonClient redissonClient,
                       ObjectMapper objectMapper,
                       ChatProperties chatProperties) {
        this.redissonClient = redissonClient;
        this.objectMapper = objectMapper;
        this.chatProperties = chatProperties;
    }

    public ChatMessage sendMessage(String roomId, String senderId, String content) {
        ChatValidation.requireValidRoomId(roomId);
        ChatValidation.requireValidUserId(senderId);
        validateContent(content);
        var message = new ChatMessage(
                UUID.randomUUID()
                        .toString(),
                roomId,
                senderId,
                content,
                Instant.now()
                        .truncatedTo(ChronoUnit.MILLIS)
        );
        var messageJson = serialize(message);
        var frameJson = serialize(MessageFrame.of(message));
        try {
            var history = redissonClient.<String>getList(ChatKeys.history(roomId));
            history.add(messageJson);
            history.trim(-chatProperties.historyLimit(), -1);
            var topic = redissonClient.getTopic(ChatKeys.topic(roomId));
            topic.publish(frameJson);
        } catch (RuntimeException ex) {
            log.error("Failed to store or publish chat message room={} senderId={}", roomId, senderId, ex);
            throw new ChatStorageException("Message could not be sent", ex);
        }
        log.debug("Published chat message id={} room={} senderId={}", message.id(), roomId, senderId);
        return message;
    }

    public List<ChatMessage> getHistory(String roomId) {
        ChatValidation.requireValidRoomId(roomId);
        try {
            var history = redissonClient.<String>getList(ChatKeys.history(roomId));
            var entries = history.readAll();
            var limit = chatProperties.historyLimit();
            var selected = entries.size() > limit
                    ? entries.subList(entries.size() - limit, entries.size())
                    : entries;
            return selected.stream()
                    .map(this::deserializeMessage)
                    .toList();
        } catch (ChatStorageException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            log.error("Failed to read chat history room={}", roomId, ex);
            throw new ChatStorageException("Unable to read chat history", ex);
        }
    }

    public List<String> getOnlineUsers(String roomId) {
        ChatValidation.requireValidRoomId(roomId);
        try {
            var presence = redissonClient.<String>getSetCache(ChatKeys.presence(roomId));
            return presence.readAll()
                    .stream()
                    .sorted()
                    .toList();
        } catch (RuntimeException ex) {
            log.error("Failed to read chat presence room={}", roomId, ex);
            throw new ChatStorageException("Unable to read chat presence", ex);
        }
    }

    public void markOnline(String roomId, String userId) {
        ChatValidation.requireValidRoomId(roomId);
        ChatValidation.requireValidUserId(userId);
        var presenceStateChanged = false;
        try {
            var connections = redissonClient.getAtomicLong(ChatKeys.connections(roomId, userId));
            var presence = redissonClient.<String>getSetCache(ChatKeys.presence(roomId));
            var connectionCount = connections.incrementAndGet();
            presenceStateChanged = true;
            connections.expire(chatProperties.presenceTtl());
            presence.add(userId, chatProperties.presenceTtl()
                    .toMillis(), TimeUnit.MILLISECONDS);
            if (connectionCount == 1L) {
                publishPresence(roomId, PresenceEvent.ONLINE, userId);
            }
            log.debug("Chat user online room={} userId={} connections={}", roomId, userId, connectionCount);
        } catch (RuntimeException ex) {
            log.error("Failed to mark chat user online room={} userId={}", roomId, userId, ex);
            if (presenceStateChanged) {
                rollbackOnlineQuietly(roomId, userId);
            }
            throw asStorageException(ex, "Unable to update chat presence");
        }
    }

    public void markOffline(String roomId, String userId) {
        ChatValidation.requireValidRoomId(roomId);
        ChatValidation.requireValidUserId(userId);
        try {
            var connections = redissonClient.getAtomicLong(ChatKeys.connections(roomId, userId));
            var remaining = connections.decrementAndGet();
            if (remaining <= 0L) {
                connections.delete();
                redissonClient.<String>getSetCache(ChatKeys.presence(roomId))
                        .remove(userId);
                publishPresence(roomId, PresenceEvent.OFFLINE, userId);
            }
            log.debug("Chat user offline room={} userId={} remaining={}", roomId, userId, remaining);
        } catch (RuntimeException ex) {
            log.error("Failed to mark chat user offline room={} userId={}", roomId, userId, ex);
            throw asStorageException(ex, "Unable to update chat presence");
        }
    }

    public void refreshPresence(String roomId, String userId) {
        ChatValidation.requireValidRoomId(roomId);
        ChatValidation.requireValidUserId(userId);
        try {
            var connections = redissonClient.getAtomicLong(ChatKeys.connections(roomId, userId));
            if (connections.expire(chatProperties.presenceTtl())) {
                redissonClient.<String>getSetCache(ChatKeys.presence(roomId))
                        .add(userId, chatProperties.presenceTtl()
                                .toMillis(), TimeUnit.MILLISECONDS);
            }
            log.debug("Refreshed chat presence room={} userId={}", roomId, userId);
        } catch (RuntimeException ex) {
            log.error("Failed to refresh chat presence room={} userId={}", roomId, userId, ex);
            throw asStorageException(ex, "Unable to refresh chat presence");
        }
    }

    private void validateContent(String content) {
        if (Objects.isNull(content) || content.isBlank()) {
            throw InvalidChatMessageException.invalid();
        }
        if (content.length() > chatProperties.maxContentLength()) {
            throw InvalidChatMessageException.tooLong(chatProperties.maxContentLength());
        }
    }

    private void publishPresence(String roomId, String event, String userId) {
        var frame = switch (event) {
            case PresenceEvent.ONLINE -> PresenceEvent.online(userId);
            case PresenceEvent.OFFLINE -> PresenceEvent.offline(userId);
            default -> throw new IllegalArgumentException("Unsupported presence event");
        };
        var frameJson = serialize(frame);
        try {
            redissonClient.getTopic(ChatKeys.topic(roomId))
                    .publish(frameJson);
        } catch (RuntimeException ex) {
            throw new ChatStorageException("Unable to publish chat presence", ex);
        }
    }

    private void rollbackOnlineQuietly(String roomId, String userId) {
        try {
            var connections = redissonClient.getAtomicLong(ChatKeys.connections(roomId, userId));
            var remaining = connections.decrementAndGet();
            if (remaining <= 0L) {
                connections.delete();
                redissonClient.<String>getSetCache(ChatKeys.presence(roomId))
                        .remove(userId);
            }
        } catch (RuntimeException ex) {
            log.error("Failed to roll back chat presence room={} userId={}", roomId, userId, ex);
        }
    }

    private ChatMessage deserializeMessage(String json) {
        try {
            return objectMapper.readValue(json, ChatMessage.class);
        } catch (JsonProcessingException ex) {
            log.error("Failed to deserialize chat history entry");
            throw new ChatStorageException("Unable to read chat history");
        }
    }

    private String serialize(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new ChatStorageException("Unable to serialize chat payload");
        }
    }

    private ChatStorageException asStorageException(RuntimeException ex, String message) {
        if (ex instanceof ChatStorageException storageException) {
            return storageException;
        }
        return new ChatStorageException(message, ex);
    }
}
