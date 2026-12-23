package za.co.speedoh.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import za.co.speedoh.chat.ChatKeys;
import za.co.speedoh.chat.ChatValidation;
import za.co.speedoh.chat.model.PresenceEvent;
import za.co.speedoh.config.ChatProperties;
import za.co.speedoh.exceptions.ChatStorageException;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

@Service
public class PresenceService {

    private static final Logger log = LoggerFactory.getLogger(PresenceService.class);

    private final RedissonClient redissonClient;
    private final ObjectMapper objectMapper;
    private final ChatProperties chatProperties;

    public PresenceService(RedissonClient redissonClient,
                           ObjectMapper objectMapper,
                           ChatProperties chatProperties) {
        this.redissonClient = redissonClient;
        this.objectMapper = objectMapper;
        this.chatProperties = chatProperties;
    }

    public boolean markOnline(String userId) {
        ChatValidation.requireValidUserId(userId);
        var incremented = false;
        var onlinePublished = false;
        try {
            var connections = redissonClient.getAtomicLong(ChatKeys.presenceConnection(userId));
            var online = redissonClient.<String>getSetCache(ChatKeys.presenceOnline());
            var connectionCount = connections.incrementAndGet();
            incremented = true;
            var ttl = chatProperties.presenceTtl();
            connections.expire(ttl);
            online.add(userId, ttl.toMillis(), TimeUnit.MILLISECONDS);
            if (connectionCount == 1L) {
                var frameJson = serialize(PresenceEvent.online(userId));
                publishGlobal(frameJson, userId);
                onlinePublished = true;
                publishToUserRooms(userId, frameJson);
            }
            log.debug("Presence online userId={} connections={}", userId, connectionCount);
            return connectionCount == 1L;
        } catch (RuntimeException ex) {
            log.error("Failed to mark presence online userId={}", userId, ex);
            if (incremented) {
                rollbackOnlineQuietly(userId);
                if (onlinePublished) {
                    publishOfflineQuietly(userId);
                }
            }
            throw asStorageException(ex, "Unable to update presence");
        }
    }

    public void markOffline(String userId) {
        ChatValidation.requireValidUserId(userId);
        try {
            var connections = redissonClient.getAtomicLong(ChatKeys.presenceConnection(userId));
            var online = redissonClient.<String>getSetCache(ChatKeys.presenceOnline());
            var remaining = connections.decrementAndGet();
            if (remaining <= 0L) {
                connections.delete();
                online.remove(userId);
            }
            if (remaining == 0L) {
                var frameJson = serialize(PresenceEvent.offline(userId));
                publishGlobal(frameJson, userId);
                publishToUserRooms(userId, frameJson);
            }
            log.debug("Presence offline userId={} remaining={}", userId, remaining);
        } catch (RuntimeException ex) {
            log.error("Failed to mark presence offline userId={}", userId, ex);
            throw asStorageException(ex, "Unable to update presence");
        }
    }

    public void refresh(String userId) {
        ChatValidation.requireValidUserId(userId);
        boolean refreshed;
        try {
            var ttl = chatProperties.presenceTtl();
            refreshed = redissonClient.getAtomicLong(ChatKeys.presenceConnection(userId))
                    .expire(ttl);
            if (refreshed) {
                redissonClient.<String>getSetCache(ChatKeys.presenceOnline())
                        .add(userId, ttl.toMillis(), TimeUnit.MILLISECONDS);
            }
        } catch (RuntimeException ex) {
            log.error("Failed to refresh presence userId={}", userId, ex);
            throw asStorageException(ex, "Unable to refresh presence");
        }
        if (!refreshed) {
            markOnline(userId);
        }
    }

    public List<String> getOnlineUserIds() {
        try {
            return readOnlineSet().stream()
                    .filter(Objects::nonNull)
                    .filter(userId -> !userId.isBlank())
                    .distinct()
                    .sorted(PresenceService::compareUserIds)
                    .toList();
        } catch (RuntimeException ex) {
            log.error("Failed to read online presence users", ex);
            throw asStorageException(ex, "Unable to read presence");
        }
    }

    public boolean isOnline(String userId) {
        if (Objects.isNull(userId) || userId.isBlank()) {
            return false;
        }
        try {
            return readOnlineSet().contains(userId);
        } catch (RuntimeException ex) {
            log.error("Failed to read presence state userId={}", userId, ex);
            throw asStorageException(ex, "Unable to read presence");
        }
    }

    public List<String> onlineAmong(Collection<String> candidateUserIds) {
        if (Objects.isNull(candidateUserIds) || candidateUserIds.isEmpty()) {
            return List.of();
        }
        var candidates = candidateUserIds.stream()
                .filter(Objects::nonNull)
                .filter(userId -> !userId.isBlank())
                .collect(Collectors.toSet());
        if (candidates.isEmpty()) {
            return List.of();
        }
        var online = new HashSet<>(getOnlineUserIds());
        return candidates.stream()
                .filter(online::contains)
                .sorted(PresenceService::compareUserIds)
                .toList();
    }

    static int compareUserIds(String first, String second) {
        try {
            return Long.compare(Long.parseLong(first), Long.parseLong(second));
        } catch (NumberFormatException ex) {
            return first.compareTo(second);
        }
    }

    private Set<String> readOnlineSet() {
        return redissonClient.<String>getSetCache(ChatKeys.presenceOnline())
                .readAll();
    }

    private void publishGlobal(String frameJson, String userId) {
        try {
            redissonClient.getTopic(ChatKeys.presenceEvents())
                    .publish(frameJson);
        } catch (RuntimeException ex) {
            log.error("Failed to publish global presence event userId={}", userId, ex);
            throw asStorageException(ex, "Unable to publish presence event");
        }
    }

    private void publishToUserRooms(String userId, String frameJson) {
        try {
            for (var roomId : readUserRoomIds(userId)) {
                redissonClient.getTopic(ChatKeys.topic(roomId))
                        .publish(frameJson);
            }
        } catch (RuntimeException ex) {
            log.error("Failed to publish room presence event userId={}", userId, ex);
            throw asStorageException(ex, "Unable to publish presence event");
        }
    }

    private List<String> readUserRoomIds(String userId) {
        return redissonClient.<String>getSet(ChatKeys.userRooms(userId))
                .readAll()
                .stream()
                .filter(ChatValidation::isValidRoomId)
                .toList();
    }

    private void rollbackOnlineQuietly(String userId) {
        try {
            var connections = redissonClient.getAtomicLong(ChatKeys.presenceConnection(userId));
            var remaining = connections.decrementAndGet();
            if (remaining <= 0L) {
                connections.delete();
                redissonClient.<String>getSetCache(ChatKeys.presenceOnline())
                        .remove(userId);
            }
        } catch (RuntimeException ex) {
            log.error("Failed to roll back presence state userId={}", userId, ex);
        }
    }

    private void publishOfflineQuietly(String userId) {
        try {
            var frameJson = serialize(PresenceEvent.offline(userId));
            redissonClient.getTopic(ChatKeys.presenceEvents())
                    .publish(frameJson);
            for (var roomId : readUserRoomIds(userId)) {
                redissonClient.getTopic(ChatKeys.topic(roomId))
                        .publish(frameJson);
            }
        } catch (RuntimeException ex) {
            log.warn("Failed to publish best-effort offline presence userId={}", userId, ex);
        }
    }

    private String serialize(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new ChatStorageException("Unable to serialize presence event");
        }
    }

    private ChatStorageException asStorageException(RuntimeException ex, String message) {
        if (ex instanceof ChatStorageException storageException) {
            return storageException;
        }
        return new ChatStorageException(message, ex);
    }
}
