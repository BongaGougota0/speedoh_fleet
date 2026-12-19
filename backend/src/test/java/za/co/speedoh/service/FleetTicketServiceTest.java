package za.co.speedoh.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import za.co.speedoh.config.FleetProperties;
import za.co.speedoh.exceptions.FleetStorageException;

import java.time.Duration;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FleetTicketServiceTest {

    private static final Pattern URL_SAFE_TOKEN = Pattern.compile("^[A-Za-z0-9_-]{32,}$");

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Mock
    private RedissonClient redissonClient;

    @Mock
    private RBucket<String> bucket;

    @Test
    void issueTicketStoresJsonPayloadWithConfiguredTtl() throws Exception {
        var service = service(Duration.ofSeconds(30));
        when(redissonClient.<String>getBucket(anyString())).thenReturn(bucket);

        var response = service.issueTicket("1");

        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> payloadCaptor = ArgumentCaptor.forClass(String.class);
        verify(redissonClient).getBucket(keyCaptor.capture());
        verify(bucket).set(payloadCaptor.capture(), eq(Duration.ofSeconds(30)));
        assertThat(keyCaptor.getValue()).isEqualTo("fleet:tickets:" + response.ticket());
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
        var service = service(Duration.ofSeconds(30));
        when(redissonClient.<String>getBucket(anyString())).thenReturn(bucket);

        var first = service.issueTicket("1");
        var second = service.issueTicket("1");

        assertThat(first.ticket()).isNotEqualTo(second.ticket());
    }

    @Test
    void issueTicketHonorsCustomTicketTtl() {
        var service = service(Duration.ofSeconds(45));
        when(redissonClient.<String>getBucket(anyString())).thenReturn(bucket);

        var response = service.issueTicket("1");

        verify(bucket).set(anyString(), eq(Duration.ofSeconds(45)));
        assertThat(response.expiresInSeconds()).isEqualTo(45L);
    }

    @Test
    void issueTicketRejectsBlankUserId() {
        var service = service(Duration.ofSeconds(30));

        assertThatThrownBy(() -> service.issueTicket("  "))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(redissonClient);
    }

    @Test
    void issueTicketWrapsRedisFailures() {
        var service = service(Duration.ofSeconds(30));
        when(redissonClient.<String>getBucket(anyString())).thenReturn(bucket);
        doThrow(new IllegalStateException("redis unavailable"))
                .when(bucket)
                .set(anyString(), eq(Duration.ofSeconds(30)));

        assertThatThrownBy(() -> service.issueTicket("1"))
                .isInstanceOf(FleetStorageException.class)
                .hasMessage("Unable to issue fleet ticket");
    }

    @Test
    void consumeTicketReturnsPayloadOnFirstUseAndEmptyOnSecondUse() {
        var service = service(Duration.ofSeconds(30));
        var ticket = "a".repeat(43);
        when(redissonClient.<String>getBucket("fleet:tickets:" + ticket)).thenReturn(bucket);
        when(bucket.getAndDelete()).thenReturn("{\"userId\":\"7\"}", null);

        var first = service.consumeTicket(ticket);
        var second = service.consumeTicket(ticket);

        assertThat(first).isPresent();
        assertThat(first.get().userId()).isEqualTo("7");
        assertThat(second).isEmpty();
    }

    @Test
    void consumeTicketRejectsMissingOrMalformedTicketWithoutRedisCall() {
        var service = service(Duration.ofSeconds(30));

        assertThat(service.consumeTicket(null)).isEmpty();
        assertThat(service.consumeTicket("")).isEmpty();
        assertThat(service.consumeTicket("short-token")).isEmpty();
        assertThat(service.consumeTicket("a".repeat(43) + "!")).isEmpty();
        verifyNoInteractions(redissonClient);
    }

    @Test
    void consumeTicketRejectsMalformedOrInvalidPayload() {
        var service = service(Duration.ofSeconds(30));
        var ticket = "b".repeat(43);
        when(redissonClient.<String>getBucket("fleet:tickets:" + ticket)).thenReturn(bucket);
        when(bucket.getAndDelete())
                .thenReturn("{not-json", "{}", "{\"userId\":\"  \"}", "{\"userId\":null}", null);

        assertThat(service.consumeTicket(ticket)).isEmpty();
        assertThat(service.consumeTicket(ticket)).isEmpty();
        assertThat(service.consumeTicket(ticket)).isEmpty();
        assertThat(service.consumeTicket(ticket)).isEmpty();
        assertThat(service.consumeTicket(ticket)).isEmpty();
    }

    @Test
    void consumeTicketWrapsRedisFailures() {
        var service = service(Duration.ofSeconds(30));
        var ticket = "c".repeat(43);
        when(redissonClient.<String>getBucket("fleet:tickets:" + ticket)).thenReturn(bucket);
        when(bucket.getAndDelete()).thenThrow(new IllegalStateException("redis unavailable"));

        assertThatThrownBy(() -> service.consumeTicket(ticket))
                .isInstanceOf(FleetStorageException.class)
                .hasMessage("Unable to consume fleet ticket");
    }

    private FleetTicketService service(Duration ticketTtl) {
        var properties = new FleetProperties(
                Duration.ofMinutes(2),
                ticketTtl,
                50
        );
        return new FleetTicketService(redissonClient, objectMapper, properties);
    }
}
