package automation.testing.speedoh.pages;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.WaitForSelectorState;

import java.util.Objects;
import java.util.regex.Pattern;

public abstract class BasePage {

    protected final Page page;

    protected BasePage(Page page) {
        this.page = page;
    }

    protected Locator loc(String selector) {
        return page.locator(selector);
    }

    protected Locator filtered(String selector, String... texts) {
        var locator = page.locator(selector);
        for (var text : texts) {
            locator = locator.filter(new Locator.FilterOptions().setHasText(text));
        }
        return locator;
    }

    protected void navigate(String path) {
        page.navigate(path);
    }

    protected void click(String selector) {
        loc(selector).click();
    }

    protected void click(Locator locator) {
        locator.click();
    }

    protected void fill(String selector, String text) {
        loc(selector).fill(text);
    }

    protected String text(String selector) {
        var value = loc(selector).textContent();
        return Objects.isNull(value) ? "" : value;
    }

    protected boolean isVisible(String selector) {
        return loc(selector).isVisible();
    }

    protected void waitVisible(String selector) {
        loc(selector).waitFor(new Locator.WaitForOptions()
                .setState(WaitForSelectorState.VISIBLE));
    }

    protected void waitVisible(String selector, long timeoutMillis) {
        waitVisible(loc(selector), timeoutMillis);
    }

    protected void waitVisible(Locator locator, long timeoutMillis) {
        locator.waitFor(new Locator.WaitForOptions()
                .setState(WaitForSelectorState.VISIBLE)
                .setTimeout(timeoutMillis));
    }

    protected void waitHidden(String selector) {
        loc(selector).waitFor(new Locator.WaitForOptions()
                .setState(WaitForSelectorState.HIDDEN));
    }

    protected void waitHidden(String selector, long timeoutMillis) {
        loc(selector).waitFor(new Locator.WaitForOptions()
                .setState(WaitForSelectorState.HIDDEN)
                .setTimeout(timeoutMillis));
    }

    protected void waitForUrl(String urlPattern, long timeoutMillis) {
        page.waitForURL(urlPattern, new Page.WaitForURLOptions().setTimeout(timeoutMillis));
    }

    protected void waitForUrl(Pattern urlPattern, long timeoutMillis) {
        page.waitForURL(urlPattern, new Page.WaitForURLOptions().setTimeout(timeoutMillis));
    }
}
