package za.co.speedoh.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import za.co.speedoh.chat.ChatKeys;
import za.co.speedoh.chat.ChatValidation;
import za.co.speedoh.chat.model.ChatTicketPayload;
import za.co.speedoh.config.ChatProperties;
import za.co.speedoh.dto.ChatTicketResponse;
import za.co.speedoh.exceptions.ChatStorageException;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Objects;
import java.util.Optional;

@Service
public class ChatTicketService {

    private static final Logger log = LoggerFactory.getLogger(ChatTicketService.class);
    private static final int TICKET_BYTES = 32;

    private final RedissonClient redissonClient;
    private final ObjectMapper objectMapper;
    private final ChatProperties chatProperties;
    private final SecureRandom secureRandom = new SecureRandom();

    public ChatTicketService(RedissonClient redissonClient,
                             ObjectMapper objectMapper,
                             ChatProperties chatProperties) {
        this.redissonClient = redissonClient;
        this.objectMapper = objectMapper;
        this.chatProperties = chatProperties;
    }

    public ChatTicketResponse issueTicket(String userId, String roomId) {
        ChatValidation.requireValidUserId(userId);
        ChatValidation.requireValidRoomId(roomId);
        var ticket = generateTicket();
        var payload = new ChatTicketPayload(userId, roomId);
        var payloadJson = serialize(payload);
        try {
            redissonClient.<String>getBucket(ChatKeys.ticket(ticket))
                    .set(payloadJson, chatProperties.ticketTtl());
        } catch (RuntimeException ex) {
            log.error("Failed to store chat ticket room={} userId={}", roomId, userId, ex);
            throw new ChatStorageException("Unable to issue chat ticket", ex);
        }
        return new ChatTicketResponse(ticket, roomId, chatProperties.ticketTtl()
                .toSeconds());
    }

    public Optional<ChatTicketPayload> consumeTicket(String ticket) {
        if (!ChatValidation.isValidTicket(ticket)) {
            return Optional.empty();
        }
        String payloadJson;
        try {
            payloadJson = redissonClient.<String>getBucket(ChatKeys.ticket(ticket))
                    .getAndDelete();
        } catch (RuntimeException ex) {
            log.error("Failed to consume chat ticket", ex);
            throw new ChatStorageException("Unable to consume chat ticket", ex);
        }
        if (Objects.isNull(payloadJson) || payloadJson.isBlank()) {
            return Optional.empty();
        }
        try {
            var payload = objectMapper.readValue(payloadJson, ChatTicketPayload.class);
            if (Objects.isNull(payload.userId()) || payload.userId()
                    .isBlank() || !ChatValidation.isValidRoomId(payload.roomId())) {
                log.warn("Discarded invalid chat ticket payload");
                return Optional.empty();
            }
            return Optional.of(payload);
        } catch (JsonProcessingException ex) {
            log.warn("Discarded malformed chat ticket payload");
            return Optional.empty();
        }
    }

    private String generateTicket() {
        var bytes = new byte[TICKET_BYTES];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(bytes);
    }

    private String serialize(ChatTicketPayload payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            throw new ChatStorageException("Unable to serialize chat ticket");
        }
    }
}
