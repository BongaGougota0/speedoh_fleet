package za.co.speedoh.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RList;
import org.redisson.api.RTopic;
import org.redisson.api.RedissonClient;
import za.co.speedoh.chat.model.ChatMessage;
import za.co.speedoh.config.ChatProperties;
import za.co.speedoh.exceptions.ChatRoomUnavailableException;
import za.co.speedoh.exceptions.ChatStorageException;
import za.co.speedoh.exceptions.InvalidChatMessageException;
import za.co.speedoh.exceptions.InvalidChatRoomException;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChatServiceTest {

    private static final String ROOM_ID = "room-1";

    private final ObjectMapper objectMapper = JsonMapper.builder()
            .addModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .build();

    @Mock
    private RedissonClient redissonClient;

    @Mock
    private RList<String> historyList;

    @Mock
    private RTopic topic;

    @Mock
    private ChatRoomService chatRoomService;

    @Test
    void sendMessageChecksAccessThenStoresHistoryAndPublishesEnvelopeWithServerGeneratedFields() throws Exception {
        var service = service(2000, 200);
        when(redissonClient.<String>getList("chat:room:room-1:history")).thenReturn(historyList);
        when(redissonClient.getTopic("chat:room:room-1")).thenReturn(topic);
        when(topic.publish(anyString())).thenReturn(1L);

        var before = Instant.now()
                .truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
        var result = service.sendMessage(ROOM_ID, "1", "hello");
        var after = Instant.now();

        ArgumentCaptor<String> historyCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> publishedCaptor = ArgumentCaptor.forClass(String.class);
        InOrder order = inOrder(chatRoomService, historyList, topic);
        order.verify(chatRoomService).requireSendAccess("1", ROOM_ID);
        order.verify(historyList).add(historyCaptor.capture());
        order.verify(historyList).trim(-200, -1);
        order.verify(topic).publish(publishedCaptor.capture());

        assertThat(result.id()).isNotBlank();
        assertThat(java.util.UUID.fromString(result.id())).isNotNull();
        assertThat(result.roomId()).isEqualTo(ROOM_ID);
        assertThat(result.senderId()).isEqualTo("1");
        assertThat(result.content()).isEqualTo("hello");
        assertThat(result.sentAt()).isBetween(before, after);
        assertThat(result.sentAt().getNano() % 1_000_000).isZero();

        var stored = objectMapper.readTree(historyCaptor.getValue());
        assertThat(stored.get("id").asText()).isEqualTo(result.id());
        assertThat(stored.get("roomId").asText()).isEqualTo(ROOM_ID);
        assertThat(stored.get("senderId").asText()).isEqualTo("1");
        assertThat(stored.get("content").asText()).isEqualTo("hello");
        assertThat(stored.get("sentAt").asText()).endsWith("Z");
        assertThat(Instant.parse(stored.get("sentAt").asText())).isEqualTo(result.sentAt());

        var published = objectMapper.readTree(publishedCaptor.getValue());
        assertThat(published.get("type").asText()).isEqualTo("MESSAGE");
        assertThat(published.get("message").get("id").asText()).isEqualTo(result.id());
        assertThat(published.get("message").get("roomId").asText()).isEqualTo(ROOM_ID);
        assertThat(published.get("message").get("senderId").asText()).isEqualTo("1");
        assertThat(published.get("message").get("content").asText()).isEqualTo("hello");
        assertThat(published.get("message").get("sentAt").asText()).isEqualTo(stored.get("sentAt").asText());
    }

    @Test
    void sendMessageUsesConfiguredHistoryLimitWhenTrimming() {
        var service = service(2000, 5);
        when(redissonClient.<String>getList("chat:room:room-1:history")).thenReturn(historyList);
        when(redissonClient.getTopic("chat:room:room-1")).thenReturn(topic);
        when(topic.publish(anyString())).thenReturn(1L);

        service.sendMessage(ROOM_ID, "1", "hello");

        verify(historyList).trim(-5, -1);
    }

    @Test
    void sendMessageAcceptsContentAtConfiguredLimit() {
        var service = service(2000, 200);
        when(redissonClient.<String>getList("chat:room:room-1:history")).thenReturn(historyList);
        when(redissonClient.getTopic("chat:room:room-1")).thenReturn(topic);
        when(topic.publish(anyString())).thenReturn(1L);
        var content = "a".repeat(2000);

        var result = service.sendMessage(ROOM_ID, "1", content);

        assertThat(result.content()).isEqualTo(content);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   ", "\t\n"})
    void sendMessageRejectsBlankContent(String content) {
        var service = service(2000, 200);

        assertThatThrownBy(() -> service.sendMessage(ROOM_ID, "1", content))
                .isInstanceOf(InvalidChatMessageException.class)
                .hasMessage("Invalid message")
                .extracting("code")
                .isEqualTo("4000");
        verifyNoInteractions(redissonClient, chatRoomService);
    }

    @Test
    void sendMessageRejectsContentLongerThanLimit() {
        var service = service(2000, 200);

        assertThatThrownBy(() -> service.sendMessage(ROOM_ID, "1", "a".repeat(2001)))
                .isInstanceOf(InvalidChatMessageException.class)
                .hasMessage("Message exceeds 2000 characters")
                .extracting("code")
                .isEqualTo("4003");
        verifyNoInteractions(redissonClient, chatRoomService);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "bad room", "room!", "room/other"})
    void sendMessageRejectsInvalidRoom(String roomId) {
        var service = service(2000, 200);

        assertThatThrownBy(() -> service.sendMessage(roomId, "1", "hello"))
                .isInstanceOf(InvalidChatRoomException.class);
        verifyNoInteractions(redissonClient, chatRoomService);
    }

    @Test
    void sendMessageRejectsRoomLongerThan64Characters() {
        var service = service(2000, 200);

        assertThatThrownBy(() -> service.sendMessage("a".repeat(65), "1", "hello"))
                .isInstanceOf(InvalidChatRoomException.class);
        verifyNoInteractions(redissonClient, chatRoomService);
    }

    @Test
    void sendMessageRejectsUnavailableRoomWithoutPersistingOrPublishing() {
        var service = service(2000, 200);
        doThrow(new ChatRoomUnavailableException()).when(chatRoomService)
                .requireSendAccess("1", ROOM_ID);

        assertThatThrownBy(() -> service.sendMessage(ROOM_ID, "1", "hello"))
                .isInstanceOf(ChatRoomUnavailableException.class)
                .hasMessage("Chat room is no longer available");
        verifyNoInteractions(redissonClient);
    }

    @Test
    void sendMessageWrapsRedisFailuresAndDoesNotPublish() {
        var service = service(2000, 200);
        when(redissonClient.<String>getList("chat:room:room-1:history")).thenReturn(historyList);
        when(historyList.add(anyString())).thenThrow(new IllegalStateException("redis unavailable"));

        assertThatThrownBy(() -> service.sendMessage(ROOM_ID, "1", "hello"))
                .isInstanceOf(ChatStorageException.class)
                .hasMessage("Message could not be sent");
        verify(redissonClient, never()).getTopic(anyString());
    }

    @Test
    void getHistoryReturnsOldestFirstCappedToLimit() throws Exception {
        var service = service(2000, 3);
        when(redissonClient.<String>getList("chat:room:room-1:history")).thenReturn(historyList);
        var stored = List.of("m1", "m2", "m3", "m4", "m5").stream()
                .map(id -> {
                    try {
                        return objectMapper.writeValueAsString(new ChatMessage(
                                id,
                                ROOM_ID,
                                "1",
                                "content-" + id,
                                Instant.parse("2026-12-18T14:03:22.123Z")
                        ));
                    } catch (Exception ex) {
                        throw new IllegalStateException(ex);
                    }
                })
                .toList();
        when(historyList.readAll()).thenReturn(new ArrayList<>(stored));

        var history = service.getHistory(ROOM_ID);

        assertThat(history)
                .extracting(ChatMessage::id)
                .containsExactly("m3", "m4", "m5");
        assertThat(history)
                .extracting(ChatMessage::content)
                .containsExactly("content-m3", "content-m4", "content-m5");
    }

    @Test
    void getHistoryReturnsAllWhenBelowLimit() throws Exception {
        var service = service(2000, 200);
        when(redissonClient.<String>getList("chat:room:room-1:history")).thenReturn(historyList);
        var message = new ChatMessage("m1", ROOM_ID, "1", "hello", Instant.parse("2026-12-18T14:03:22.123Z"));
        when(historyList.readAll()).thenReturn(new ArrayList<>(List.of(objectMapper.writeValueAsString(message))));

        var history = service.getHistory(ROOM_ID);

        assertThat(history).containsExactly(message);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "bad room", "room!"})
    void getHistoryRejectsInvalidRoom(String roomId) {
        var service = service(2000, 200);

        assertThatThrownBy(() -> service.getHistory(roomId))
                .isInstanceOf(InvalidChatRoomException.class);
        verifyNoInteractions(redissonClient);
    }

    private ChatService service(int maxContentLength, int historyLimit) {
        var properties = new ChatProperties(
                new ChatProperties.Redis("redis://localhost:6379"),
                List.of("http://localhost:4200"),
                maxContentLength,
                historyLimit,
                Duration.ofSeconds(60),
                Duration.ofSeconds(30)
        );
        return new ChatService(redissonClient, objectMapper, properties, chatRoomService);
    }
}
