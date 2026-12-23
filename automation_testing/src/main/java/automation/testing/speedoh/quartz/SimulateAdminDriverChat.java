package automation.testing.speedoh.quartz;

import automation.testing.speedoh.config.SimulationConfig;
import automation.testing.speedoh.dto.ImageReport;
import automation.testing.speedoh.repository.IAutomationTestingSpeedoh;
import automation.testing.speedoh.service.ReportService;
import automation.testing.speedoh.service.ScreenShotService;
import automation.testing.speedoh.util.SimulationStatus;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.Geolocation;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;

@DisallowConcurrentExecution
public class SimulateAdminDriverChat extends QuartzProcessor {

    private static final Logger log = LoggerFactory.getLogger(SimulateAdminDriverChat.class);
    private static final String ADMIN_EMAIL = "admin@speedoh.co.za";
    private static final String PORTAL_EMAIL = "thabo.mokoena@speedoh.co.za";
    private static final String BROWSER_EXECUTABLE_KEY = "sim.browserExecutable";
    private static final double DRIVER_LATITUDE = -26.2041;
    private static final double DRIVER_LONGITUDE = 28.0473;

    private final IAutomationTestingSpeedoh jobRepository;
    private final ReportService reportService;
    private final SimulationConfig config;

    public SimulateAdminDriverChat(IAutomationTestingSpeedoh jobRepository,
                                   ReportService reportService,
                                   SimulationConfig config) {
        this.jobRepository = jobRepository;
        this.reportService = reportService;
        this.config = config;
    }

    @Override
    public void execute(JobExecutionContext context) throws JobExecutionException {
        var jobName = context.getJobDetail().getKey().getName();
        var jobOptional = jobRepository.findByName(jobName);
        if (jobOptional.isEmpty()) {
            log.info("No job row for {}; skipping", jobName);
            return;
        }
        var job = jobOptional.get();
        if (!SimulationStatus.READY.equals(job.getStatus())) {
            log.info("Job {} is not Ready (status={}); skipping this trigger", jobName, job.getStatus());
            return;
        }
        var claimed = jobRepository.transitionStatus(
                job.getId(),
                SimulationStatus.READY,
                SimulationStatus.IN_PROGRESS
        );
        if (claimed == 0) {
            log.info("Job {} could not be claimed; skipping this trigger", jobName);
            return;
        }
        job.setStatus(SimulationStatus.IN_PROGRESS);
        log.info("Starting scenario {}", job.getName());

        var screenshots = new ArrayList<ImageReport>();
        var report = reportService.start(job.getName(), job.getDescription());
        Exception failure = null;
        try {
            runScenario(screenshots);
            reportService.complete(report.getId(), screenshots);
            job.setStatus(SimulationStatus.COMPLETED);
            log.info("Scenario {} completed", job.getName());
        } catch (Exception ex) {
            failure = ex;
            log.error("Scenario {} failed: {}", job.getName(), ex.getMessage(), ex);
            job.setStatus(SimulationStatus.FAILED);
            reportService.fail(report.getId(), failureMessage(ex), screenshots);
        } finally {
            jobRepository.save(job);
        }
        if (Objects.nonNull(failure)) {
            throw new JobExecutionException(failure);
        }
    }

    private void runScenario(List<ImageReport> screenshots) {
        try (var playwright = createPlaywright();
             var browser = playwright.chromium().launch(browserLaunchOptions())) {
            var adminPage = login(
                    browser,
                    config.adminBaseUrl(),
                    ADMIN_EMAIL,
                    config.usersPassword(),
                    "app-dashboard-shell aside.sidebar"
            );
            var portalPage = login(
                    browser,
                    config.portalBaseUrl(),
                    PORTAL_EMAIL,
                    config.usersPassword(),
                    "app-portal-shell aside.sidebar"
            );

            screenshot(adminPage, "admin-logged-in", screenshots);
            screenshot(portalPage, "portal-logged-in", screenshots);

            log.info("Logged in to admin and portal; add your steps in runScenario()");
            // =========================================================================
            // Scenario script continues below.
            //   adminPage  -> logged-in admin app at http://localhost:4200
            //   portalPage -> logged-in driver/customer portal at http://localhost:4300
            //
            // steps:
            //   adminPage.locator("xpath=//a[normalize-space()='Orders']").click();
            //   portalPage.locator("xpath=//a[normalize-space()='Deliveries']").click();
            //   screenshot(adminPage, "admin-orders", screenshots);
            // =========================================================================
        }
    }

    private Page login(Browser browser,
                       String baseUrl,
                       String email,
                       String password,
                       String shellSelector) {
        // Drivers need browser location permission before the portal shell renders.
        var contextOptions = new Browser.NewContextOptions()
                .setGeolocation(new Geolocation(DRIVER_LATITUDE, DRIVER_LONGITUDE))
                .setPermissions(List.of("geolocation"));
        var context = browser.newContext(contextOptions);
        var page = context.newPage();
        var timeout = config.defaultTimeoutMillis();
        page.setDefaultTimeout(timeout);
        page.setDefaultNavigationTimeout(timeout);
        page.navigate(baseUrl + config.loginPath());
        page.locator("input[type='email']").fill(email);
        page.locator("input[type='password']").fill(password);
        page.locator("button[type='submit']").click();
        page.locator(shellSelector).waitFor();
        log.info("Logged in as {} at {}", email, baseUrl);
        return page;
    }

    private void screenshot(Page page, String name, List<ImageReport> screenshots) {
        var path = ScreenShotService.capture(page, name);
        screenshots.add(new ImageReport(name, path.toString()));
    }

    private Playwright createPlaywright() {
        var browserExecutable = config.str(BROWSER_EXECUTABLE_KEY, "");
        if (browserExecutable.isBlank()) {
            return Playwright.create();
        }
        var env = new HashMap<>(System.getenv());
        env.put("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1");
        return Playwright.create(new Playwright.CreateOptions().setEnv(env));
    }

    private BrowserType.LaunchOptions browserLaunchOptions() {
        var options = new BrowserType.LaunchOptions().setHeadless(config.headless());
        var browserExecutable = config.str(BROWSER_EXECUTABLE_KEY, "");
        if (!browserExecutable.isBlank()) {
            options.setExecutablePath(Path.of(browserExecutable));
        }
        return options;
    }

    private static String failureMessage(Exception failure) {
        var message = failure.getMessage();
        return Objects.isNull(message) || message.isBlank()
                ? failure.getClass().getSimpleName()
                : message;
    }
}
