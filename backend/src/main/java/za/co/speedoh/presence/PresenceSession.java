package za.co.speedoh.presence;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

final class PresenceSession {

    private static final Logger log = LoggerFactory.getLogger(PresenceSession.class);

    private final WebSocketSession session;
    private final String userId;
    private final Consumer<PresenceSession> failureListener;
    private final Object sendLock = new Object();
    private final Deque<String> pendingFrames = new ArrayDeque<>();
    private final AtomicBoolean cleanupClaimed = new AtomicBoolean();
    private volatile boolean presenceMarked;
    private boolean ready;
    private boolean closed;
    private boolean failed;

    PresenceSession(WebSocketSession session,
                    String userId,
                    Consumer<PresenceSession> failureListener) {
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

    void markPresenceMarked() {
        presenceMarked = true;
    }

    boolean isPresenceMarked() {
        return presenceMarked;
    }

    boolean claimCleanup() {
        return cleanupClaimed.compareAndSet(false, true);
    }

    void deliver(String payload) {
        var failedNow = false;
        synchronized (sendLock) {
            if (closed || failed) {
                return;
            }
            if (!ready) {
                pendingFrames.addLast(payload);
                return;
            }
            failedNow = !sendUnlocked(payload);
        }
        if (failedNow) {
            notifyFailure();
        }
    }

    boolean sendDirect(String payload) {
        var failedNow = false;
        boolean sent;
        synchronized (sendLock) {
            if (closed || failed) {
                return false;
            }
            if (!ready) {
                pendingFrames.addLast(payload);
                return true;
            }
            sent = sendUnlocked(payload);
            failedNow = !sent;
        }
        if (failedNow) {
            notifyFailure();
        }
        return sent;
    }

    boolean completeJoin(String snapshotPayload) {
        var failedNow = false;
        boolean joined;
        synchronized (sendLock) {
            if (closed || failed) {
                return false;
            }
            var ok = sendUnlocked(snapshotPayload);
            if (ok) {
                ready = true;
                ok = flushPending();
            }
            pendingFrames.clear();
            if (!ok) {
                failed = true;
                failedNow = true;
            }
            joined = ok;
        }
        if (failedNow) {
            notifyFailure();
        }
        return joined;
    }

    void markClosed() {
        synchronized (sendLock) {
            closed = true;
            pendingFrames.clear();
        }
    }

    private boolean flushPending() {
        while (!pendingFrames.isEmpty()) {
            var payload = pendingFrames.pollFirst();
            if (!sendUnlocked(payload)) {
                return false;
            }
        }
        return true;
    }

    private boolean sendUnlocked(String payload) {
        if (closed || failed) {
            return false;
        }
        if (!session.isOpen()) {
            log.warn("Presence session is not open userId={} sessionId={}", userId, session.getId());
            failed = true;
            return false;
        }
        try {
            session.sendMessage(new TextMessage(payload));
            return true;
        } catch (IOException ex) {
            log.warn("Failed to send presence frame userId={} sessionId={}", userId, session.getId(), ex);
            failed = true;
            return false;
        } catch (RuntimeException ex) {
            log.warn("Failed to send presence frame userId={} sessionId={}", userId, session.getId(), ex);
            failed = true;
            return false;
        }
    }

    private void notifyFailure() {
        try {
            failureListener.accept(this);
        } catch (RuntimeException ex) {
            log.error("Presence session failure handler failed userId={}", userId, ex);
        }
    }
}
