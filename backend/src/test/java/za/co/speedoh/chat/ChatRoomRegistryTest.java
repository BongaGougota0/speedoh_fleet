package za.co.speedoh.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RTopic;
import org.redisson.api.RedissonClient;
import org.redisson.api.listener.MessageListener;
import za.co.speedoh.chat.model.ChatMessage;
import za.co.speedoh.chat.model.HistoryFrame;
import za.co.speedoh.chat.model.MessageFrame;
import za.co.speedoh.chat.model.OnlineUsersFrame;
import za.co.speedoh.chat.model.PresenceEvent;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChatRoomRegistryTest {

    private final ObjectMapper objectMapper = JsonMapper.builder()
            .addModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .build();

    @Mock
    private RedissonClient redissonClient;

    @Mock
    private RTopic topic;

    private ChatRoomRegistry registry;

    @BeforeEach
    void setUp() {
        registry = new ChatRoomRegistry(redissonClient, objectMapper);
    }

    @Test
    @SuppressWarnings("unchecked")
    void registersOneTopicListenerPerRoomRegardlessOfSessionCount() {
        var topicTwo = org.mockito.Mockito.mock(RTopic.class);
        when(redissonClient.getTopic("chat:room:room-1")).thenReturn(topic);
        when(redissonClient.getTopic("chat:room:room-2")).thenReturn(topicTwo);
        when(topic.addListener(eq(String.class), any())).thenReturn(11);
        when(topicTwo.addListener(eq(String.class), any())).thenReturn(12);

        registry.register(new StubWebSocketSession("s1"), "room-1", "1", session -> {
        });
        registry.register(new StubWebSocketSession("s2"), "room-1", "2", session -> {
        });
        registry.register(new StubWebSocketSession("s3"), "room-2", "3", session -> {
        });

        verify(redissonClient, times(1)).getTopic("chat:room:room-1");
        verify(redissonClient, times(1)).getTopic("chat:room:room-2");
        verify(topic, times(1)).addListener(eq(String.class), any());
        verify(topicTwo, times(1)).addListener(eq(String.class), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void removesListenerWhenLastSessionLeaves() {
        when(redissonClient.getTopic("chat:room:room-1")).thenReturn(topic);
        when(topic.addListener(eq(String.class), any())).thenReturn(11);
        var sessionOne = registry.register(new StubWebSocketSession("s1"), "room-1", "1", session -> {
        });
        var sessionTwo = registry.register(new StubWebSocketSession("s2"), "room-1", "2", session -> {
        });

        registry.removeSession(sessionOne);
        verify(topic, never()).removeListener(any(Integer[].class));
        assertThat(registry.localSessionCount("room-1")).isEqualTo(1);

        registry.removeSession(sessionTwo);
        verify(topic).removeListener(11);
        assertThat(registry.localSessionCount("room-1")).isZero();

        registry.register(new StubWebSocketSession("s3"), "room-1", "3", session -> {
        });
        verify(topic, times(2)).addListener(eq(String.class), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void removesDeadSessionOnSendFailureAndKeepsOtherSessions() throws Exception {
        when(redissonClient.getTopic("chat:room:room-1")).thenReturn(topic);
        when(topic.addListener(eq(String.class), any())).thenReturn(11);
        var deadSession = new StubWebSocketSession("dead");
        var liveSession = new StubWebSocketSession("live");
        var failures = new CopyOnWriteArrayList<ChatSession>();

        var deadChatSession = registry.register(deadSession, "room-1", "1", failures::add);
        var liveChatSession = registry.register(liveSession, "room-1", "2", session -> {
        });
        assertThat(registry.completeJoin(deadChatSession, "online", "history", Set.of())).isTrue();
        assertThat(registry.completeJoin(liveChatSession, "online", "history", Set.of())).isTrue();
        deadSession.failSends();
        deadSession.clearSentPayloads();
        liveSession.clearSentPayloads();
        var listener = captureListener();
        var presenceJson = objectMapper.writeValueAsString(PresenceEvent.online("3"));

        listener.onMessage("chat:room:room-1", presenceJson);

        assertThat(failures).containsExactly(deadChatSession);
        assertThat(registry.localSessionCount("room-1")).isEqualTo(1);
        assertThat(deadSession.sentPayloads()).isEmpty();
        assertThat(liveSession.sentPayloads()).containsExactly(presenceJson);

        listener.onMessage("chat:room:room-1", presenceJson);
        assertThat(deadSession.sentPayloads()).isEmpty();
        assertThat(liveSession.sentPayloads()).containsExactly(presenceJson, presenceJson);
        verify(topic, never()).removeListener(any(Integer[].class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void buffersLiveFramesUntilJoinCompletesAndDeduplicatesAgainstHistory() throws Exception {
        when(redissonClient.getTopic("chat:room:room-1")).thenReturn(topic);
        when(topic.addListener(eq(String.class), any())).thenReturn(11);
        var stubSession = new StubWebSocketSession("s1");
        var chatSession = registry.register(stubSession, "room-1", "1", session -> {
        });
        var listener = captureListener();

        var duplicateMessage = message("dup", "old content");
        var bufferedLiveMessage = message("live-before", "live content");
        var presence = PresenceEvent.online("2");
        var duplicateJson = objectMapper.writeValueAsString(MessageFrame.of(duplicateMessage));
        var bufferedJson = objectMapper.writeValueAsString(MessageFrame.of(bufferedLiveMessage));
        var presenceJson = objectMapper.writeValueAsString(presence);

        listener.onMessage("chat:room:room-1", bufferedJson);
        listener.onMessage("chat:room:room-1", duplicateJson);
        listener.onMessage("chat:room:room-1", presenceJson);

        var onlineJson = objectMapper.writeValueAsString(OnlineUsersFrame.of(List.of("1")));
        var historyJson = objectMapper.writeValueAsString(HistoryFrame.of(List.of(duplicateMessage)));
        var joined = registry.completeJoin(chatSession, onlineJson, historyJson, Set.of("dup"));

        assertThat(joined).isTrue();
        assertThat(stubSession.sentPayloads()).containsExactly(
                onlineJson,
                historyJson,
                bufferedJson,
                presenceJson
        );

        var afterJson = objectMapper.writeValueAsString(MessageFrame.of(message("after", "after content")));
        listener.onMessage("chat:room:room-1", afterJson);
        assertThat(stubSession.sentPayloads()).containsExactly(
                onlineJson,
                historyJson,
                bufferedJson,
                presenceJson,
                afterJson
        );
    }

    @Test
    @SuppressWarnings("unchecked")
    void serializesConcurrentDeliveriesToASingleSession() throws Exception {
        when(redissonClient.getTopic("chat:room:room-1")).thenReturn(topic);
        when(topic.addListener(eq(String.class), any())).thenReturn(11);
        var stubSession = new StubWebSocketSession("s1");
        stubSession.setSendDelayIterations(50);
        var chatSession = registry.register(stubSession, "room-1", "1", session -> {
        });
        var onlineJson = objectMapper.writeValueAsString(OnlineUsersFrame.of(List.of("1")));
        var historyJson = objectMapper.writeValueAsString(HistoryFrame.of(List.of()));
        assertThat(registry.completeJoin(chatSession, onlineJson, historyJson, Set.of())).isTrue();
        var listener = captureListener();
        var frameJson = objectMapper.writeValueAsString(PresenceEvent.online("2"));
        var delivered = 80;
        var start = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(8);
        var futures = IntStream.range(0, delivered)
                .mapToObj(index -> executor.submit(() -> {
                    try {
                        start.await();
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    }
                    listener.onMessage("chat:room:room-1", frameJson);
                }))
                .toList();
        start.countDown();
        for (var future : futures) {
            future.get(5, TimeUnit.SECONDS);
        }
        executor.shutdownNow();

        assertThat(stubSession.maxConcurrentSends()).isEqualTo(1);
        assertThat(stubSession.sentPayloads()).hasSize(delivered + 2);
    }

    private ChatMessage message(String id, String content) {
        return new ChatMessage(id, "room-1", "1", content, Instant.parse("2026-12-18T14:03:22.123Z"));
    }

    @SuppressWarnings("unchecked")
    private MessageListener<String> captureListener() {
        ArgumentCaptor<MessageListener<String>> captor = ArgumentCaptor.forClass(MessageListener.class);
        verify(topic).addListener(eq(String.class), captor.capture());
        return captor.getValue();
    }
}
