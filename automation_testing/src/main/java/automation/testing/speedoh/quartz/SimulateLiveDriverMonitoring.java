package automation.testing.speedoh.quartz;

import automation.testing.speedoh.core.RunContext;
import automation.testing.speedoh.core.SeedDirectory;
import automation.testing.speedoh.core.SimulatedUser;
import automation.testing.speedoh.core.SimulationRunner;
import automation.testing.speedoh.core.TestUser;
import automation.testing.speedoh.core.TestUserProvider;
import automation.testing.speedoh.exceptions.ScenarioExecutionException;
import automation.testing.speedoh.pages.LiveTrackingPage;
import automation.testing.speedoh.scenarios.ScenarioContext;
import automation.testing.speedoh.service.SimulationRunService;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

@DisallowConcurrentExecution
public class SimulateLiveDriverMonitoring extends QuartzProcessor {

    private static final int MIN_DRIVERS = 2;
    private static final double SHARED_START_DISTANCE = 0.0;
    private static final long ADMIN_FINISH_POLL_MILLIS = 500L;

    private final SimulationRunService runService;
    private final SimulationRunner runner;
    private final TestUserProvider userProvider;

    public SimulateLiveDriverMonitoring(SimulationRunService runService,
                                        SimulationRunner runner,
                                        TestUserProvider userProvider) {
        this.runService = runService;
        this.runner = runner;
        this.userProvider = userProvider;
    }

    @Override
    public void execute(JobExecutionContext context) throws JobExecutionException {
        var jobName = context.getJobDetail().getKey().getName();
        runService.runJob(jobName, this::runScenario);
    }

    private void runScenario(RunContext runContext) throws Exception {
        var cfg = runContext.cfg();
        var allUsers = userProvider.provision();
        var admin = requireAdmin(allUsers);
        var drivers = selectDrivers(allUsers, cfg.liveDriverEmails());
        if (drivers.size() < MIN_DRIVERS) {
            throw new IllegalStateException(
                    "SimulateLiveDriverMonitoring requires at least " + MIN_DRIVERS + " drivers");
        }
        var displayNames = new ArrayList<String>();
        for (var driver : drivers) {
            var displayName = SeedDirectory.displayName(driver.email())
                    .orElseThrow(() -> new IllegalStateException(
                            "Configured live driver is not a seeded driver account: " + driver.email()));
            if (SeedDirectory.firstOrderForDriver(driver.email()).isEmpty()) {
                throw new IllegalStateException(
                        "Configured live driver has no seeded vehicle assignment: " + driver.email());
            }
            displayNames.add(displayName);
        }

        var movementObserved = new CountDownLatch(1);
        var adminFinished = new CountDownLatch(1);
        var tasks = new ArrayList<SimulatedUser>();
        for (var driver : drivers) {
            tasks.add(new SimulatedUser(
                    driver,
                    ctx -> runDriverTask(ctx, movementObserved, adminFinished),
                    SHARED_START_DISTANCE,
                    runContext));
        }
        tasks.add(new SimulatedUser(
                admin,
                ctx -> runAdminTask(ctx, displayNames, movementObserved, adminFinished),
                0.0,
                runContext));
        runner.runAll(tasks, runContext);
    }

    private void runDriverTask(ScenarioContext ctx,
                               CountDownLatch movementObserved,
                               CountDownLatch adminFinished) {
        var cfg = ctx.cfg();
        var movementDurationMillis = cfg.liveMovementDurationMillis();
        ctx.step("driver moves along route", () -> {
            var deadline = System.nanoTime()
                    + TimeUnit.MILLISECONDS.toNanos(Math.max(0L, movementDurationMillis));
            ctx.requireLocation().moveWhile(
                    () -> movementObserved.getCount() > 0
                            && adminFinished.getCount() > 0
                            && !ctx.runContext().isCancelled()
                            && System.nanoTime() < deadline,
                    movementDurationMillis);
        });
        ctx.step("driver holds session for admin verification",
                () -> awaitAdminFinished(ctx, adminFinished, Math.max(0L, cfg.durationMillis())));
    }

