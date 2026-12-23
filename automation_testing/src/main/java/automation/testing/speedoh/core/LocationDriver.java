package automation.testing.speedoh.core;

import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.Geolocation;

import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

public final class LocationDriver {

    private final Page page;
    private final BrowserContext context;
    private final RouteSimulator route;
    private final double startDistance;
    private final double stepMeters;
    private final long tickMillis;
    private long tickIndex;

    public LocationDriver(Page page,
                          BrowserContext context,
                          RouteSimulator route,
                          double startDistance,
                          double stepMeters,
                          long tickMillis) {
        this.page = page;
        this.context = context;
        this.route = route;
        this.startDistance = startDistance;
        this.stepMeters = stepMeters;
        this.tickMillis = tickMillis;
    }

    public void tick() {
        var point = route.at(startDistance + tickIndex * stepMeters);
        context.setGeolocation(new Geolocation(point[0], point[1]));
        tickIndex++;
    }

    public void pause(long millis) {
        if (millis <= 0) {
            return;
        }
        page.waitForTimeout(millis);
    }

    public void moveWhile(BooleanSupplier keepMoving, long maxMillis) {
        var deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(Math.max(0L, maxMillis));
        var interval = Math.max(1L, tickMillis);
        while (keepMoving.getAsBoolean() && System.nanoTime() < deadline) {
            tick();
            var remainingMillis = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
            if (remainingMillis <= 0) {
                break;
            }
            page.waitForTimeout(Math.min(interval, remainingMillis));
        }
    }

    public void moveFor(long millis) {
        moveWhile(() -> true, millis);
    }
}
