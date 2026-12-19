package za.co.speedoh.presence;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.util.UriComponentsBuilder;
import za.co.speedoh.chat.ChatCloseCodes;
import za.co.speedoh.chat.ChatValidation;
import za.co.speedoh.exceptions.ChatStorageException;
import za.co.speedoh.service.PresenceTicketService;

import java.util.Map;
import java.util.Objects;

@Component
public class PresenceHandshakeInterceptor implements HandshakeInterceptor {

    public static final String ATTR_USER_ID = "presence.userId";
    public static final String ATTR_REJECTION_CODE = "presence.rejectionCode";
    public static final String ATTR_REJECTION_REASON = "presence.rejectionReason";

    private static final Logger log = LoggerFactory.getLogger(PresenceHandshakeInterceptor.class);

    private final PresenceTicketService presenceTicketService;

    public PresenceHandshakeInterceptor(PresenceTicketService presenceTicketService) {
        this.presenceTicketService = presenceTicketService;
    }

    @Override
    public boolean beforeHandshake(ServerHttpRequest request,
                                   ServerHttpResponse response,
                                   WebSocketHandler wsHandler,
                                   Map<String, Object> attributes) {
        var queryParams = UriComponentsBuilder.fromUri(request.getURI())
                .build()
                .getQueryParams();
        var ticket = queryParams.getFirst("ticket");
        if (!ChatValidation.isValidTicket(ticket)) {
            log.debug("Rejecting presence handshake with missing or malformed ticket");
            return reject(attributes, ChatCloseCodes.UNAUTHORIZED, ChatCloseCodes.REASON_UNAUTHORIZED);
        }
        try {
            var payload = presenceTicketService.consumeTicket(ticket);
            if (payload.isEmpty() || Objects.isNull(payload.get()
                    .userId()) || payload.get()
                    .userId()
                    .isBlank()) {
                log.debug("Rejecting presence handshake with invalid ticket");
                return reject(attributes, ChatCloseCodes.UNAUTHORIZED, ChatCloseCodes.REASON_UNAUTHORIZED);
            }
            attributes.put(ATTR_USER_ID, payload.get()
                    .userId());
            return true;
        } catch (ChatStorageException ex) {
            log.error("Presence handshake ticket validation failed", ex);
            return reject(attributes, ChatCloseCodes.SERVER_ERROR, ChatCloseCodes.REASON_SERVER_ERROR);
        } catch (RuntimeException ex) {
            log.error("Unexpected presence handshake ticket validation failure", ex);
            return reject(attributes, ChatCloseCodes.SERVER_ERROR, ChatCloseCodes.REASON_SERVER_ERROR);
        }
    }

    @Override
    public void afterHandshake(ServerHttpRequest request,
                               ServerHttpResponse response,
                               WebSocketHandler wsHandler,
                               Exception exception) {
        // No-op: session rejection is applied in PresenceWebSocketHandler.afterConnectionEstablished.
    }

    private boolean reject(Map<String, Object> attributes, int code, String reason) {
        attributes.put(ATTR_REJECTION_CODE, code);
        attributes.put(ATTR_REJECTION_REASON, reason);
        return true;
    }
}
