package za.co.speedoh.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import za.co.speedoh.chat.ChatValidation;
import za.co.speedoh.chat.TicketTokens;
import za.co.speedoh.config.FleetProperties;
import za.co.speedoh.dto.FleetTicketResponse;
import za.co.speedoh.exceptions.FleetStorageException;
import za.co.speedoh.fleet.FleetKeys;
import za.co.speedoh.fleet.model.FleetTicketPayload;

import java.util.Objects;
import java.util.Optional;

@Service
public class FleetTicketService {

    private static final Logger log = LoggerFactory.getLogger(FleetTicketService.class);

    private final RedissonClient redissonClient;
    private final ObjectMapper objectMapper;
    private final FleetProperties fleetProperties;

    public FleetTicketService(RedissonClient redissonClient,
                              ObjectMapper objectMapper,
                              FleetProperties fleetProperties) {
        this.redissonClient = redissonClient;
        this.objectMapper = objectMapper;
        this.fleetProperties = fleetProperties;
    }

    public FleetTicketResponse issueTicket(String userId) {
        ChatValidation.requireValidUserId(userId);
        var ticket = TicketTokens.generate();
        var payloadJson = serialize(new FleetTicketPayload(userId));
        try {
            redissonClient.<String>getBucket(FleetKeys.ticket(ticket))
                    .set(payloadJson, fleetProperties.ticketTtl());
        } catch (RuntimeException ex) {
            log.error("Failed to store fleet ticket userId={}", userId, ex);
            throw new FleetStorageException("Unable to issue fleet ticket", ex);
        }
        return new FleetTicketResponse(
                ticket,
                fleetProperties.ticketTtl()
                        .toSeconds()
        );
    }

    public Optional<FleetTicketPayload> consumeTicket(String ticket) {
        if (!ChatValidation.isValidTicket(ticket)) {
            return Optional.empty();
        }
        String payloadJson;
        try {
            payloadJson = redissonClient.<String>getBucket(FleetKeys.ticket(ticket))
                    .getAndDelete();
        } catch (RuntimeException ex) {
            log.error("Failed to consume fleet ticket", ex);
            throw new FleetStorageException("Unable to consume fleet ticket", ex);
        }
        if (Objects.isNull(payloadJson) || payloadJson.isBlank()) {
            return Optional.empty();
        }
        try {
            var payload = objectMapper.readValue(payloadJson, FleetTicketPayload.class);
            if (Objects.isNull(payload.userId()) || payload.userId()
                    .isBlank()) {
                log.warn("Discarded invalid fleet ticket payload");
                return Optional.empty();
            }
            return Optional.of(payload);
        } catch (JsonProcessingException ex) {
            log.warn("Discarded malformed fleet ticket payload");
            return Optional.empty();
        }
    }

    private String serialize(FleetTicketPayload payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            throw new FleetStorageException("Unable to serialize fleet ticket");
        }
    }
}
