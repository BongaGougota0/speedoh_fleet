package za.co.speedoh.presence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import za.co.speedoh.exceptions.ChatStorageException;
import za.co.speedoh.service.PresenceService;

import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PresenceWebSocketHandlerTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Mock
    private PresenceSessionRegistry registry;

    @Mock
    private PresenceService presenceService;

    @Test
    void rejectedHandshakeClosesImmediatelyWithoutSideEffects() {
        var handler = new PresenceWebSocketHandler(registry, presenceService, objectMapper);
        var session = new StubWebSocketSession("rejected");
        session.getAttributes().put(PresenceHandshakeInterceptor.ATTR_REJECTION_CODE, 4001);
        session.getAttributes().put(PresenceHandshakeInterceptor.ATTR_REJECTION_REASON, "Unauthorized");

        handler.afterConnectionEstablished(session);

        assertThat(session.closeStatus()).isNotNull();
        assertThat(session.closeStatus().getCode()).isEqualTo(4001);
        assertThat(session.sentPayloads()).isEmpty();
        verifyNoInteractions(registry, presenceService);
    }

    @Test
    void missingHandshakeAttributesCloseWith4001() {
        var handler = new PresenceWebSocketHandler(registry, presenceService, objectMapper);
        var session = new StubWebSocketSession("missing-attrs");

        handler.afterConnectionEstablished(session);

        assertThat(session.closeStatus()).isNotNull();
        assertThat(session.closeStatus().getCode()).isEqualTo(4001);
        assertThat(session.sentPayloads()).isEmpty();
        verifyNoInteractions(registry, presenceService);
    }

    @Test
    void blankPresenceUserIdClosesWith4001() {
        var handler = new PresenceWebSocketHandler(registry, presenceService, objectMapper);
        var session = new StubWebSocketSession("blank-user");
        session.getAttributes().put(PresenceHandshakeInterceptor.ATTR_USER_ID, "  ");

        handler.afterConnectionEstablished(session);

        assertThat(session.closeStatus()).isNotNull();
        assertThat(session.closeStatus().getCode()).isEqualTo(4001);
        assertThat(session.sentPayloads()).isEmpty();
        verifyNoInteractions(registry, presenceService);
    }

    @Test
    @SuppressWarnings("unchecked")
    void registrationFailureClosesWith1011() {
        var handler = new PresenceWebSocketHandler(registry, presenceService, objectMapper);
        var session = new StubWebSocketSession("register-fail");
        session.getAttributes().put(PresenceHandshakeInterceptor.ATTR_USER_ID, "1");
        when(registry.register(eq(session), eq("1"), any(Consumer.class)))
                .thenThrow(new ChatStorageException("subscribe failed"));

        handler.afterConnectionEstablished(session);

        assertThat(session.closeStatus()).isNotNull();
        assertThat(session.closeStatus().getCode()).isEqualTo(1011);
        assertThat(session.sentPayloads()).isEmpty();
        verifyNoInteractions(presenceService);
    }

    @Test
    @SuppressWarnings("unchecked")
    void partialSetupFailureAfterOnlineRollsBackAndClosesWith1011() {
        var handler = new PresenceWebSocketHandler(registry, presenceService, objectMapper);
        var session = new StubWebSocketSession("partial");
        session.getAttributes().put(PresenceHandshakeInterceptor.ATTR_USER_ID, "1");
        when(registry.register(eq(session), eq("1"), any(Consumer.class)))
                .thenAnswer(invocation -> new PresenceSession(session, "1", invocation.getArgument(2)));
        when(presenceService.markOnline("1")).thenReturn(true);
        when(presenceService.getOnlineUserIds()).thenThrow(new ChatStorageException("redis down"));

        handler.afterConnectionEstablished(session);

        verify(registry).removeSession(any(PresenceSession.class));
        verify(presenceService).markOffline("1");
        assertThat(session.closeStatus()).isNotNull();
        assertThat(session.closeStatus().getCode()).isEqualTo(1011);
        assertThat(session.sentPayloads()).isEmpty();
    }

    @Test
    @SuppressWarnings("unchecked")
    void markOnlineFailureClosesWith1011WithoutMarkingOffline() {
        var handler = new PresenceWebSocketHandler(registry, presenceService, objectMapper);
        var session = new StubWebSocketSession("online-fail");
        session.getAttributes().put(PresenceHandshakeInterceptor.ATTR_USER_ID, "1");
        when(registry.register(eq(session), eq("1"), any(Consumer.class)))
                .thenAnswer(invocation -> new PresenceSession(session, "1", invocation.getArgument(2)));
        when(presenceService.markOnline("1")).thenThrow(new ChatStorageException("redis down"));

        handler.afterConnectionEstablished(session);

        verify(registry).removeSession(any(PresenceSession.class));
        verify(presenceService, never()).markOffline(anyString());
        assertThat(session.closeStatus()).isNotNull();
        assertThat(session.closeStatus().getCode()).isEqualTo(1011);
    }

    @Test
    void malformedOrUnknownFramesReturnError4000AndKeepConnectionOpen() throws Exception {
        var handler = new PresenceWebSocketHandler(registry, presenceService, objectMapper);
        var session = new StubWebSocketSession("invalid-frames");
        stubSuccessfulJoin(session);
        handler.afterConnectionEstablished(session);
        assertThat(session.sentPayloads()).hasSize(1);
        session.clearSentPayloads();

        for (var payload : List.of("{not json", "{\"type\":\"UNKNOWN\"}", "{}", "[]")) {
            handler.handleTextMessage(session, new TextMessage(payload));
        }

        assertThat(session.sentPayloads()).hasSize(4);
        assertThat(session.sentPayloads()).allSatisfy(raw -> {
            var error = readTree(raw);
            assertThat(error.get("type").asText()).isEqualTo("ERROR");
            assertThat(error.get("code").asText()).isEqualTo("4000");
            assertThat(error.get("message").asText()).isEqualTo("Invalid message");
        });
        assertThat(session.isOpen()).isTrue();
        assertThat(session.closeStatus()).isNull();
    }

    @Test
    void pingRefreshesPresenceWithoutReplying() {
        var handler = new PresenceWebSocketHandler(registry, presenceService, objectMapper);
        var session = new StubWebSocketSession("ping");
        stubSuccessfulJoin(session);
        handler.afterConnectionEstablished(session);
        session.clearSentPayloads();

        handler.handleTextMessage(session, new TextMessage("{\"type\":\"PING\"}"));

        verify(presenceService).refresh("1");
        assertThat(session.sentPayloads()).isEmpty();
        assertThat(session.isOpen()).isTrue();
        assertThat(session.closeStatus()).isNull();
    }

    @Test
    void pingRefreshFailureIsIgnoredWithoutReply() {
        var handler = new PresenceWebSocketHandler(registry, presenceService, objectMapper);
        var session = new StubWebSocketSession("ping-fail");
        stubSuccessfulJoin(session);
        handler.afterConnectionEstablished(session);
        session.clearSentPayloads();
        org.mockito.Mockito.doThrow(new ChatStorageException("redis down"))
                .when(presenceService)
                .refresh("1");

        handler.handleTextMessage(session, new TextMessage("{\"type\":\"PING\"}"));

        verify(presenceService).refresh("1");
        assertThat(session.sentPayloads()).isEmpty();
        assertThat(session.isOpen()).isTrue();
        assertThat(session.closeStatus()).isNull();
    }

    @Test
    void transportErrorCleansUpOnceAndClosesWith1011() {
        var handler = new PresenceWebSocketHandler(registry, presenceService, objectMapper);
        var session = new StubWebSocketSession("transport-error");
        stubSuccessfulJoin(session);
        handler.afterConnectionEstablished(session);

        handler.handleTransportError(session, new RuntimeException("boom"));
        handler.afterConnectionClosed(session, new CloseStatus(1006, "abnormal"));

        verify(registry).removeSession(any(PresenceSession.class));
        verify(presenceService).markOffline("1");
        assertThat(session.closeStatus()).isNotNull();
        assertThat(session.closeStatus().getCode()).isEqualTo(1011);
    }

    @SuppressWarnings("unchecked")
    private void stubSuccessfulJoin(StubWebSocketSession session) {
        session.getAttributes().put(PresenceHandshakeInterceptor.ATTR_USER_ID, "1");
        when(registry.register(eq(session), eq("1"), any(Consumer.class)))
                .thenAnswer(invocation -> new PresenceSession(session, "1", invocation.getArgument(2)));
        when(presenceService.markOnline("1")).thenReturn(true);
        when(presenceService.getOnlineUserIds()).thenReturn(List.of("1"));
        when(registry.completeJoin(any(PresenceSession.class), anyString()))
                .thenAnswer(invocation -> {
                    PresenceSession presenceSession = invocation.getArgument(0);
                    return presenceSession.completeJoin(invocation.getArgument(1));
                });
    }

    private JsonNode readTree(String raw) {
        try {
            return objectMapper.readTree(raw);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
