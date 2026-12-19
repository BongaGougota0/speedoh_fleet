package za.co.speedoh.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RAtomicLong;
import org.redisson.api.RSet;
import org.redisson.api.RSetCache;
import org.redisson.api.RTopic;
import org.redisson.api.RedissonClient;
import za.co.speedoh.config.ChatProperties;
import za.co.speedoh.exceptions.ChatStorageException;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PresenceServiceTest {

    private static final long TTL_MILLIS = 60_000L;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Mock
    private RedissonClient redissonClient;

    @Mock
    private RAtomicLong connections;

    @Mock
    private RSetCache<String> onlineSet;

    @Mock
    private RSet<String> userRooms;

    @Mock
    private RTopic globalTopic;

    @Mock
    private RTopic roomTopic;

    @Test
    void markOnlineFirstConnectionPublishesOnlineGloballyAndToUserRooms() throws Exception {
        var service = service();
        stubPresenceKeys("1");
        when(connections.incrementAndGet()).thenReturn(1L);
        when(connections.expire(Duration.ofSeconds(60))).thenReturn(true);
        when(onlineSet.add("1", TTL_MILLIS, TimeUnit.MILLISECONDS)).thenReturn(true);
        when(redissonClient.<String>getSet("chat:user:1:rooms")).thenReturn(userRooms);
        when(userRooms.readAll()).thenReturn(Set.of("o1a1d2"));
        when(redissonClient.getTopic("chat:presence:events")).thenReturn(globalTopic);
        when(redissonClient.getTopic("chat:room:o1a1d2")).thenReturn(roomTopic);
        when(globalTopic.publish(anyString())).thenReturn(1L);
        when(roomTopic.publish(anyString())).thenReturn(1L);

        var transition = service.markOnline("1");

        assertThat(transition).isTrue();
        var globalCaptor = ArgumentCaptor.forClass(String.class);
        var roomCaptor = ArgumentCaptor.forClass(String.class);
        verify(globalTopic).publish(globalCaptor.capture());
        verify(roomTopic).publish(roomCaptor.capture());
        var event = objectMapper.readTree(globalCaptor.getValue());
        assertThat(event.get("type").asText()).isEqualTo("PRESENCE");
        assertThat(event.get("event").asText()).isEqualTo("ONLINE");
        assertThat(event.get("userId").asText()).isEqualTo("1");
        assertThat(roomCaptor.getValue()).isEqualTo(globalCaptor.getValue());
        verify(connections).expire(Duration.ofSeconds(60));
        verify(onlineSet).add("1", TTL_MILLIS, TimeUnit.MILLISECONDS);
    }

    @Test
    void markOnlineSecondConnectionRefreshesTtlWithoutPublishing() {
        var service = service();
        stubPresenceKeys("1");
        when(connections.incrementAndGet()).thenReturn(2L);
        when(connections.expire(Duration.ofSeconds(60))).thenReturn(true);
        when(onlineSet.add("1", TTL_MILLIS, TimeUnit.MILLISECONDS)).thenReturn(true);

        var transition = service.markOnline("1");

        assertThat(transition).isFalse();
        verify(connections).expire(Duration.ofSeconds(60));
        verify(onlineSet).add("1", TTL_MILLIS, TimeUnit.MILLISECONDS);
        verify(redissonClient, never()).getTopic(anyString());
    }

    @Test
    void refreshRefreshesTtlWhenConnectionKeyExists() {
        var service = service();
        stubPresenceKeys("1");
        when(connections.expire(Duration.ofSeconds(60))).thenReturn(true);
        when(onlineSet.add("1", TTL_MILLIS, TimeUnit.MILLISECONDS)).thenReturn(true);

        service.refresh("1");

        verify(connections).expire(Duration.ofSeconds(60));
        verify(onlineSet).add("1", TTL_MILLIS, TimeUnit.MILLISECONDS);
        verify(connections, never()).incrementAndGet();
        verify(redissonClient, never()).getTopic(anyString());
    }

    @Test
    void refreshResurrectsExpiredConnectionAsFreshOnlineTransition() throws Exception {
        var service = service();
        stubPresenceKeys("1");
        when(connections.expire(Duration.ofSeconds(60))).thenReturn(false);
        when(connections.incrementAndGet()).thenReturn(1L);
        when(onlineSet.add("1", TTL_MILLIS, TimeUnit.MILLISECONDS)).thenReturn(true);
        when(redissonClient.<String>getSet("chat:user:1:rooms")).thenReturn(userRooms);
        when(userRooms.readAll()).thenReturn(Set.of());
        when(redissonClient.getTopic("chat:presence:events")).thenReturn(globalTopic);
        when(globalTopic.publish(anyString())).thenReturn(1L);

        service.refresh("1");

        verify(connections).incrementAndGet();
        verify(connections, times(2)).expire(Duration.ofSeconds(60));
        verify(onlineSet).add("1", TTL_MILLIS, TimeUnit.MILLISECONDS);
        var captor = ArgumentCaptor.forClass(String.class);
        verify(globalTopic).publish(captor.capture());
        var event = objectMapper.readTree(captor.getValue());
        assertThat(event.get("event").asText()).isEqualTo("ONLINE");
        assertThat(event.get("userId").asText()).isEqualTo("1");
    }

    @Test
    void markOfflineLastConnectionPublishesOfflineGloballyAndToUserRooms() throws Exception {
        var service = service();
        stubPresenceKeys("1");
        when(connections.decrementAndGet()).thenReturn(0L);
        when(connections.delete()).thenReturn(true);
        when(onlineSet.remove("1")).thenReturn(true);
        when(redissonClient.<String>getSet("chat:user:1:rooms")).thenReturn(userRooms);
        when(userRooms.readAll()).thenReturn(Set.of("o1a1d2"));
        when(redissonClient.getTopic("chat:presence:events")).thenReturn(globalTopic);
        when(redissonClient.getTopic("chat:room:o1a1d2")).thenReturn(roomTopic);
        when(globalTopic.publish(anyString())).thenReturn(1L);
        when(roomTopic.publish(anyString())).thenReturn(1L);

        service.markOffline("1");

        verify(connections).delete();
        verify(onlineSet).remove("1");
        var captor = ArgumentCaptor.forClass(String.class);
        verify(globalTopic).publish(captor.capture());
        verify(roomTopic).publish(anyString());
        var event = objectMapper.readTree(captor.getValue());
        assertThat(event.get("type").asText()).isEqualTo("PRESENCE");
        assertThat(event.get("event").asText()).isEqualTo("OFFLINE");
        assertThat(event.get("userId").asText()).isEqualTo("1");
    }

    @Test
    void markOfflineKeepsUserOnlineWhileOtherConnectionsRemain() {
        var service = service();
        stubPresenceKeys("1");
        when(connections.decrementAndGet()).thenReturn(1L);

        service.markOffline("1");

        verify(connections, never()).delete();
        verify(onlineSet, never()).remove(anyString());
        verify(redissonClient, never()).getTopic(anyString());
    }

    @Test
    void markOfflineCleansUpNegativeCountWithoutPublishing() {
        var service = service();
        stubPresenceKeys("1");
        when(connections.decrementAndGet()).thenReturn(-1L);
        when(connections.delete()).thenReturn(true);
        when(onlineSet.remove("1")).thenReturn(true);

        service.markOffline("1");

        verify(connections).delete();
        verify(onlineSet).remove("1");
        verify(redissonClient, never()).getTopic(anyString());
    }

    @Test
    void markOnlineRollsBackAndPublishesBestEffortOfflineWhenRoomPublishFails() throws Exception {
        var service = service();
        stubPresenceKeys("1");
        when(connections.incrementAndGet()).thenReturn(1L);
        when(connections.decrementAndGet()).thenReturn(0L);
        when(connections.expire(Duration.ofSeconds(60))).thenReturn(true);
        when(connections.delete()).thenReturn(true);
        when(onlineSet.add("1", TTL_MILLIS, TimeUnit.MILLISECONDS)).thenReturn(true);
        when(onlineSet.remove("1")).thenReturn(true);
        when(redissonClient.<String>getSet("chat:user:1:rooms")).thenReturn(userRooms);
        when(userRooms.readAll()).thenReturn(Set.of("o1a1d2"));
        when(redissonClient.getTopic("chat:presence:events")).thenReturn(globalTopic);
        when(redissonClient.getTopic("chat:room:o1a1d2")).thenReturn(roomTopic);
        when(globalTopic.publish(anyString())).thenReturn(1L);
        when(roomTopic.publish(anyString())).thenThrow(new IllegalStateException("publish failed"));

        assertThatThrownBy(() -> service.markOnline("1"))
                .isInstanceOf(ChatStorageException.class);

        verify(connections).decrementAndGet();
        verify(connections).delete();
        verify(onlineSet).remove("1");
        var captor = ArgumentCaptor.forClass(String.class);
        verify(globalTopic, times(2)).publish(captor.capture());
        assertThat(objectMapper.readTree(captor.getAllValues().get(0))
                .get("event")
                .asText()).isEqualTo("ONLINE");
        assertThat(objectMapper.readTree(captor.getAllValues().get(1))
                .get("event")
                .asText()).isEqualTo("OFFLINE");
        verify(roomTopic, times(2)).publish(anyString());
    }

    @Test
    void markOnlineRollsBackWithoutOfflineWhenGlobalPublishFails() {
        var service = service();
        stubPresenceKeys("1");
        when(connections.incrementAndGet()).thenReturn(1L);
        when(connections.decrementAndGet()).thenReturn(0L);
        when(connections.expire(Duration.ofSeconds(60))).thenReturn(true);
        when(connections.delete()).thenReturn(true);
        when(onlineSet.add("1", TTL_MILLIS, TimeUnit.MILLISECONDS)).thenReturn(true);
        when(onlineSet.remove("1")).thenReturn(true);
        when(redissonClient.getTopic("chat:presence:events")).thenReturn(globalTopic);
        when(globalTopic.publish(anyString())).thenThrow(new IllegalStateException("publish failed"));

        assertThatThrownBy(() -> service.markOnline("1"))
                .isInstanceOf(ChatStorageException.class);

        verify(connections).decrementAndGet();
        verify(connections).delete();
        verify(onlineSet).remove("1");
        verify(globalTopic, times(1)).publish(anyString());
        verify(redissonClient, never()).getTopic("chat:room:o1a1d2");
    }

    @Test
    void markOnlineWrapsRedisFailureWhenIncrementFails() {
        var service = service();
        stubPresenceKeys("1");
        when(connections.incrementAndGet()).thenThrow(new IllegalStateException("redis unavailable"));

        assertThatThrownBy(() -> service.markOnline("1"))
                .isInstanceOf(ChatStorageException.class)
                .hasMessage("Unable to update presence");

        verify(connections, never()).decrementAndGet();
        verify(onlineSet, never()).remove(anyString());
        verify(redissonClient, never()).getTopic(anyString());
    }

    @Test
    void getOnlineUserIdsReturnsDistinctNumericallySortedUsers() {
        var service = service();
        when(redissonClient.<String>getSetCache("chat:presence:online")).thenReturn(onlineSet);
        when(onlineSet.readAll()).thenReturn(Set.of("10", "2"));

        var online = service.getOnlineUserIds();

        assertThat(online).containsExactly("2", "10");
    }

    @Test
    void isOnlineReadsOnlineSetAndHandlesBlankInput() {
        var service = service();
        when(redissonClient.<String>getSetCache("chat:presence:online")).thenReturn(onlineSet);
        when(onlineSet.readAll()).thenReturn(Set.of("2"));

        assertThat(service.isOnline("2")).isTrue();
        assertThat(service.isOnline("3")).isFalse();
        assertThat(service.isOnline(null)).isFalse();
        assertThat(service.isOnline("  ")).isFalse();
    }

    @Test
    void onlineAmongReturnsCandidateIntersectionNumericallySorted() {
        var service = service();
        when(redissonClient.<String>getSetCache("chat:presence:online")).thenReturn(onlineSet);
        when(onlineSet.readAll()).thenReturn(Set.of("20", "2", "10"));

        var online = service.onlineAmong(List.of("20", "2", "99", "10", "2"));

        assertThat(online).containsExactly("2", "10", "20");
    }

    @Test
    void onlineReadWrapsRedisFailure() {
        var service = service();
        when(redissonClient.<String>getSetCache("chat:presence:online")).thenReturn(onlineSet);
        when(onlineSet.readAll()).thenThrow(new IllegalStateException("redis unavailable"));

        assertThatThrownBy(service::getOnlineUserIds)
                .isInstanceOf(ChatStorageException.class)
                .hasMessage("Unable to read presence");
    }

    @Test
    void markOnlineRejectsInvalidUserIdWithoutRedisCalls() {
        var service = service();

        assertThatThrownBy(() -> service.markOnline(" "))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(redissonClient);
    }

    private void stubPresenceKeys(String userId) {
        when(redissonClient.getAtomicLong("chat:presence:conn:" + userId)).thenReturn(connections);
        when(redissonClient.<String>getSetCache("chat:presence:online")).thenReturn(onlineSet);
    }

    private PresenceService service() {
        var properties = new ChatProperties(
                new ChatProperties.Redis("redis://localhost:6379"),
                List.of("http://localhost:4200"),
                2000,
                200,
                Duration.ofSeconds(60),
                Duration.ofSeconds(30)
        );
        return new PresenceService(redissonClient, objectMapper, properties);
    }
}
