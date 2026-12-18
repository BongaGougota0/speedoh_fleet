package za.co.speedoh.chat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.socket.WebSocketHandler;
import za.co.speedoh.chat.model.ChatTicketPayload;
import za.co.speedoh.exceptions.ChatStorageException;
import za.co.speedoh.service.ChatTicketService;

import java.net.URI;
import java.util.HashMap;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChatHandshakeInterceptorTest {

    private static final String VALID_TICKET = "a".repeat(43);

    @Mock
    private ChatTicketService chatTicketService;

    private final ServerHttpResponse response = mock(ServerHttpResponse.class);
    private final WebSocketHandler handler = mock(WebSocketHandler.class);

    @Test
    void rejectsMissingOrInvalidRoomBeforeConsumingTicket() {
        var interceptor = new ChatHandshakeInterceptor(chatTicketService);
        var attributes = new HashMap<String, Object>();

        var accepted = interceptor.beforeHandshake(
                request("/chat?ticket=" + VALID_TICKET),
                response,
                handler,
                attributes
        );

        assertThat(accepted).isTrue();
        assertThat(attributes).containsEntry(ChatHandshakeInterceptor.ATTR_REJECTION_CODE, 4002);
        assertThat(attributes).containsEntry(ChatHandshakeInterceptor.ATTR_REJECTION_REASON, "Invalid room");
        verify(chatTicketService, never()).consumeTicket(anyString());
    }

    @Test
    void rejectsInvalidRoomBeforeConsumingTicket() {
        var interceptor = new ChatHandshakeInterceptor(chatTicketService);
        var attributes = new HashMap<String, Object>();

        interceptor.beforeHandshake(request("/chat?room=bad%20room&ticket=" + VALID_TICKET),
                response, handler, attributes);

        assertThat(attributes).containsEntry(ChatHandshakeInterceptor.ATTR_REJECTION_CODE, 4002);
        verify(chatTicketService, never()).consumeTicket(anyString());
    }

    @Test
    void rejectsMissingOrMalformedTicket() {
        var interceptor = new ChatHandshakeInterceptor(chatTicketService);
        var attributes = new HashMap<String, Object>();

        interceptor.beforeHandshake(request("/chat?room=general"), response, handler, attributes);

        assertThat(attributes).containsEntry(ChatHandshakeInterceptor.ATTR_REJECTION_CODE, 4001);
        verify(chatTicketService, never()).consumeTicket(anyString());
    }

    @Test
    void acceptsValidTicketAndStoresIdentityAttributes() {
        var interceptor = new ChatHandshakeInterceptor(chatTicketService);
        var attributes = new HashMap<String, Object>();
        when(chatTicketService.consumeTicket(VALID_TICKET))
                .thenReturn(Optional.of(new ChatTicketPayload("7", "general")));

        var accepted = interceptor.beforeHandshake(
                request("/chat?room=general&ticket=" + VALID_TICKET),
                response,
                handler,
                attributes
        );

        assertThat(accepted).isTrue();
        assertThat(attributes).containsEntry(ChatHandshakeInterceptor.ATTR_USER_ID, "7");
        assertThat(attributes).containsEntry(ChatHandshakeInterceptor.ATTR_ROOM_ID, "general");
        assertThat(attributes).doesNotContainKey(ChatHandshakeInterceptor.ATTR_REJECTION_CODE);
    }

    @Test
    void rejectsUnknownOrExpiredTicket() {
        var interceptor = new ChatHandshakeInterceptor(chatTicketService);
        var attributes = new HashMap<String, Object>();
        when(chatTicketService.consumeTicket(VALID_TICKET)).thenReturn(Optional.empty());

        interceptor.beforeHandshake(request("/chat?room=general&ticket=" + VALID_TICKET),
                response, handler, attributes);

        assertThat(attributes).containsEntry(ChatHandshakeInterceptor.ATTR_REJECTION_CODE, 4001);
    }

    @Test
    void rejectsRoomMismatchAfterTicketConsumption() {
        var interceptor = new ChatHandshakeInterceptor(chatTicketService);
        var attributes = new HashMap<String, Object>();
        when(chatTicketService.consumeTicket(VALID_TICKET))
                .thenReturn(Optional.of(new ChatTicketPayload("7", "other-room")));

        interceptor.beforeHandshake(request("/chat?room=general&ticket=" + VALID_TICKET),
                response, handler, attributes);

        assertThat(attributes).containsEntry(ChatHandshakeInterceptor.ATTR_REJECTION_CODE, 4001);
        assertThat(attributes).doesNotContainKey(ChatHandshakeInterceptor.ATTR_USER_ID);
    }

    @Test
    void rejectsWithServerErrorWhenTicketStorageFails() {
        var interceptor = new ChatHandshakeInterceptor(chatTicketService);
        var attributes = new HashMap<String, Object>();
        when(chatTicketService.consumeTicket(VALID_TICKET))
                .thenThrow(new ChatStorageException("redis unavailable"));

        interceptor.beforeHandshake(request("/chat?room=general&ticket=" + VALID_TICKET),
                response, handler, attributes);

        assertThat(attributes).containsEntry(ChatHandshakeInterceptor.ATTR_REJECTION_CODE, 1011);
    }

    private ServerHttpRequest request(String pathAndQuery) {
        var request = mock(ServerHttpRequest.class);
        when(request.getURI()).thenReturn(URI.create("ws://localhost" + pathAndQuery));
        return request;
    }
}
