package automation.testing.speedoh.pages;

import automation.testing.speedoh.selectors.Selectors;
import com.microsoft.playwright.Page;

public final class DriverPortalPage extends BasePage {

    public DriverPortalPage(Page page) {
        super(page);
    }

    public void waitShell(long timeoutMillis) {
        waitVisible(Selectors.Portal.SHELL, timeoutMillis);
    }

    public void openChat(long timeoutMillis) {
        waitVisible(Selectors.Portal.CHAT_LINK, timeoutMillis);
        click(Selectors.Portal.CHAT_LINK);
        waitForUrl("**/driver/chat*", timeoutMillis);
    }
}
