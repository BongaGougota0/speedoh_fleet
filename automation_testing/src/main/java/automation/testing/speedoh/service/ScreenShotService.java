package automation.testing.speedoh.service;


import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.ScreenshotType;
import lombok.extern.slf4j.Slf4j;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;
import static org.apache.commons.lang3.StringUtils.firstNonBlank;

/**
 * Reusable screenshot capture for Playwright-driven automation.
 *
 * <p>Every capture is written to a file outside the Spring Boot project (see
 * {@link ScreenShotService#screenshotDirectory()}), so screenshots never end up in the
 * packaged jar, in {@code src/main/resources} or in version control. The destination is
 * resolved through {@link Path}, which is why the exact same call works on a Windows
 * host ({@code C:\Users\...\auto_schedule\screenshots}) and on this Linux host
 * ({@code /home/.../auto_schedule/screenshots}).
 *
 * <p>By default a capture covers only what is visible in the viewport right now — the
 * section the automation is actually looking at. The whole scrollable document, footer
 * and all, is a deliberate opt-in via {@link #captureFullPage(Page, String)} or by
 * setting {@code screenshot.full.page=true}.
 *
 * <p>Usage from any Quartz job or Playwright flow:
 * <pre>{@code
 * try (PlaywrightSession session = PlaywrightSession.start()) {
 *     Page page = session.page();
 *     page.navigate(AutomationConfig.baseUrl());
 *     ScreenshotService.capture(page, "udemy-home");               // visible section
 *     ScreenshotService.capture(page, "udemy-fold", false);        // visible section
 *     ScreenshotService.captureElement(page, "#header", "header");  // one element
 * }
 * }</pre>
 *
 * <p>The class is stateless apart from a sequence counter, so it is safe to call from
 * several jobs running concurrently in the same JVM.
 */
@Slf4j
public final class ScreenShotService {

    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final AtomicLong SEQUENCE = new AtomicLong();
    private static final String FALLBACK_LABEL = "screenshot";
    private static final boolean FULL_PAGE = false;
    private static final boolean SCREENSHOT_DATEFOLDERS = true;
    private static final int MAX_LABEL_LENGTH = 80;
    private static final int SCREENSHOT_QUALITY = 80;
    private static final String SCREENSHOT_FORMAT = "png";

    private ScreenShotService() {
    }

    /**
     * Captures the currently visible part of the page — the section in the viewport, not
     * the whole document. Anything below the fold (a footer, a delayed section) is
     * excluded, matching what the automation can actually see without scrolling.
     *
     * @param page  live Playwright page, must already be navigated
     * @param label short human-readable name, e.g. the job or step name
     * @return absolute path of the written image file
     */
    public static Path capture(Page page, String label) {
        return capture(page, label, FULL_PAGE);
    }

    /**
     * Captures the currently visible section of the page, or the entire scrollable
     * document when explicitly requested.
     *
     * @param fullPage {@code false} (the usual choice) grabs only the viewport;
     *                 {@code true} scrolls and stitches the whole document
     * @return absolute path of the written image file
     */
    public static Path capture(Page page, String label, boolean fullPage) {
        if (page == null) {
            throw new IllegalArgumentException("page must not be null");
        }
        Path target = nextTarget(label);
        page.screenshot(applyFormat(new Page.ScreenshotOptions().setPath(target).setFullPage(fullPage)));
        log.info("Screenshot saved to {} ({})", target, fullPage ? "full page" : "visible section");
        return target;
    }

    /**
     * Captures the entire scrollable document, footer included, regardless of the current
     * scroll position. Use when a complete archival record matters more than matching
     * what is on screen.
     *
     * @return absolute path of the written image file
     */
    public static Path captureFullPage(Page page, String label) {
        return capture(page, label, true);
    }

    /**
     * Captures only the section currently in the viewport, regardless of the
     * {@code screenshot.full.page} setting. This is the explicit form of the default
     * {@link #capture(Page, String)} behaviour.
     *
     * @return absolute path of the written image file
     */
    public static Path captureVisible(Page page, String label) {
        return capture(page, label, false);
    }

