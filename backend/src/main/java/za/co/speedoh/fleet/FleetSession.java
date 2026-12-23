package za.co.speedoh.fleet;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import za.co.speedoh.chat.model.ErrorFrame;
import za.co.speedoh.fleet.model.FleetViewport;

import java.io.IOException;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

final class FleetSession {

    private static final Logger log = LoggerFactory.getLogger(FleetSession.class);
    private static final ObjectMapper ERROR_MAPPER = new ObjectMapper();

    private final WebSocketSession session;
    private final String userId;
    private final Consumer<FleetSession> failureListener;
    private final AtomicBoolean cleanupClaimed = new AtomicBoolean();
    private FleetViewport viewport;
    private Set<Long> visibleDriverIds = new HashSet<>();
    private boolean closed;
    private boolean failed;

    FleetSession(WebSocketSession session,
                 String userId,
                 Consumer<FleetSession> failureListener) {
        this.session = session;
        this.userId = userId;
        this.failureListener = failureListener;
    }

    WebSocketSession webSocketSession() {
        return session;
    }

    String sessionId() {
        return session.getId();
    }

    String userId() {
        return userId;
    }

    boolean claimCleanup() {
        return cleanupClaimed.compareAndSet(false, true);
    }

    synchronized boolean isActive() {
        return !closed && !failed;
    }

    synchronized Optional<FleetViewport> viewport() {
        return Optional.ofNullable(viewport);
    }

    synchronized Set<Long> visibleDriverIds() {
        return Set.copyOf(visibleDriverIds);
    }

    synchronized void markVisible(Long driverId) {
        visibleDriverIds.add(driverId);
    }

    synchronized boolean unmarkVisible(Long driverId) {
        return visibleDriverIds.remove(driverId);
    }

    synchronized void markClosed() {
        closed = true;
    }

    void applySnapshot(FleetViewport viewport,
                       Set<Long> visibleIds,
                       String snapshotPayload) {
        var failedNow = false;
        synchronized (this) {
            if (closed || failed) {
                return;
            }
            this.viewport = viewport;
            this.visibleDriverIds = new HashSet<>(visibleIds);
            failedNow = !sendUnlocked(snapshotPayload);
        }
        if (failedNow) {
            notifyFailure();
        }
    }

    void sendError(String code, String message) {
        sendDirect(serializeError(code, message));
    }

    void sendDirect(String payload) {
        var failedNow = false;
        synchronized (this) {
            if (closed || failed) {
                return;
            }
            failedNow = !sendUnlocked(payload);
        }
        if (failedNow) {
            notifyFailure();
        }
    }

    boolean sendUnlocked(String payload) {
        if (closed || failed) {
            return false;
        }
        if (!session.isOpen()) {
            log.warn("Fleet session is not open userId={} sessionId={}", userId, session.getId());
            failed = true;
            return false;
        }
        try {
            session.sendMessage(new TextMessage(payload));
            return true;
        } catch (IOException ex) {
            log.warn("Failed to send fleet frame userId={} sessionId={}", userId, session.getId(), ex);
            failed = true;
            return false;
        } catch (RuntimeException ex) {
            log.warn("Failed to send fleet frame userId={} sessionId={}", userId, session.getId(), ex);
            failed = true;
            return false;
        }
    }

    void notifyFailure() {
        try {
            failureListener.accept(this);
        } catch (RuntimeException ex) {
            log.error("Fleet session failure handler failed userId={}", userId, ex);
        }
    }

    private String serializeError(String code, String message) {
        try {
            return ERROR_MAPPER.writeValueAsString(ErrorFrame.of(code, message));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Unable to serialize fleet error frame", ex);
        }
    }
}
