package za.co.speedoh.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import za.co.speedoh.config.ChatProperties;
import za.co.speedoh.exceptions.ChatStorageException;

import java.time.Duration;
import java.util.List;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PresenceTicketServiceTest {

    private static final Pattern URL_SAFE_TOKEN = Pattern.compile("^[A-Za-z0-9_-]{32,}$");

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Mock
    private RedissonClient redissonClient;

    @Mock
    private RBucket<String> bucket;

    @Test
    void issueTicketStoresJsonPayloadWithConfiguredTtl() throws Exception {
        var service = service();
        when(redissonClient.<String>getBucket(anyString())).thenReturn(bucket);

        var response = service.issueTicket("1");

        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> payloadCaptor = ArgumentCaptor.forClass(String.class);
        verify(redissonClient).getBucket(keyCaptor.capture());
        verify(bucket).set(payloadCaptor.capture(), eq(Duration.ofSeconds(30)));
        assertThat(keyCaptor.getValue()).isEqualTo("chat:presence-ticket:" + response.ticket());
        assertThat(response.ticket()).matches(URL_SAFE_TOKEN);
        assertThat(response.ticket()).hasSizeGreaterThanOrEqualTo(43);
        assertThat(response.ticket()).doesNotContain("=");
        assertThat(response.expiresInSeconds()).isEqualTo(30L);
        var payload = objectMapper.readTree(payloadCaptor.getValue());
        assertThat(payload.get("userId").asText()).isEqualTo("1");
        assertThat(payload.size()).isEqualTo(1);
    }

    @Test
    void issueTicketGeneratesUniqueTickets() {
        var service = service();
        when(redissonClient.<String>getBucket(anyString())).thenReturn(bucket);

        var first = service.issueTicket("1");
        var second = service.issueTicket("1");

        assertThat(first.ticket()).isNotEqualTo(second.ticket());
    }

    @Test
    void issueTicketWrapsRedisFailures() {
        var service = service();
        when(redissonClient.<String>getBucket(anyString())).thenReturn(bucket);
        org.mockito.Mockito.doThrow(new IllegalStateException("redis unavailable"))
                .when(bucket)
                .set(anyString(), eq(Duration.ofSeconds(30)));

        assertThatThrownBy(() -> service.issueTicket("1"))
                .isInstanceOf(ChatStorageException.class)
                .hasMessage("Unable to issue presence ticket");
    }

    @Test
    void consumeTicketReturnsPayloadOnFirstUseAndEmptyOnSecondUse() {
        var service = service();
        var ticket = "a".repeat(43);
        when(redissonClient.<String>getBucket("chat:presence-ticket:" + ticket)).thenReturn(bucket);
        when(bucket.getAndDelete()).thenReturn("{\"userId\":\"7\"}", null);

        var first = service.consumeTicket(ticket);
        var second = service.consumeTicket(ticket);

        assertThat(first).isPresent();
        assertThat(first.get().userId()).isEqualTo("7");
        assertThat(second).isEmpty();
    }

    @Test
    void consumeTicketRejectsMissingOrMalformedTicketWithoutRedisCall() {
        var service = service();

        assertThat(service.consumeTicket(null)).isEmpty();
        assertThat(service.consumeTicket("")).isEmpty();
        assertThat(service.consumeTicket("short-token")).isEmpty();
        assertThat(service.consumeTicket("a".repeat(43) + "!")).isEmpty();
        verifyNoInteractions(redissonClient);
    }

    @Test
    void consumeTicketRejectsMalformedOrInvalidPayload() {
        var service = service();
        var ticket = "b".repeat(43);
        when(redissonClient.<String>getBucket("chat:presence-ticket:" + ticket)).thenReturn(bucket);
        when(bucket.getAndDelete())
                .thenReturn("{not-json", "{}", "{\"userId\":\"  \"}", null);

        assertThat(service.consumeTicket(ticket)).isEmpty();
        assertThat(service.consumeTicket(ticket)).isEmpty();
        assertThat(service.consumeTicket(ticket)).isEmpty();
        assertThat(service.consumeTicket(ticket)).isEmpty();
    }

    @Test
    void consumeTicketWrapsRedisFailures() {
        var service = service();
        var ticket = "c".repeat(43);
        when(redissonClient.<String>getBucket("chat:presence-ticket:" + ticket)).thenReturn(bucket);
        when(bucket.getAndDelete()).thenThrow(new IllegalStateException("redis unavailable"));

        assertThatThrownBy(() -> service.consumeTicket(ticket))
                .isInstanceOf(ChatStorageException.class)
                .hasMessage("Unable to consume presence ticket");
    }

    private PresenceTicketService service() {
        var properties = new ChatProperties(
                new ChatProperties.Redis("redis://localhost:6379"),
                List.of("http://localhost:4200"),
                2000,
                200,
                Duration.ofSeconds(60),
                Duration.ofSeconds(30)
        );
        return new PresenceTicketService(redissonClient, objectMapper, properties);
    }
}