    private void awaitAdminFinished(ScenarioContext ctx,
                                    CountDownLatch adminFinished,
                                    long timeoutMillis) {
        var deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(Math.max(0L, timeoutMillis));
        while (adminFinished.getCount() > 0
                && !ctx.runContext().isCancelled()
                && System.nanoTime() < deadline) {
            var remainingMillis = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
            var waitMillis = Math.min(ADMIN_FINISH_POLL_MILLIS, Math.max(1L, remainingMillis));
            try {
                if (adminFinished.await(waitMillis, TimeUnit.MILLISECONDS)) {
                    return;
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new ScenarioExecutionException(
                        "Interrupted while waiting for admin verification to finish", ex);
            }
        }
        if (adminFinished.getCount() > 0 && !ctx.runContext().isCancelled()) {
            throw new ScenarioExecutionException("Timed out waiting for admin verification to finish");
        }
    }

    private void runAdminTask(ScenarioContext ctx,
                              List<String> driverDisplayNames,
                              CountDownLatch movementObserved,
                              CountDownLatch adminFinished) {
        try {
            verifyLiveMovement(ctx, driverDisplayNames, movementObserved);
        } finally {
            adminFinished.countDown();
        }
    }

    private void verifyLiveMovement(ScenarioContext ctx,
                                    List<String> driverDisplayNames,
                                    CountDownLatch movementObserved) {
        var cfg = ctx.cfg();
        var markerTimeout = cfg.liveMarkerTimeoutMillis();
        var updateTimeout = cfg.liveUpdateTimeoutMillis();
        var live = new LiveTrackingPage(ctx.page());

        ctx.step("admin opens live tracking", () -> live.openAndWaitConnected(markerTimeout));
        ctx.step("admin sees markers for all drivers", () -> {
            for (var displayName : driverDisplayNames) {
                live.waitForMarker(displayName, markerTimeout);
            }
        });

        var initialStyles = new LinkedHashMap<String, String>();
        for (var displayName : driverDisplayNames) {
            initialStyles.put(displayName, live.markerStyle(displayName));
        }
        var token = ctx.runContext().token();
        var driverNames = String.join(", ", driverDisplayNames);
        ctx.screenshot("live-tracking-connected-" + token,
                "Admin live tracking connected with markers for " + driverNames);

        var movedDriverRef = new AtomicReference<String>();
        ctx.step("admin observes marker movement",
                () -> movedDriverRef.set(live.waitForMarkerMovement(initialStyles, updateTimeout)));
        var movedDriver = movedDriverRef.get();
        if (Objects.isNull(movedDriver) || movedDriver.isBlank()) {
            throw new ScenarioExecutionException("No marker movement was observed");
        }
        movementObserved.countDown();
        ctx.page().waitForTimeout(1200);
        ctx.screenshot("live-tracking-moved-" + token,
                "Marker movement observed for " + movedDriver);
        ctx.step("admin still sees moved driver marker",
                () -> live.waitForMarker(movedDriver, markerTimeout));
    }

    private static TestUser requireAdmin(List<TestUser> users) {
        return users.stream()
                .filter(user -> "admin".equalsIgnoreCase(user.role()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "SimulateLiveDriverMonitoring requires an admin user in users.csv"));
    }

    private static List<TestUser> selectDrivers(List<TestUser> allUsers, List<String> configured) {
        var csvDrivers = allUsers.stream()
                .filter(user -> "driver".equalsIgnoreCase(user.role()))
                .toList();
        if (csvDrivers.isEmpty()) {
            throw new IllegalStateException(
                    "SimulateLiveDriverMonitoring requires driver users in users.csv");
        }
        if (configured.isEmpty()) {
            return csvDrivers;
        }
        var selected = new ArrayList<TestUser>();
        for (var email : configured) {
            var normalized = email.trim().toLowerCase(Locale.ROOT);
            var match = csvDrivers.stream()
                    .filter(user -> user.email().equalsIgnoreCase(normalized))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException(
                            "Configured live driver not found in users.csv: " + email));
            var alreadySelected = selected.stream()
                    .anyMatch(user -> user.email().equalsIgnoreCase(match.email()));
            if (!alreadySelected) {
                selected.add(match);
            }
        }
        if (selected.isEmpty()) {
            throw new IllegalStateException("No live drivers selected");
        }
        return selected;
    }
}
