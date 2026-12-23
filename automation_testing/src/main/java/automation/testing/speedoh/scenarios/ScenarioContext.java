package automation.testing.speedoh.scenarios;

import automation.testing.speedoh.config.SimulationConfig;
import automation.testing.speedoh.core.LocationDriver;
import automation.testing.speedoh.core.RunContext;
import automation.testing.speedoh.core.TestUser;
import automation.testing.speedoh.service.ScreenShotService;
import com.microsoft.playwright.Page;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ScenarioContext {

    private static final Logger log = LoggerFactory.getLogger(ScenarioContext.class);

    private final TestUser user;
    private final Page page;
    private final LocationDriver location;
    private final SimulationConfig cfg;
    private final RunContext runContext;
    private final AtomicBoolean failureCaptured = new AtomicBoolean(false);

    public ScenarioContext(TestUser user,
                           Page page,
                           LocationDriver location,
                           SimulationConfig cfg,
                           RunContext runContext) {
        this.user = user;
        this.page = page;
        this.location = location;
        this.cfg = cfg;
        this.runContext = runContext;
    }

    public TestUser user() {
        return user;
    }

    public Page page() {
        return page;
    }

    public SimulationConfig cfg() {
        return cfg;
    }

    public RunContext runContext() {
        return runContext;
    }

    public Path screenshot(String label, String message) {
        var path = ScreenShotService.capture(page, label);
        runContext.recorder().add(message, path);
        return path;
    }

    public void step(String name, Runnable action) {
        log.info("[{}] STEP {}", user.email(), name);
        try {
            action.run();
        } catch (RuntimeException ex) {
            captureFailure(name);
            throw ex;
        }
    }

    public void captureFailure(String stepName) {
        if (!failureCaptured.compareAndSet(false, true)) {
            return;
        }
        try {
            var label = "failure-" + sanitize(user.email()) + "-" + sanitize(stepName);
            var path = ScreenShotService.capture(page, label);
            runContext.recorder().add(
                    "Failure screenshot during '" + stepName + "' for " + user.email(),
                    path);
        } catch (RuntimeException ex) {
            log.warn("Could not capture failure screenshot for {} step {}", user.email(), stepName, ex);
        }
    }

    public void tick() {
        requireLocation().tick();
    }

    public void moveFor(long millis) {
        requireLocation().moveFor(millis);
    }

    public LocationDriver requireLocation() {
        if (!"driver".equalsIgnoreCase(user.role())) {
            throw new IllegalStateException("Location driver is only available for driver users");
        }
        return location;
    }

    private static String sanitize(String value) {
        return value.replaceAll("[^a-zA-Z0-9]", "_");
    }
}
