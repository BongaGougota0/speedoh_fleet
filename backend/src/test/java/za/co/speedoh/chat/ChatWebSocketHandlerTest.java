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
import za.co.speedoh.exceptions.ChatRoomUnavailableException;
import za.co.speedoh.exceptions.ChatStorageException;
import za.co.speedoh.service.ChatRoomService;
import za.co.speedoh.service.ChatService;

import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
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
    private ChatRoomService chatRoomService;

    @Mock
    private ChatRoomRegistry registry;

    @Test
    void rejectedHandshakeClosesImmediatelyWithoutSideEffects() {
        var handler = new ChatWebSocketHandler(chatService, chatRoomService, registry, objectMapper);
        var session = new StubWebSocketSession("rejected");
        session.getAttributes().put(ChatHandshakeInterceptor.ATTR_REJECTION_CODE, 4002);
        session.getAttributes().put(ChatHandshakeInterceptor.ATTR_REJECTION_REASON, "Invalid room");

        handler.afterConnectionEstablished(session);

        assertThat(session.closeStatus()).isNotNull();
        assertThat(session.closeStatus().getCode()).isEqualTo(4002);
        assertThat(session.sentPayloads()).isEmpty();
        verifyNoInteractions(chatService, chatRoomService, registry);
    }

    @Test
    @SuppressWarnings("unchecked")
    void storageFailureDuringMessageReturnsError5000AndKeepsConnectionOpen() throws Exception {
        var handler = new ChatWebSocketHandler(chatService, chatRoomService, registry, objectMapper);
        var stubSession = new StubWebSocketSession("session-1");
        stubJoin(handler, stubSession, "room1", "1");
        when(chatService.sendMessage("room1", "1", "boom"))
                .thenThrow(new ChatStorageException("Message could not be sent"));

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
    @SuppressWarnings("unchecked")
    void roomUnavailableExceptionReturnsError4004AndKeepsConnectionOpen() throws Exception {
        var handler = new ChatWebSocketHandler(chatService, chatRoomService, registry, objectMapper);
        var stubSession = new StubWebSocketSession("session-unavailable");
        stubJoin(handler, stubSession, "room1", "1");
        when(chatService.sendMessage("room1", "1", "gone"))
                .thenThrow(new ChatRoomUnavailableException());

        stubSession.clearSentPayloads();
        handler.handleTextMessage(stubSession, new TextMessage("{\"type\":\"MESSAGE\",\"content\":\"gone\"}"));

        assertThat(stubSession.sentPayloads()).hasSize(1);
        var error = objectMapper.readTree(stubSession.sentPayloads().get(0));
        assertThat(error.get("type").asText()).isEqualTo("ERROR");
        assertThat(error.get("code").asText()).isEqualTo("4004");
        assertThat(error.get("message").asText()).isEqualTo("Chat room is no longer available");
        assertThat(stubSession.isOpen()).isTrue();
        assertThat(stubSession.closeStatus()).isNull();
    }

    @Test
    void handshakeAttributesRejectMissingRoomAtConnectionEstablishment() {
        var handler = new ChatWebSocketHandler(chatService, chatRoomService, registry, objectMapper);
        var session = new StubWebSocketSession("missing-attrs");

        handler.afterConnectionEstablished(session);

        assertThat(session.closeStatus()).isNotNull();
        assertThat(session.closeStatus().getCode()).isEqualTo(4001);
        assertThat(session.sentPayloads()).isEmpty();
        verifyNoInteractions(chatService, chatRoomService, registry);
    }

    @Test
    @SuppressWarnings("unchecked")
    void invalidMessageExceptionIsConvertedToErrorFrame() throws Exception {
        var handler = new ChatWebSocketHandler(chatService, chatRoomService, registry, objectMapper);
        var stubSession = new StubWebSocketSession("session-2");
        stubJoin(handler, stubSession, "room1", "1");
        when(chatService.sendMessage("room1", "1", ""))
                .thenThrow(za.co.speedoh.exceptions.InvalidChatMessageException.invalid());

        stubSession.clearSentPayloads();
        handler.handleTextMessage(stubSession, new TextMessage("{\"type\":\"MESSAGE\",\"content\":\"\"}"));

        assertThat(stubSession.sentPayloads()).hasSize(1);
        var error = objectMapper.readTree(stubSession.sentPayloads().get(0));
        assertThat(error.get("type").asText()).isEqualTo("ERROR");
        assertThat(error.get("code").asText()).isEqualTo("4000");
        assertThat(error.get("message").asText()).isEqualTo("Invalid message");
        assertThat(stubSession.isOpen()).isTrue();
    }

    @Test
    @SuppressWarnings("unchecked")
    void pingHasNoReplyAndDoesNotSendMessage() throws Exception {
        var handler = new ChatWebSocketHandler(chatService, chatRoomService, registry, objectMapper);
        var stubSession = new StubWebSocketSession("session-ping");
        stubJoin(handler, stubSession, "room1", "1");

        stubSession.clearSentPayloads();
        handler.handleTextMessage(stubSession, new TextMessage("{\"type\":\"PING\"}"));

        assertThat(stubSession.sentPayloads()).isEmpty();
        assertThat(stubSession.isOpen()).isTrue();
        assertThat(stubSession.closeStatus()).isNull();
        verify(chatService, never()).sendMessage(anyString(), anyString(), anyString());
    }

    @SuppressWarnings("unchecked")
    private void stubJoin(ChatWebSocketHandler handler,
                          StubWebSocketSession stubSession,
                          String roomId,
                          String userId) {
        stubSession.getAttributes().put(ChatHandshakeInterceptor.ATTR_USER_ID, userId);
        stubSession.getAttributes().put(ChatHandshakeInterceptor.ATTR_ROOM_ID, roomId);
        when(registry.register(eq(stubSession), eq(roomId), eq(userId), any(Consumer.class)))
                .thenAnswer(invocation -> new ChatSession(
                        stubSession,
                        roomId,
                        userId,
                        invocation.getArgument(3)
                ));
        when(chatRoomService.getOnlineParticipantIds(roomId)).thenReturn(List.of(userId));
        when(chatService.getHistory(roomId)).thenReturn(List.of());
        when(registry.completeJoin(any(ChatSession.class), anyString(), anyString(), anySet()))
                .thenAnswer(invocation -> {
                    ChatSession chatSession = invocation.getArgument(0);
                    return chatSession.completeJoin(
                            invocation.getArgument(1),
                            invocation.getArgument(2),
                            invocation.getArgument(3)
                    );
                });
        handler.afterConnectionEstablished(stubSession);
    }
}
