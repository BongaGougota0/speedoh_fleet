package automation.testing.speedoh.pages;

import automation.testing.speedoh.selectors.Selectors;
import com.microsoft.playwright.Page;

public final class HomePage extends BasePage {

    public HomePage(Page page) {
        super(page);
    }

    public void waitReady() {
        waitVisible(Selectors.Portal.SHELL);
    }
}
