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
import za.co.speedoh.config.ChatProperties;
import za.co.speedoh.exceptions.ChatStorageException;
import za.co.speedoh.exceptions.InvalidChatMessageException;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
public class ChatService {

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);

    private final RedissonClient redissonClient;
    private final ObjectMapper objectMapper;
    private final ChatProperties chatProperties;
    private final ChatRoomService chatRoomService;

    public ChatService(RedissonClient redissonClient,
                       ObjectMapper objectMapper,
                       ChatProperties chatProperties,
                       ChatRoomService chatRoomService) {
        this.redissonClient = redissonClient;
        this.objectMapper = objectMapper;
        this.chatProperties = chatProperties;
        this.chatRoomService = chatRoomService;
    }

    public ChatMessage sendMessage(String roomId, String senderId, String content) {
        ChatValidation.requireValidRoomId(roomId);
        ChatValidation.requireValidUserId(senderId);
        validateContent(content);
        chatRoomService.requireSendAccess(senderId, roomId);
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

    private void validateContent(String content) {
        if (Objects.isNull(content) || content.isBlank()) {
            throw InvalidChatMessageException.invalid();
        }
        if (content.length() > chatProperties.maxContentLength()) {
            throw InvalidChatMessageException.tooLong(chatProperties.maxContentLength());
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
}
