package automation.testing.speedoh.pages;

import automation.testing.speedoh.selectors.Selectors;
import com.microsoft.playwright.Page;

import java.util.Map;
import java.util.Objects;

public final class LiveTrackingPage extends BasePage {

    private static final String MARKER_MOVEMENT_SCRIPT = """
            (initialStyles) => {
              const markers = Array.from(document.querySelectorAll('.fleet-marker'));
              for (const marker of markers) {
                const title = marker.getAttribute('title');
                if (!initialStyles || !(title in initialStyles)) {
                  continue;
                }
                const currentStyle = marker.getAttribute('style') || '';
                if (currentStyle !== initialStyles[title]) {
                  return title;
                }
              }
              return null;
            }
            """;

    public LiveTrackingPage(Page page) {
        super(page);
    }

    public void openAndWaitConnected(long timeoutMillis) {
        navigate("/live-tracking");
        waitVisible(Selectors.Admin.MAP, timeoutMillis);
        waitVisible(Selectors.Admin.MAP_READY, timeoutMillis);
        waitVisible(Selectors.Admin.LIVE_STATUS_CONNECTED, timeoutMillis);
    }

    public void waitForMarker(String driverName, long timeoutMillis) {
        waitVisible(Selectors.Admin.fleetMarker(driverName), timeoutMillis);
    }

    public String markerStyle(String driverName) {
        var value = page.locator(Selectors.Admin.fleetMarker(driverName)).getAttribute("style");
        return Objects.isNull(value) ? "" : value;
    }

    public String waitForMarkerMovement(Map<String, String> initialStyles, long timeoutMillis) {
        var handle = page.waitForFunction(
                MARKER_MOVEMENT_SCRIPT,
                initialStyles,
                new Page.WaitForFunctionOptions()
                        .setTimeout(timeoutMillis)
                        .setPollingInterval(500));
        try {
            var value = handle.jsonValue();
            if (Objects.isNull(value)) {
                throw new IllegalStateException("Marker movement was not observed");
            }
            return String.valueOf(value);
        } finally {
            handle.dispose();
        }
    }
}
