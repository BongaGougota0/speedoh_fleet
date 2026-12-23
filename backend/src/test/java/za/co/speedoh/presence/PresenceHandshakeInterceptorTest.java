package za.co.speedoh.presence;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.socket.WebSocketHandler;
import za.co.speedoh.chat.model.PresenceTicketPayload;
import za.co.speedoh.exceptions.ChatStorageException;
import za.co.speedoh.service.PresenceTicketService;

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
class PresenceHandshakeInterceptorTest {

    private static final String VALID_TICKET = "a".repeat(43);

    @Mock
    private PresenceTicketService presenceTicketService;

    private final ServerHttpResponse response = mock(ServerHttpResponse.class);
    private final WebSocketHandler handler = mock(WebSocketHandler.class);

    @Test
    void rejectsMissingTicketWithoutConsuming() {
        var interceptor = new PresenceHandshakeInterceptor(presenceTicketService);
        var attributes = new HashMap<String, Object>();

        var accepted = interceptor.beforeHandshake(
                request("/presence"),
                response,
                handler,
                attributes
        );

        assertThat(accepted).isTrue();
        assertThat(attributes).containsEntry(PresenceHandshakeInterceptor.ATTR_REJECTION_CODE, 4001);
        assertThat(attributes).containsEntry(PresenceHandshakeInterceptor.ATTR_REJECTION_REASON, "Unauthorized");
        assertThat(attributes).doesNotContainKey(PresenceHandshakeInterceptor.ATTR_USER_ID);
        verify(presenceTicketService, never()).consumeTicket(anyString());
    }

    @Test
    void rejectsMalformedTicketWithoutConsuming() {
        var interceptor = new PresenceHandshakeInterceptor(presenceTicketService);
        var attributes = new HashMap<String, Object>();

        interceptor.beforeHandshake(
                request("/presence?ticket=short"),
                response,
                handler,
                attributes
        );

        assertThat(attributes).containsEntry(PresenceHandshakeInterceptor.ATTR_REJECTION_CODE, 4001);
        verify(presenceTicketService, never()).consumeTicket(anyString());
    }

    @Test
    void acceptsValidTicketAndStoresPresenceUserId() {
        var interceptor = new PresenceHandshakeInterceptor(presenceTicketService);
        var attributes = new HashMap<String, Object>();
        when(presenceTicketService.consumeTicket(VALID_TICKET))
                .thenReturn(Optional.of(new PresenceTicketPayload("7")));

        var accepted = interceptor.beforeHandshake(
                request("/presence?ticket=" + VALID_TICKET),
                response,
                handler,
                attributes
        );

        assertThat(accepted).isTrue();
        assertThat(attributes).containsEntry(PresenceHandshakeInterceptor.ATTR_USER_ID, "7");
        assertThat(attributes).doesNotContainKey(PresenceHandshakeInterceptor.ATTR_REJECTION_CODE);
        verify(presenceTicketService).consumeTicket(VALID_TICKET);
    }

    @Test
    void rejectsUnknownOrExpiredTicket() {
        var interceptor = new PresenceHandshakeInterceptor(presenceTicketService);
        var attributes = new HashMap<String, Object>();
        when(presenceTicketService.consumeTicket(VALID_TICKET)).thenReturn(Optional.empty());

        interceptor.beforeHandshake(
                request("/presence?ticket=" + VALID_TICKET),
                response,
                handler,
                attributes
        );

        assertThat(attributes).containsEntry(PresenceHandshakeInterceptor.ATTR_REJECTION_CODE, 4001);
        assertThat(attributes).doesNotContainKey(PresenceHandshakeInterceptor.ATTR_USER_ID);
    }

    @Test
    void rejectsTicketWithBlankUserId() {
        var interceptor = new PresenceHandshakeInterceptor(presenceTicketService);
        var attributes = new HashMap<String, Object>();
        when(presenceTicketService.consumeTicket(VALID_TICKET))
                .thenReturn(Optional.of(new PresenceTicketPayload("  ")));

        interceptor.beforeHandshake(
                request("/presence?ticket=" + VALID_TICKET),
                response,
                handler,
                attributes
        );

        assertThat(attributes).containsEntry(PresenceHandshakeInterceptor.ATTR_REJECTION_CODE, 4001);
        assertThat(attributes).doesNotContainKey(PresenceHandshakeInterceptor.ATTR_USER_ID);
    }

    @Test
    void rejectsWithServerErrorWhenTicketStorageFails() {
        var interceptor = new PresenceHandshakeInterceptor(presenceTicketService);
        var attributes = new HashMap<String, Object>();
        when(presenceTicketService.consumeTicket(VALID_TICKET))
                .thenThrow(new ChatStorageException("redis unavailable"));

        interceptor.beforeHandshake(
                request("/presence?ticket=" + VALID_TICKET),
                response,
                handler,
                attributes
        );

        assertThat(attributes).containsEntry(PresenceHandshakeInterceptor.ATTR_REJECTION_CODE, 1011);
        assertThat(attributes).containsEntry(PresenceHandshakeInterceptor.ATTR_REJECTION_REASON, "Server error");
        assertThat(attributes).doesNotContainKey(PresenceHandshakeInterceptor.ATTR_USER_ID);
    }

    @Test
    void rejectsWithServerErrorWhenConsumeThrowsUnexpectedly() {
        var interceptor = new PresenceHandshakeInterceptor(presenceTicketService);
        var attributes = new HashMap<String, Object>();
        when(presenceTicketService.consumeTicket(VALID_TICKET))
                .thenThrow(new IllegalStateException("unexpected"));

        interceptor.beforeHandshake(
                request("/presence?ticket=" + VALID_TICKET),
                response,
                handler,
                attributes
        );

        assertThat(attributes).containsEntry(PresenceHandshakeInterceptor.ATTR_REJECTION_CODE, 1011);
    }

    private ServerHttpRequest request(String pathAndQuery) {
        var request = mock(ServerHttpRequest.class);
        when(request.getURI()).thenReturn(URI.create("ws://localhost" + pathAndQuery));
        return request;
    }
}
