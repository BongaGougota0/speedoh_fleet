package za.co.speedoh.presence;

import org.springframework.http.HttpHeaders;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketExtension;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

final class StubWebSocketSession implements WebSocketSession {

    private final String id;
    private final Map<String, Object> attributes = new ConcurrentHashMap<>();
    private final List<String> sentPayloads = new CopyOnWriteArrayList<>();
    private final AtomicReference<CloseStatus> closeStatus = new AtomicReference<>();
    private final AtomicBoolean open = new AtomicBoolean(true);
    private final AtomicInteger activeSends = new AtomicInteger();
    private final AtomicInteger maxConcurrentSends = new AtomicInteger();
    private volatile boolean failSends;
    private volatile int sendDelayIterations;
    private volatile Consumer<String> onSend;

    StubWebSocketSession(String id) {
        this.id = id;
    }

    @Override
    public String getId() {
        return id;
    }

    @Override
    public URI getUri() {
        return URI.create("ws://localhost/presence");
    }

    @Override
    public HttpHeaders getHandshakeHeaders() {
        return new HttpHeaders();
    }

    @Override
    public Map<String, Object> getAttributes() {
        return attributes;
    }

    @Override
    public Principal getPrincipal() {
        return null;
    }

    @Override
    public InetSocketAddress getLocalAddress() {
        return null;
    }

    @Override
    public InetSocketAddress getRemoteAddress() {
        return null;
    }

    @Override
    public String getAcceptedProtocol() {
        return null;
    }

    @Override
    public void setTextMessageSizeLimit(int messageSizeLimit) {
    }

    @Override
    public int getTextMessageSizeLimit() {
        return 0;
    }

    @Override
    public void setBinaryMessageSizeLimit(int messageSizeLimit) {
    }

    @Override
    public int getBinaryMessageSizeLimit() {
        return 0;
    }

    @Override
    public List<WebSocketExtension> getExtensions() {
        return List.of();
    }

    @Override
    public void sendMessage(WebSocketMessage<?> message) throws IOException {
        if (failSends) {
            throw new IOException("Simulated send failure");
        }
        if (!open.get()) {
            throw new IOException("Session is closed");
        }
        var active = activeSends.incrementAndGet();
        maxConcurrentSends.accumulateAndGet(active, Math::max);
        try {
            for (var i = 0; i < sendDelayIterations; i++) {
                Thread.onSpinWait();
            }
            var payload = ((TextMessage) message).getPayload();
            var hook = onSend;
            if (hook != null) {
                hook.accept(payload);
            }
            sentPayloads.add(payload);
        } finally {
            activeSends.decrementAndGet();
        }
    }

    @Override
    public boolean isOpen() {
        return open.get();
    }

    @Override
    public void close() {
        open.set(false);
    }

    @Override
    public void close(CloseStatus status) {
        closeStatus.set(status);
        open.set(false);
    }

    List<String> sentPayloads() {
        return List.copyOf(sentPayloads);
    }

    void clearSentPayloads() {
        sentPayloads.clear();
    }

    CloseStatus closeStatus() {
        return closeStatus.get();
    }

    void failSends() {
        failSends = true;
    }

    void setOpen(boolean value) {
        open.set(value);
    }

    void setSendDelayIterations(int sendDelayIterations) {
        this.sendDelayIterations = sendDelayIterations;
    }

    void setOnSend(Consumer<String> onSend) {
        this.onSend = onSend;
    }

    int maxConcurrentSends() {
        return maxConcurrentSends.get();
    }
}
