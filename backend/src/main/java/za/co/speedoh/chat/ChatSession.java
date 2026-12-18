package za.co.speedoh.chat;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

final class ChatSession {

    private static final Logger log = LoggerFactory.getLogger(ChatSession.class);

    private final WebSocketSession session;
    private final String roomId;
    private final String userId;
    private final Consumer<ChatSession> failureListener;
    private final Object sendLock = new Object();
    private final Deque<PendingFrame> pendingFrames = new ArrayDeque<>();
    private final AtomicBoolean cleanupClaimed = new AtomicBoolean();
    private volatile boolean presenceActive;
    private boolean ready;
    private boolean closed;
    private boolean failed;

    ChatSession(WebSocketSession session,
                String roomId,
                String userId,
                Consumer<ChatSession> failureListener) {
        this.session = session;
        this.roomId = roomId;
        this.userId = userId;
        this.failureListener = failureListener;
    }

    WebSocketSession webSocketSession() {
        return session;
    }

    String sessionId() {
        return session.getId();
    }

    String roomId() {
        return roomId;
    }

    String userId() {
        return userId;
    }

    void markPresenceActive() {
        presenceActive = true;
    }

    boolean isPresenceActive() {
        return presenceActive;
    }

    boolean claimCleanup() {
        return cleanupClaimed.compareAndSet(false, true);
    }

    void deliver(String payload, String messageId) {
        var failedNow = false;
        synchronized (sendLock) {
            if (closed || failed) {
                return;
            }
            if (!ready) {
                pendingFrames.addLast(new PendingFrame(payload, messageId));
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
                pendingFrames.addLast(new PendingFrame(payload, null));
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

    boolean completeJoin(String onlineUsersPayload,
                         String historyPayload,
                         Set<String> historyMessageIds) {
        var failedNow = false;
        boolean joined;
        synchronized (sendLock) {
            if (closed || failed) {
                return false;
            }
            var ok = sendUnlocked(onlineUsersPayload) && sendUnlocked(historyPayload);
            if (ok) {
                ready = true;
                ok = flushPending(historyMessageIds);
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

    private boolean flushPending(Set<String> historyMessageIds) {
        while (!pendingFrames.isEmpty()) {
            var frame = pendingFrames.pollFirst();
            if (Objects.nonNull(frame.messageId()) && historyMessageIds.contains(frame.messageId())) {
                continue;
            }
            if (!sendUnlocked(frame.payload())) {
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
            log.warn("Chat session is not open room={} userId={} sessionId={}", roomId, userId, session.getId());
            failed = true;
            return false;
        }
        try {
            session.sendMessage(new TextMessage(payload));
            return true;
        } catch (IOException ex) {
            log.warn("Failed to send chat frame room={} userId={} sessionId={}", roomId, userId, session.getId(), ex);
            failed = true;
            return false;
        } catch (RuntimeException ex) {
            log.warn("Failed to send chat frame room={} userId={} sessionId={}", roomId, userId, session.getId(), ex);
            failed = true;
            return false;
        }
    }

    private void notifyFailure() {
        try {
            failureListener.accept(this);
        } catch (RuntimeException ex) {
            log.error("Chat session failure handler failed room={} userId={}", roomId, userId, ex);
        }
    }

    private record PendingFrame(String payload, String messageId) {
    }
}
