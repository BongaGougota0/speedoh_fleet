package automation.testing.speedoh.quartz;

import automation.testing.speedoh.core.RunContext;
import automation.testing.speedoh.core.SeedDirectory;
import automation.testing.speedoh.core.SimulatedUser;
import automation.testing.speedoh.core.SimulationRunner;
import automation.testing.speedoh.core.TestUser;
import automation.testing.speedoh.core.TestUserProvider;
import automation.testing.speedoh.exceptions.ScenarioExecutionException;
import automation.testing.speedoh.pages.AdminPage;
import automation.testing.speedoh.pages.ChatPage;
import automation.testing.speedoh.pages.DriverPortalPage;
import automation.testing.speedoh.scenarios.ScenarioContext;
import automation.testing.speedoh.service.SimulationRunService;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

@DisallowConcurrentExecution
public class SimulateDriverAdminChat extends QuartzProcessor {

    private static final int MAX_MESSAGE_LENGTH = 2000;

    private final SimulationRunService runService;
    private final SimulationRunner runner;
    private final TestUserProvider userProvider;

    public SimulateDriverAdminChat(SimulationRunService runService,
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
        var adminDisplayName = SeedDirectory.displayName(admin.email())
                .orElseThrow(() -> new IllegalStateException(
                        "Missing seeded display name for admin " + admin.email()));
        var drivers = selectDrivers(allUsers, cfg.chatDrivers());
        var pairLimit = Math.max(1, Math.min(drivers.size(), Math.max(1, cfg.concurrency() / 2)));
        var pairs = new ArrayList<Pair>();
        for (var driver : drivers.subList(0, pairLimit)) {
            var order = SeedDirectory.firstOrderForDriver(driver.email())
                    .orElseThrow(() -> new IllegalStateException(
                            "No seeded order assigned to driver " + driver.email()));
            var driverDisplayName = SeedDirectory.displayName(driver.email())
                    .orElseThrow(() -> new IllegalStateException(
                            "Missing seeded display name for driver " + driver.email()));
            var adminMessage = cfg.chatAdminMessage() + " [run " + runContext.token()
                    + " / " + order.code() + "]";
            var driverMessage = cfg.chatDriverMessage() + " [run " + runContext.token()
                    + " / " + order.code() + "]";
            if (adminMessage.length() > MAX_MESSAGE_LENGTH || driverMessage.length() > MAX_MESSAGE_LENGTH) {
                throw new IllegalArgumentException(
                        "Configured chat message exceeds " + MAX_MESSAGE_LENGTH + " characters");
            }
            pairs.add(new Pair(driver, driverDisplayName, order, adminMessage, driverMessage));
        }
        var tasks = new ArrayList<SimulatedUser>();
        for (var pair : pairs) {
            var roomReady = new CountDownLatch(1);
            tasks.add(new SimulatedUser(
                    admin,
                    ctx -> runAdminTask(ctx, pair, roomReady),
                    0.0,
                    runContext));
            tasks.add(new SimulatedUser(
                    pair.driver(),
                    ctx -> runDriverTask(ctx, pair, adminDisplayName, roomReady),
                    0.0,
                    runContext));
        }
        runner.runAll(tasks, runContext);
    }

    private void runAdminTask(ScenarioContext ctx, Pair pair, CountDownLatch roomReady) {
        var cfg = ctx.cfg();
        var timeout = cfg.defaultTimeoutMillis();
        var presenceTimeout = cfg.chatPresenceTimeoutMillis();
        var messageTimeout = cfg.chatMessageTimeoutMillis();
        var adminPage = new AdminPage(ctx.page());
        var chat = new ChatPage(ctx.page());

        ctx.step("admin open chat for " + pair.order().code(),
                () -> adminPage.openChatForOrder(pair.order().code(), timeout));
        roomReady.countDown();
        ctx.step("admin chat connected for " + pair.order().code(), () -> {
            chat.waitConnected(timeout);
            chat.waitThreadTitle(pair.order().code(), pair.driverDisplayName(), timeout);
            chat.waitCounterpartOnline(presenceTimeout);
        });
        ctx.screenshot("admin-chat-open-" + pair.order().code(),
                "Admin chat open for " + pair.order().code() + " with " + pair.driverDisplayName());
        ctx.step("admin sends chat message", () -> chat.sendMessage(pair.adminMessage(), messageTimeout));
        ctx.step("admin receives driver message",
                () -> chat.waitForMessage(pair.driverMessage(), messageTimeout));
        ctx.step("admin sees driver online", () -> chat.waitCounterpartOnline(presenceTimeout));
        ctx.screenshot("admin-messages-" + pair.order().code(),
                "Admin sees both chat messages for " + pair.order().code());
    }

