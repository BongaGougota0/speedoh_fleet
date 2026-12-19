package za.co.speedoh.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import za.co.speedoh.chat.ChatKeys;
import za.co.speedoh.chat.ChatValidation;
import za.co.speedoh.chat.TicketTokens;
import za.co.speedoh.chat.model.PresenceTicketPayload;
import za.co.speedoh.config.ChatProperties;
import za.co.speedoh.dto.PresenceTicketResponse;
import za.co.speedoh.exceptions.ChatStorageException;

import java.util.Objects;
import java.util.Optional;

@Service
public class PresenceTicketService {

    private static final Logger log = LoggerFactory.getLogger(PresenceTicketService.class);

    private final RedissonClient redissonClient;
    private final ObjectMapper objectMapper;
    private final ChatProperties chatProperties;

    public PresenceTicketService(RedissonClient redissonClient,
                                 ObjectMapper objectMapper,
                                 ChatProperties chatProperties) {
        this.redissonClient = redissonClient;
        this.objectMapper = objectMapper;
        this.chatProperties = chatProperties;
    }

    public PresenceTicketResponse issueTicket(String userId) {
        ChatValidation.requireValidUserId(userId);
        var ticket = TicketTokens.generate();
        var payloadJson = serialize(new PresenceTicketPayload(userId));
        try {
            redissonClient.<String>getBucket(ChatKeys.presenceTicket(ticket))
                    .set(payloadJson, chatProperties.ticketTtl());
        } catch (RuntimeException ex) {
            log.error("Failed to store presence ticket userId={}", userId, ex);
            throw new ChatStorageException("Unable to issue presence ticket", ex);
        }
        return new PresenceTicketResponse(
                ticket,
                chatProperties.ticketTtl()
                        .toSeconds()
        );
    }

    public Optional<PresenceTicketPayload> consumeTicket(String ticket) {
        if (!ChatValidation.isValidTicket(ticket)) {
            return Optional.empty();
        }
        String payloadJson;
        try {
            payloadJson = redissonClient.<String>getBucket(ChatKeys.presenceTicket(ticket))
                    .getAndDelete();
        } catch (RuntimeException ex) {
            log.error("Failed to consume presence ticket", ex);
            throw new ChatStorageException("Unable to consume presence ticket", ex);
        }
        if (Objects.isNull(payloadJson) || payloadJson.isBlank()) {
            return Optional.empty();
        }
        try {
            var payload = objectMapper.readValue(payloadJson, PresenceTicketPayload.class);
            if (Objects.isNull(payload.userId()) || payload.userId()
                    .isBlank()) {
                log.warn("Discarded invalid presence ticket payload");
                return Optional.empty();
            }
            return Optional.of(payload);
        } catch (JsonProcessingException ex) {
            log.warn("Discarded malformed presence ticket payload");
            return Optional.empty();
        }
    }

    private String serialize(PresenceTicketPayload payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            throw new ChatStorageException("Unable to serialize presence ticket");
        }
    }
}
