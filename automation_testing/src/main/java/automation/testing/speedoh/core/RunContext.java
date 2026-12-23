package automation.testing.speedoh.core;

import automation.testing.speedoh.config.PlaywrightSession;
import automation.testing.speedoh.config.SimulationConfig;
import automation.testing.speedoh.util.SimulationStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

public final class RunContext {

    private static final Logger log = LoggerFactory.getLogger(RunContext.class);

    private final SimulationConfig cfg;
    private final RouteSimulator route;
    private final String token = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    private final ReportRecorder recorder = new ReportRecorder();
    private final List<Failure> failures = Collections.synchronizedList(new ArrayList<>());
    private final Set<PlaywrightSession> activeSessions = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean cancelled = new AtomicBoolean(false);

    public RunContext(SimulationConfig cfg, RouteSimulator route) {
        this.cfg = cfg;
        this.route = route;
    }

    public boolean isCancelled() {
        return cancelled.get();
    }

    public void recordFailure(String label, Throwable ex) {
        failures.add(new Failure(label, ex));
        cancelled.set(true);
    }

    public List<Failure> failures() {
        synchronized (failures) {
            return List.copyOf(failures);
        }
    }

    public String failureSummary() {
        var snapshot = failures();
        if (snapshot.isEmpty()) {
            return "";
        }
        return snapshot.stream()
                .map(failure -> failure.label() + ": " + describe(failure.error()))
                .collect(Collectors.joining("; "));
    }

    private static String describe(Throwable error) {
        if (Objects.isNull(error)) {
            return "unknown failure";
        }
        var message = error.getMessage();
        if (Objects.isNull(message) || message.isBlank()) {
            return error.getClass().getSimpleName();
        }
        return error.getClass().getSimpleName() + ": " + message;
    }

    public String token() {
        return token;
    }

    public SimulationConfig cfg() {
        return cfg;
    }

    public RouteSimulator route() {
        return route;
    }

    public ReportRecorder recorder() {
        return recorder;
    }

    public void registerSession(PlaywrightSession session) {
        if (Objects.nonNull(session)) {
            activeSessions.add(session);
        }
    }

    public void unregisterSession(PlaywrightSession session) {
        if (Objects.nonNull(session)) {
            activeSessions.remove(session);
        }
    }

    public void closeActiveSessionsForTerminalStatus(String status) {
        if (!SimulationStatus.COMPLETED.equals(status) && !SimulationStatus.FAILED.equals(status)) {
            return;
        }
        var sessions = List.copyOf(activeSessions);
        if (sessions.isEmpty()) {
            return;
        }
        log.info("Closing {} remaining browser session(s) for terminal status {}", sessions.size(), status);
        for (var session : sessions) {
            try {
                session.close();
            } catch (RuntimeException ex) {
                log.warn("Failed to close Playwright session for terminal status {}", status, ex);
            } finally {
                activeSessions.remove(session);
            }
        }
    }

    public record Failure(String label, Throwable error) {
    }
}
