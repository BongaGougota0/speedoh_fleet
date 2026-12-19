package za.co.speedoh.fleet;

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
import za.co.speedoh.exceptions.FleetStorageException;
import za.co.speedoh.service.FleetTicketService;

import java.util.Map;
import java.util.Objects;

@Component
public class FleetHandshakeInterceptor implements HandshakeInterceptor {

    public static final String ATTR_USER_ID = "fleet.userId";
    public static final String ATTR_REJECTION_CODE = "fleet.rejectionCode";
    public static final String ATTR_REJECTION_REASON = "fleet.rejectionReason";

    private static final Logger log = LoggerFactory.getLogger(FleetHandshakeInterceptor.class);

    private final FleetTicketService fleetTicketService;

    public FleetHandshakeInterceptor(FleetTicketService fleetTicketService) {
        this.fleetTicketService = fleetTicketService;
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
            log.debug("Rejecting fleet handshake with missing or malformed ticket");
            return reject(attributes, ChatCloseCodes.UNAUTHORIZED, ChatCloseCodes.REASON_UNAUTHORIZED);
        }
        try {
            var payload = fleetTicketService.consumeTicket(ticket);
            if (payload.isEmpty() || Objects.isNull(payload.get()
                    .userId()) || payload.get()
                    .userId()
                    .isBlank()) {
                log.debug("Rejecting fleet handshake with invalid ticket");
                return reject(attributes, ChatCloseCodes.UNAUTHORIZED, ChatCloseCodes.REASON_UNAUTHORIZED);
            }
            attributes.put(ATTR_USER_ID, payload.get()
                    .userId());
            return true;
        } catch (FleetStorageException ex) {
            log.error("Fleet handshake ticket validation failed", ex);
            return reject(attributes, ChatCloseCodes.SERVER_ERROR, ChatCloseCodes.REASON_SERVER_ERROR);
        } catch (RuntimeException ex) {
            log.error("Unexpected fleet handshake ticket validation failure", ex);
            return reject(attributes, ChatCloseCodes.SERVER_ERROR, ChatCloseCodes.REASON_SERVER_ERROR);
        }
    }

    @Override
    public void afterHandshake(ServerHttpRequest request,
                               ServerHttpResponse response,
                               WebSocketHandler wsHandler,
                               Exception exception) {
        // No-op: session rejection is applied in FleetWebSocketHandler.afterConnectionEstablished.
    }

    private boolean reject(Map<String, Object> attributes, int code, String reason) {
        attributes.put(ATTR_REJECTION_CODE, code);
        attributes.put(ATTR_REJECTION_REASON, reason);
        return true;
    }
}
