package za.co.speedoh.fleet;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.socket.WebSocketHandler;
import za.co.speedoh.exceptions.FleetStorageException;
import za.co.speedoh.fleet.model.FleetTicketPayload;
import za.co.speedoh.service.FleetTicketService;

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
class FleetHandshakeInterceptorTest {

    private static final String VALID_TICKET = "a".repeat(43);

    @Mock
    private FleetTicketService fleetTicketService;

    private final ServerHttpResponse response = mock(ServerHttpResponse.class);
    private final WebSocketHandler handler = mock(WebSocketHandler.class);

    @Test
    void rejectsMissingTicketWithoutConsuming() {
        var interceptor = new FleetHandshakeInterceptor(fleetTicketService);
        var attributes = new HashMap<String, Object>();

        var accepted = interceptor.beforeHandshake(
                request("/fleet"),
                response,
                handler,
                attributes
        );

        assertThat(accepted).isTrue();
        assertThat(attributes).containsEntry(FleetHandshakeInterceptor.ATTR_REJECTION_CODE, 4001);
        assertThat(attributes).containsEntry(FleetHandshakeInterceptor.ATTR_REJECTION_REASON, "Unauthorized");
        assertThat(attributes).doesNotContainKey(FleetHandshakeInterceptor.ATTR_USER_ID);
        verify(fleetTicketService, never()).consumeTicket(anyString());
    }

    @Test
    void rejectsMalformedTicketWithoutConsuming() {
        var interceptor = new FleetHandshakeInterceptor(fleetTicketService);
        var attributes = new HashMap<String, Object>();

        interceptor.beforeHandshake(
                request("/fleet?ticket=short"),
                response,
                handler,
                attributes
        );

        assertThat(attributes).containsEntry(FleetHandshakeInterceptor.ATTR_REJECTION_CODE, 4001);
        assertThat(attributes).containsEntry(FleetHandshakeInterceptor.ATTR_REJECTION_REASON, "Unauthorized");
        verify(fleetTicketService, never()).consumeTicket(anyString());
    }

    @Test
    void acceptsValidTicketAndStoresFleetUserId() {
        var interceptor = new FleetHandshakeInterceptor(fleetTicketService);
        var attributes = new HashMap<String, Object>();
        when(fleetTicketService.consumeTicket(VALID_TICKET))
                .thenReturn(Optional.of(new FleetTicketPayload("7")));

        var accepted = interceptor.beforeHandshake(
                request("/fleet?ticket=" + VALID_TICKET),
                response,
                handler,
                attributes
        );

        assertThat(accepted).isTrue();
        assertThat(attributes).containsEntry(FleetHandshakeInterceptor.ATTR_USER_ID, "7");
        assertThat(attributes).doesNotContainKey(FleetHandshakeInterceptor.ATTR_REJECTION_CODE);
        verify(fleetTicketService).consumeTicket(VALID_TICKET);
    }

    @Test
    void rejectsUnknownOrExpiredTicket() {
        var interceptor = new FleetHandshakeInterceptor(fleetTicketService);
        var attributes = new HashMap<String, Object>();
        when(fleetTicketService.consumeTicket(VALID_TICKET)).thenReturn(Optional.empty());

        interceptor.beforeHandshake(
                request("/fleet?ticket=" + VALID_TICKET),
                response,
                handler,
                attributes
        );

        assertThat(attributes).containsEntry(FleetHandshakeInterceptor.ATTR_REJECTION_CODE, 4001);
        assertThat(attributes).containsEntry(FleetHandshakeInterceptor.ATTR_REJECTION_REASON, "Unauthorized");
        assertThat(attributes).doesNotContainKey(FleetHandshakeInterceptor.ATTR_USER_ID);
    }

    @Test
    void rejectsTicketWithBlankUserId() {
        var interceptor = new FleetHandshakeInterceptor(fleetTicketService);
        var attributes = new HashMap<String, Object>();
        when(fleetTicketService.consumeTicket(VALID_TICKET))
                .thenReturn(Optional.of(new FleetTicketPayload("  ")));

        interceptor.beforeHandshake(
                request("/fleet?ticket=" + VALID_TICKET),
                response,
                handler,
                attributes
        );

        assertThat(attributes).containsEntry(FleetHandshakeInterceptor.ATTR_REJECTION_CODE, 4001);
        assertThat(attributes).doesNotContainKey(FleetHandshakeInterceptor.ATTR_USER_ID);
    }

    @Test
    void rejectsWithServerErrorWhenTicketStorageFails() {
        var interceptor = new FleetHandshakeInterceptor(fleetTicketService);
        var attributes = new HashMap<String, Object>();
        when(fleetTicketService.consumeTicket(VALID_TICKET))
                .thenThrow(new FleetStorageException("redis unavailable"));

        interceptor.beforeHandshake(
                request("/fleet?ticket=" + VALID_TICKET),
                response,
                handler,
                attributes
        );

        assertThat(attributes).containsEntry(FleetHandshakeInterceptor.ATTR_REJECTION_CODE, 1011);
        assertThat(attributes).containsEntry(FleetHandshakeInterceptor.ATTR_REJECTION_REASON, "Server error");
        assertThat(attributes).doesNotContainKey(FleetHandshakeInterceptor.ATTR_USER_ID);
    }

    @Test
    void rejectsWithServerErrorWhenConsumeThrowsUnexpectedly() {
        var interceptor = new FleetHandshakeInterceptor(fleetTicketService);
        var attributes = new HashMap<String, Object>();
        when(fleetTicketService.consumeTicket(VALID_TICKET))
                .thenThrow(new IllegalStateException("unexpected"));

        interceptor.beforeHandshake(
                request("/fleet?ticket=" + VALID_TICKET),
                response,
                handler,
                attributes
        );

        assertThat(attributes).containsEntry(FleetHandshakeInterceptor.ATTR_REJECTION_CODE, 1011);
        assertThat(attributes).containsEntry(FleetHandshakeInterceptor.ATTR_REJECTION_REASON, "Server error");
    }

    @Test
    void afterHandshakeIsNoOp() {
        var interceptor = new FleetHandshakeInterceptor(fleetTicketService);

        interceptor.afterHandshake(mock(ServerHttpRequest.class), response, handler, null);
    }

    private ServerHttpRequest request(String pathAndQuery) {
        var request = mock(ServerHttpRequest.class);
        when(request.getURI()).thenReturn(URI.create("ws://localhost" + pathAndQuery));
        return request;
    }
}
