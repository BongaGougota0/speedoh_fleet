package za.co.speedoh.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.socket.TextMessage;
import za.co.speedoh.exceptions.ChatStorageException;
import za.co.speedoh.service.ChatService;

import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChatWebSocketHandlerTest {

    private final ObjectMapper objectMapper = JsonMapper.builder()
            .addModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .build();

    @Mock
    private ChatService chatService;

    @Mock
    private ChatRoomRegistry registry;

    @Test
    void rejectedHandshakeClosesImmediatelyWithoutSideEffects() {
        var handler = new ChatWebSocketHandler(chatService, registry, objectMapper);
        var session = new StubWebSocketSession("rejected");
        session.getAttributes().put(ChatHandshakeInterceptor.ATTR_REJECTION_CODE, 4002);
        session.getAttributes().put(ChatHandshakeInterceptor.ATTR_REJECTION_REASON, "Invalid room");

        handler.afterConnectionEstablished(session);

        assertThat(session.closeStatus()).isNotNull();
        assertThat(session.closeStatus().getCode()).isEqualTo(4002);
        assertThat(session.sentPayloads()).isEmpty();
        verifyNoInteractions(chatService, registry);
    }

    @Test
    @SuppressWarnings("unchecked")
    void storageFailureDuringMessageReturnsError5000AndKeepsConnectionOpen() throws Exception {
        var handler = new ChatWebSocketHandler(chatService, registry, objectMapper);
        var stubSession = new StubWebSocketSession("session-1");
        stubSession.getAttributes().put(ChatHandshakeInterceptor.ATTR_USER_ID, "1");
        stubSession.getAttributes().put(ChatHandshakeInterceptor.ATTR_ROOM_ID, "room1");
        when(registry.register(eq(stubSession), eq("room1"), eq("1"), any(Consumer.class)))
                .thenAnswer(invocation -> new ChatSession(
                        stubSession,
                        "room1",
                        "1",
                        invocation.getArgument(3)
                ));
        when(chatService.getOnlineUsers("room1")).thenReturn(List.of("1"));
        when(chatService.getHistory("room1")).thenReturn(List.of());
        when(registry.completeJoin(any(ChatSession.class), anyString(), anyString(), anySet()))
                .thenAnswer(invocation -> {
                    ChatSession chatSession = invocation.getArgument(0);
                    return chatSession.completeJoin(
                            invocation.getArgument(1),
                            invocation.getArgument(2),
                            invocation.getArgument(3)
                    );
                });
        when(chatService.sendMessage("room1", "1", "boom"))
                .thenThrow(new ChatStorageException("Message could not be sent"));

        handler.afterConnectionEstablished(stubSession);
        stubSession.clearSentPayloads();
        handler.handleTextMessage(stubSession, new TextMessage("{\"type\":\"MESSAGE\",\"content\":\"boom\"}"));

        assertThat(stubSession.sentPayloads()).hasSize(1);
        var error = objectMapper.readTree(stubSession.sentPayloads().get(0));
        assertThat(error.get("type").asText()).isEqualTo("ERROR");
        assertThat(error.get("code").asText()).isEqualTo("5000");
        assertThat(error.get("message").asText()).isEqualTo("Message could not be sent");
        assertThat(stubSession.isOpen()).isTrue();
        assertThat(stubSession.closeStatus()).isNull();
    }

    @Test
    void handshakeAttributesRejectMissingRoomAtConnectionEstablishment() {
        var handler = new ChatWebSocketHandler(chatService, registry, objectMapper);
        var session = new StubWebSocketSession("missing-attrs");

        handler.afterConnectionEstablished(session);

        assertThat(session.closeStatus()).isNotNull();
        assertThat(session.closeStatus().getCode()).isEqualTo(4001);
        assertThat(session.sentPayloads()).isEmpty();
        verifyNoInteractions(chatService, registry);
    }

    @Test
    @SuppressWarnings("unchecked")
    void invalidMessageExceptionIsConvertedToErrorFrame() throws Exception {
        var handler = new ChatWebSocketHandler(chatService, registry, objectMapper);
        var stubSession = new StubWebSocketSession("session-2");
        stubSession.getAttributes().put(ChatHandshakeInterceptor.ATTR_USER_ID, "1");
        stubSession.getAttributes().put(ChatHandshakeInterceptor.ATTR_ROOM_ID, "room1");
        when(registry.register(eq(stubSession), eq("room1"), eq("1"), any(Consumer.class)))
                .thenAnswer(invocation -> new ChatSession(
                        stubSession,
                        "room1",
                        "1",
                        invocation.getArgument(3)
                ));
        when(chatService.getOnlineUsers("room1")).thenReturn(List.of("1"));
        when(chatService.getHistory("room1")).thenReturn(List.of());
        when(registry.completeJoin(any(ChatSession.class), anyString(), anyString(), anySet()))
                .thenAnswer(invocation -> {
                    ChatSession chatSession = invocation.getArgument(0);
                    return chatSession.completeJoin(
                            invocation.getArgument(1),
                            invocation.getArgument(2),
                            invocation.getArgument(3)
                    );
                });
        when(chatService.sendMessage("room1", "1", ""))
                .thenThrow(za.co.speedoh.exceptions.InvalidChatMessageException.invalid());

        handler.afterConnectionEstablished(stubSession);
        stubSession.clearSentPayloads();
        handler.handleTextMessage(stubSession, new TextMessage("{\"type\":\"MESSAGE\",\"content\":\"\"}"));

        assertThat(stubSession.sentPayloads()).hasSize(1);
        var error = objectMapper.readTree(stubSession.sentPayloads().get(0));
        assertThat(error.get("type").asText()).isEqualTo("ERROR");
        assertThat(error.get("code").asText()).isEqualTo("4000");
        assertThat(error.get("message").asText()).isEqualTo("Invalid message");
        assertThat(stubSession.isOpen()).isTrue();
    }
}
