package automation.testing.speedoh.config;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.Geolocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

public final class PlaywrightSession implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(PlaywrightSession.class);

    private final Playwright playwright;
    private final Browser browser;
    private final BrowserContext context;
    private final Page page;
    private final AtomicBoolean closed = new AtomicBoolean(false);

    private PlaywrightSession(Playwright playwright,
                              Browser browser,
                              BrowserContext context,
                              Page page) {
        this.playwright = playwright;
        this.browser = browser;
        this.context = context;
        this.page = page;
    }

    public static PlaywrightSession start(SimulationConfig cfg, String baseUrl) {
        return start(cfg, baseUrl, null);
    }

    public static PlaywrightSession start(SimulationConfig cfg, String baseUrl, double[] geolocation) {
        Playwright playwright = null;
        Browser browser = null;
        BrowserContext context = null;
        try {
            playwright = createPlaywright(cfg);
            browser = playwright.chromium().launch(launchOptions(cfg));
            var options = new Browser.NewContextOptions().setBaseURL(baseUrl);
            if (Objects.nonNull(geolocation)) {
                options.setGeolocation(new Geolocation(geolocation[0], geolocation[1]))
                        .setPermissions(List.of("geolocation"));
            }
            context = browser.newContext(options);
            var page = context.newPage();
            var timeout = cfg.defaultTimeoutMillis();
            page.setDefaultTimeout(timeout);
            page.setDefaultNavigationTimeout(timeout);
            return new PlaywrightSession(playwright, browser, context, page);
        } catch (RuntimeException ex) {
            closeQuietly(context, browser, playwright);
            throw ex;
        }
    }

    public Page page() {
        return page;
    }

    public BrowserContext context() {
        return context;
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        closeQuietly(context, browser, playwright);
    }

    private static Playwright createPlaywright(SimulationConfig cfg) {
        var browserExecutable = cfg.str("sim.browserExecutable", "");
        if (browserExecutable.isBlank()) {
            return Playwright.create();
        }
        var env = new HashMap<>(System.getenv());
        env.put("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1");
        return Playwright.create(new Playwright.CreateOptions().setEnv(env));
    }

    private static BrowserType.LaunchOptions launchOptions(SimulationConfig cfg) {
        var options = new BrowserType.LaunchOptions().setHeadless(cfg.headless());
        var browserExecutable = cfg.str("sim.browserExecutable", "");
        if (!browserExecutable.isBlank()) {
            options.setExecutablePath(Path.of(browserExecutable));
        }
        return options;
    }

    private static void closeQuietly(BrowserContext context, Browser browser, Playwright playwright) {
        if (Objects.nonNull(context)) {
            try {
                context.close();
            } catch (RuntimeException ex) {
                log.warn("Failed to close Playwright browser context", ex);
            }
        }
        if (Objects.nonNull(browser)) {
            try {
                browser.close();
            } catch (RuntimeException ex) {
                log.warn("Failed to close Playwright browser", ex);
            }
        }
        if (Objects.nonNull(playwright)) {
            try {
                playwright.close();
            } catch (RuntimeException ex) {
                log.warn("Failed to close Playwright", ex);
            }
        }
    }
}