    private void runDriverTask(ScenarioContext ctx,
                               Pair pair,
                               String adminDisplayName,
                               CountDownLatch roomReady) {
        var cfg = ctx.cfg();
        var timeout = cfg.defaultTimeoutMillis();
        var presenceTimeout = cfg.chatPresenceTimeoutMillis();
        var messageTimeout = cfg.chatMessageTimeoutMillis();

        ctx.step("driver waits for chat room " + pair.order().code(), () -> {
            boolean roomAvailable;
            try {
                roomAvailable = roomReady.await(presenceTimeout, TimeUnit.MILLISECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new ScenarioExecutionException(
                        "Interrupted while waiting for chat room " + pair.order().code(), ex);
            }
            if (!roomAvailable) {
                if (ctx.runContext().isCancelled()) {
                    throw new ScenarioExecutionException(
                            "Cancelled while waiting for chat room " + pair.order().code());
                }
                throw new ScenarioExecutionException(
                        "Timed out waiting for admin to open chat room for " + pair.order().code());
            }
        });

        var portal = new DriverPortalPage(ctx.page());
        ctx.step("driver opens chat for " + pair.order().code(), () -> portal.openChat(timeout));
        var chat = new ChatPage(ctx.page());
        ctx.step("driver selects chat conversation for " + pair.order().code(),
                () -> chat.selectConversation(pair.order().code(), adminDisplayName, timeout));
        ctx.step("driver chat connected for " + pair.order().code(), () -> {
            chat.waitConnected(timeout);
            chat.waitThreadTitle(pair.order().code(), adminDisplayName, timeout);
            chat.waitCounterpartOnline(presenceTimeout);
        });
        ctx.screenshot("driver-chat-open-" + pair.order().code(),
                "Driver chat open for " + pair.order().code() + " with " + adminDisplayName);
        ctx.step("driver sends chat message", () -> chat.sendMessage(pair.driverMessage(), messageTimeout));
        ctx.step("driver receives admin message",
                () -> chat.waitForMessage(pair.adminMessage(), messageTimeout));
        ctx.step("driver sees admin online", () -> chat.waitCounterpartOnline(presenceTimeout));
        ctx.screenshot("driver-messages-" + pair.order().code(),
                "Driver sees both chat messages for " + pair.order().code());
    }

    private static TestUser requireAdmin(List<TestUser> users) {
        return users.stream()
                .filter(user -> "admin".equalsIgnoreCase(user.role()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "SimulateDriverAdminChat requires an admin user in users.csv"));
    }

    private static List<TestUser> selectDrivers(List<TestUser> allUsers, List<String> configured) {
        var csvDrivers = allUsers.stream()
                .filter(user -> "driver".equalsIgnoreCase(user.role()))
                .toList();
        if (csvDrivers.isEmpty()) {
            throw new IllegalStateException(
                    "SimulateDriverAdminChat requires at least one driver in users.csv");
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
                            "Configured chat driver not found in users.csv: " + email));
            var alreadySelected = selected.stream()
                    .anyMatch(user -> user.email().equalsIgnoreCase(match.email()));
            if (!alreadySelected) {
                selected.add(match);
            }
        }
        if (selected.isEmpty()) {
            throw new IllegalStateException("No chat drivers selected");
        }
        return selected;
    }

    private record Pair(TestUser driver,
                        String driverDisplayName,
                        SeedDirectory.OrderAssignment order,
                        String adminMessage,
                        String driverMessage) {
    }
}
