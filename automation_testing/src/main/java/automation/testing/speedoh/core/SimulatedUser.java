package automation.testing.speedoh.core;

import automation.testing.speedoh.config.PlaywrightSession;
import automation.testing.speedoh.pages.AdminPage;
import automation.testing.speedoh.pages.DriverPortalPage;
import automation.testing.speedoh.pages.LoginPage;
import automation.testing.speedoh.scenarios.Scenario;
import automation.testing.speedoh.scenarios.ScenarioContext;
import com.microsoft.playwright.Page;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Objects;
import java.util.concurrent.Callable;

public final class SimulatedUser implements Callable<Void> {

    private static final Logger log = LoggerFactory.getLogger(SimulatedUser.class);

    private final TestUser user;
    private final Scenario scenario;
    private final double startDistance;
    private final RunContext runContext;

    public SimulatedUser(TestUser user,
                         Scenario scenario,
                         double startDistance,
                         RunContext runContext) {
        this.user = user;
        this.scenario = scenario;
        this.startDistance = startDistance;
        this.runContext = runContext;
    }

    public TestUser user() {
        return user;
    }

    @Override
    public Void call() throws Exception {
        var cfg = runContext.cfg();
        var isDriver = "driver".equalsIgnoreCase(user.role());
        var baseUrl = isDriver ? cfg.portalBaseUrl() : cfg.adminBaseUrl();
        double[] initialGeo = isDriver ? runContext.route().at(startDistance) : null;
        PlaywrightSession session = null;
        ScenarioContext ctx = null;
        try {
            session = PlaywrightSession.start(cfg, baseUrl, initialGeo);
            runContext.registerSession(session);
            var page = session.page();
            var location = new LocationDriver(
                    page,
                    session.context(),
                    runContext.route(),
                    startDistance,
                    cfg.stepMeters(),
                    cfg.tickMillis());
            ctx = new ScenarioContext(user, page, location, cfg, runContext);
            var login = new LoginPage(page);
            login.open(cfg.loginPath());
            login.login(user.email(), user.password());
            var timeout = cfg.defaultTimeoutMillis();
            if (isDriver) {
                page.waitForURL("**/driver/deliveries*", new Page.WaitForURLOptions().setTimeout(timeout));
                new DriverPortalPage(page).waitShell(timeout);
            } else {
                page.waitForURL("**/orders*", new Page.WaitForURLOptions().setTimeout(timeout));
                new AdminPage(page).waitShell(timeout);
            }
            scenario.run(ctx);
            return null;
        } catch (Exception ex) {
            if (Objects.nonNull(ctx)) {
                ctx.captureFailure("startup-or-scenario");
            }
            log.error("Simulated user {} failed: {}", user.email(), ex.getMessage(), ex);
            throw ex;
        } finally {
            if (Objects.nonNull(session)) {
                session.close();
                runContext.unregisterSession(session);
            }
        }
    }
}
