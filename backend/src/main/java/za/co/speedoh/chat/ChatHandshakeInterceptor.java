package za.co.speedoh.chat;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.util.UriComponentsBuilder;
import za.co.speedoh.exceptions.ChatStorageException;
import za.co.speedoh.service.ChatTicketService;

import java.util.Map;

@Component
public class ChatHandshakeInterceptor implements HandshakeInterceptor {

    public static final String ATTR_USER_ID = "chat.userId";
    public static final String ATTR_ROOM_ID = "chat.roomId";
    public static final String ATTR_REJECTION_CODE = "chat.rejectionCode";
    public static final String ATTR_REJECTION_REASON = "chat.rejectionReason";

    private static final Logger log = LoggerFactory.getLogger(ChatHandshakeInterceptor.class);

    private final ChatTicketService chatTicketService;

    public ChatHandshakeInterceptor(ChatTicketService chatTicketService) {
        this.chatTicketService = chatTicketService;
    }

    @Override
    public boolean beforeHandshake(ServerHttpRequest request,
                                   ServerHttpResponse response,
                                   WebSocketHandler wsHandler,
                                   Map<String, Object> attributes) {
        var queryParams = UriComponentsBuilder.fromUri(request.getURI())
                .build()
                .getQueryParams();
        var roomId = queryParams.getFirst("room");
        if (!ChatValidation.isValidRoomId(roomId)) {
            log.debug("Rejecting chat handshake with invalid or missing room");
            return reject(attributes, ChatCloseCodes.INVALID_ROOM, ChatCloseCodes.REASON_INVALID_ROOM);
        }
        var ticket = queryParams.getFirst("ticket");
        if (!ChatValidation.isValidTicket(ticket)) {
            log.debug("Rejecting chat handshake with missing or malformed ticket room={}", roomId);
            return reject(attributes, ChatCloseCodes.UNAUTHORIZED, ChatCloseCodes.REASON_UNAUTHORIZED);
        }
        try {
            var payload = chatTicketService.consumeTicket(ticket);
            if (payload.isEmpty() || !roomId.equals(payload.get()
                    .roomId())) {
                log.debug("Rejecting chat handshake with invalid ticket room={}", roomId);
                return reject(attributes, ChatCloseCodes.UNAUTHORIZED, ChatCloseCodes.REASON_UNAUTHORIZED);
            }
            attributes.put(ATTR_ROOM_ID, roomId);
            attributes.put(ATTR_USER_ID, payload.get()
                    .userId());
            return true;
        } catch (ChatStorageException ex) {
            log.error("Chat handshake ticket validation failed room={}", roomId, ex);
            return reject(attributes, ChatCloseCodes.SERVER_ERROR, ChatCloseCodes.REASON_SERVER_ERROR);
        } catch (RuntimeException ex) {
            log.error("Unexpected chat handshake ticket validation failure room={}", roomId, ex);
            return reject(attributes, ChatCloseCodes.SERVER_ERROR, ChatCloseCodes.REASON_SERVER_ERROR);
        }
    }

    @Override
    public void afterHandshake(ServerHttpRequest request,
                               ServerHttpResponse response,
                               WebSocketHandler wsHandler,
                               Exception exception) {
        // No-op: session rejection is applied in ChatWebSocketHandler.afterConnectionEstablished.
    }

    private boolean reject(Map<String, Object> attributes, int code, String reason) {
        attributes.put(ATTR_REJECTION_CODE, code);
        attributes.put(ATTR_REJECTION_REASON, reason);
        return true;
    }
}