    /**
     * Captures a single element of the page, useful when a full page is mostly noise.
     *
     * @param selector CSS or Playwright selector resolved against the page
     * @return absolute path of the written image file
     */
    public static Path captureElement(Page page, String selector, String label) {
        if (page == null) {
            throw new IllegalArgumentException("page must not be null");
        }
        Path target = nextTarget(label);
        Locator locator = page.locator(selector);
        locator.waitFor();
        locator.screenshot(applyFormat(new Locator.ScreenshotOptions().setPath(target)));
        log.info("Element screenshot saved to {}", target);
        return target;
    }

    /**
     * Captures without touching the filesystem, for callers that forward the bytes
     * elsewhere (object storage, an attachment, a report).
     *
     * @param fullPage {@code false} for the visible section only, {@code true} for the
     *                 whole document
     * @return raw image bytes in the configured format
     */
    public static byte[] captureBytes(Page page, boolean fullPage) {
        if (page == null) {
            throw new IllegalArgumentException("page must not be null");
        }
        return page.screenshot(applyFormat(new Page.ScreenshotOptions().setFullPage(fullPage)));
    }

    /** Concrete directory this service writes into, after date-folder config is applied. */
    public static Path currentDirectory() {
        return directoryFor(LocalDateTime.now());
    }

    /**
     * Resolves and creates the directory a capture taken at {@code moment} belongs in.
     * Kept separate from the capture itself so the filesystem behaviour can be tested
     * without launching a browser.
     */
    static Path directoryFor(LocalDateTime moment) {
        Path base = screenshotDirectory();
        Path directory = SCREENSHOT_DATEFOLDERS
                ? base.resolve(moment.format(DAY))
                : base;
        try {
            Files.createDirectories(directory);
        } catch (IOException exception) {
            throw new UncheckedIOException(
                    "Unable to create screenshot directory " + directory, exception);
        }
        return directory;
    }

    private static Page.ScreenshotOptions applyFormat(Page.ScreenshotOptions options) {
        if (isJpeg()) {
            return options.setType(ScreenshotType.JPEG)
                    .setQuality(SCREENSHOT_QUALITY);
        }
        return options.setType(ScreenshotType.PNG);
    }

    private static Locator.ScreenshotOptions applyFormat(Locator.ScreenshotOptions options) {
        if (isJpeg()) {
            return options.setType(ScreenshotType.JPEG)
                    .setQuality(SCREENSHOT_QUALITY);
        }
        return options.setType(ScreenshotType.PNG);
    }

    private static boolean isJpeg() {
        String format = SCREENSHOT_FORMAT;
        return format != null && format.toLowerCase(Locale.ROOT).startsWith("j");
    }

    private static Path nextTarget(String label) {
        LocalDateTime now = LocalDateTime.now();
        Path directory = directoryFor(now);
        String fileName = "%s-%s-%d.%s".formatted(
                sanitize(label),
                now.format(TIMESTAMP),
                SEQUENCE.incrementAndGet(),
                isJpeg() ? "jpg" : "png");
        return directory.resolve(fileName);
    }

    /**
     * Keeps the label usable as a file name on both platforms: strips separators and
     * characters Windows forbids ({@code \ / : * ? " < > |}), so a label can never
     * escape the screenshot directory or produce an unopenable file.
     */
    static String sanitize(String label) {
        if (label == null) {
            return FALLBACK_LABEL;
        }
        String cleaned = label.trim()
                .replaceAll("[^A-Za-z0-9._-]+", "_")
                .replaceAll("_{2,}", "_")
                .replaceAll("^[._-]+", "")
                .replaceAll("[._-]+$", "");
        if (cleaned.isEmpty()) {
            return FALLBACK_LABEL;
        }
        return cleaned.length() > MAX_LABEL_LENGTH ? cleaned.substring(0, MAX_LABEL_LENGTH) : cleaned;
    }

    public static Path screenshotDirectory() {
        String configured = firstNonBlank(
                System.getProperty("screenshot.dir"),
                System.getenv("SCREENSHOT_DIR"),
                "");
        if (configured != null) {
            return Path.of(configured.trim()).toAbsolutePath().normalize();
        }
        return Path.of(System.getProperty("user.home"))
                .resolve("")
                .resolve("screenshots")
                .toAbsolutePath()
                .normalize();
    }
}


