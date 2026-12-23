package za.co.speedoh.presence;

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
import za.co.speedoh.chat.model.PresenceEvent;
import za.co.speedoh.exceptions.ChatStorageException;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PresenceSessionRegistryTest {

    private final ObjectMapper objectMapper = JsonMapper.builder()
            .addModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .build();

    @Mock
    private RedissonClient redissonClient;

    @Mock
    private RTopic topic;

    private PresenceSessionRegistry registry;

    @BeforeEach
    void setUp() {
        registry = new PresenceSessionRegistry(redissonClient, objectMapper);
    }

    @Test
    @SuppressWarnings("unchecked")
    void registersOneListenerPerInstanceRegardlessOfSessionCount() {
        when(redissonClient.getTopic("chat:presence:events")).thenReturn(topic);
        when(topic.addListener(eq(String.class), any())).thenReturn(11);

        registry.register(new StubWebSocketSession("s1"), "1", session -> {
        });
        registry.register(new StubWebSocketSession("s2"), "2", session -> {
        });
        registry.register(new StubWebSocketSession("s3"), "3", session -> {
        });

        verify(redissonClient, times(1)).getTopic("chat:presence:events");
        verify(topic, times(1)).addListener(eq(String.class), any());
        assertThat(registry.localSessionCount()).isEqualTo(3);
    }

    @Test
    @SuppressWarnings("unchecked")
    void removesListenerWhenLastSessionLeaves() {
        when(redissonClient.getTopic("chat:presence:events")).thenReturn(topic);
        when(topic.addListener(eq(String.class), any())).thenReturn(11);
        var sessionOne = registry.register(new StubWebSocketSession("s1"), "1", session -> {
        });
        var sessionTwo = registry.register(new StubWebSocketSession("s2"), "2", session -> {
        });

        registry.removeSession(sessionOne);
        verify(topic, never()).removeListener(any(Integer[].class));
        assertThat(registry.localSessionCount()).isEqualTo(1);

        registry.removeSession(sessionTwo);
        verify(topic).removeListener(11);
        assertThat(registry.localSessionCount()).isZero();

        registry.register(new StubWebSocketSession("s3"), "3", session -> {
        });
        verify(topic, times(2)).addListener(eq(String.class), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void ignoresMalformedTopicFramesAndFansOutValidPresenceEvents() throws Exception {
        when(redissonClient.getTopic("chat:presence:events")).thenReturn(topic);
        when(topic.addListener(eq(String.class), any())).thenReturn(11);
        var sessionOne = new StubWebSocketSession("s1");
        var sessionTwo = new StubWebSocketSession("s2");
        var presenceOne = registry.register(sessionOne, "1", session -> {
        });
        var presenceTwo = registry.register(sessionTwo, "2", session -> {
        });
        assertThat(registry.completeJoin(presenceOne, "snapshot-1")).isTrue();
        assertThat(registry.completeJoin(presenceTwo, "snapshot-2")).isTrue();
        sessionOne.clearSentPayloads();
        sessionTwo.clearSentPayloads();
        var listener = captureListener();

        var malformed = List.of(
                "{not json",
                "{\"type\":\"MESSAGE\"}",
                "{\"type\":\"PRESENCE\",\"event\":\"BOGUS\",\"userId\":\"1\"}",
                "{\"type\":\"PRESENCE\",\"event\":\"ONLINE\",\"userId\":\"  \"}",
                "{}"
        );
        malformed.forEach(payload -> listener.onMessage("chat:presence:events", payload));

        assertThat(sessionOne.sentPayloads()).isEmpty();
        assertThat(sessionTwo.sentPayloads()).isEmpty();

        var onlineJson = objectMapper.writeValueAsString(PresenceEvent.online("3"));
        var offlineJson = objectMapper.writeValueAsString(PresenceEvent.offline("3"));
        listener.onMessage("chat:presence:events", onlineJson);
        assertThat(sessionOne.sentPayloads()).containsExactly(onlineJson);
        assertThat(sessionTwo.sentPayloads()).containsExactly(onlineJson);
        listener.onMessage("chat:presence:events", offlineJson);
        assertThat(sessionOne.sentPayloads()).containsExactly(onlineJson, offlineJson);
        assertThat(sessionTwo.sentPayloads()).containsExactly(onlineJson, offlineJson);
    }

    @Test
    @SuppressWarnings("unchecked")
    void removesDeadSessionOnDeliverFailureAndKeepsOthers() throws Exception {
        when(redissonClient.getTopic("chat:presence:events")).thenReturn(topic);
        when(topic.addListener(eq(String.class), any())).thenReturn(11);
        var dead = new StubWebSocketSession("dead");
        var live = new StubWebSocketSession("live");
        var failures = new CopyOnWriteArrayList<PresenceSession>();
        var deadSession = registry.register(dead, "1", failures::add);
        var liveSession = registry.register(live, "2", session -> {
        });
        assertThat(registry.completeJoin(deadSession, "snapshot-dead")).isTrue();
        assertThat(registry.completeJoin(liveSession, "snapshot-live")).isTrue();
        dead.failSends();
        dead.clearSentPayloads();
        live.clearSentPayloads();
        var listener = captureListener();
        var presenceJson = objectMapper.writeValueAsString(PresenceEvent.online("3"));

        listener.onMessage("chat:presence:events", presenceJson);

        assertThat(failures).containsExactly(deadSession);
        assertThat(registry.localSessionCount()).isEqualTo(1);
        assertThat(dead.sentPayloads()).isEmpty();
        assertThat(live.sentPayloads()).containsExactly(presenceJson);

        listener.onMessage("chat:presence:events", presenceJson);
        assertThat(dead.sentPayloads()).isEmpty();
        assertThat(live.sentPayloads()).containsExactly(presenceJson, presenceJson);
        verify(topic, never()).removeListener(any(Integer[].class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void subscriptionFailurePreventsRegistration() {
        when(redissonClient.getTopic("chat:presence:events")).thenReturn(topic);
        when(topic.addListener(eq(String.class), any()))
                .thenThrow(new IllegalStateException("subscribe failed"));

        assertThatThrownBy(() -> registry.register(new StubWebSocketSession("s1"), "1", session -> {
        }))
                .isInstanceOf(ChatStorageException.class)
                .hasMessage("Unable to subscribe to presence events");
        assertThat(registry.localSessionCount()).isZero();
    }

    @Test
    @SuppressWarnings("unchecked")
    void serializesConcurrentDeliveriesToASingleSession() throws Exception {
        when(redissonClient.getTopic("chat:presence:events")).thenReturn(topic);
        when(topic.addListener(eq(String.class), any())).thenReturn(11);
        var stubSession = new StubWebSocketSession("s1");
        stubSession.setSendDelayIterations(50);
        var presenceSession = registry.register(stubSession, "1", session -> {
        });
        assertThat(registry.completeJoin(presenceSession, "snapshot")).isTrue();
        stubSession.clearSentPayloads();
        var listener = captureListener();
        var frameJson = objectMapper.writeValueAsString(PresenceEvent.online("2"));
        var delivered = 40;
        var start = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(8);
        try {
            var futures = IntStream.range(0, delivered)
                    .mapToObj(index -> executor.submit(() -> {
                        try {
                            start.await();
                        } catch (InterruptedException ex) {
                            Thread.currentThread().interrupt();
                        }
                        listener.onMessage("chat:presence:events", frameJson);
                    }))
                    .toList();
            start.countDown();
            for (var future : futures) {
                future.get(5, TimeUnit.SECONDS);
            }
        } finally {
            executor.shutdownNow();
        }

        assertThat(stubSession.maxConcurrentSends()).isEqualTo(1);
        assertThat(stubSession.sentPayloads()).hasSize(delivered);
    }

    @SuppressWarnings("unchecked")
    private MessageListener<String> captureListener() {
        ArgumentCaptor<MessageListener<String>> captor = ArgumentCaptor.forClass(MessageListener.class);
        verify(topic).addListener(eq(String.class), captor.capture());
        return captor.getValue();
    }
}
