package automation.testing.speedoh.pages;

import automation.testing.speedoh.selectors.Selectors;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.WaitForSelectorState;

import java.util.regex.Pattern;

public final class AdminPage extends BasePage {

    private static final Pattern CHAT_URL = Pattern.compile(".*/chat\\?room=.*");

    public AdminPage(Page page) {
        super(page);
    }

    public void open(String path) {
        navigate(path);
    }

    public void waitShell(long timeoutMillis) {
        waitVisible(Selectors.Admin.SHELL, timeoutMillis);
    }

    public void openChatForOrder(String orderCode, long timeoutMillis) {
        waitVisible(Selectors.Admin.SEARCH, timeoutMillis);
        fill(Selectors.Admin.SEARCH, orderCode);
        var row = page.locator(Selectors.Admin.ORDER_ROWS)
                .filter(new Locator.FilterOptions().setHasText(orderCode))
                .first();
        row.waitFor(new Locator.WaitForOptions()
                .setState(WaitForSelectorState.VISIBLE)
                .setTimeout(timeoutMillis));
        var chatAction = row.locator(Selectors.Admin.CHAT_ACTION);
        chatAction.waitFor(new Locator.WaitForOptions()
                .setState(WaitForSelectorState.VISIBLE)
                .setTimeout(timeoutMillis));
        chatAction.click();
        waitForUrl(CHAT_URL, timeoutMillis);
    }

    public void waitForModal() {
        waitVisible(Selectors.Admin.MODAL);
    }

    public void closeModal() {
        click(Selectors.Admin.CLOSE_BUTTON);
    }

    public void waitModalClosed() {
        waitHidden(Selectors.Admin.MODAL);
    }
}
