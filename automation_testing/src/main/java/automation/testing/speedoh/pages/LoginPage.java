package automation.testing.speedoh.pages;

import automation.testing.speedoh.core.TestUser;
import automation.testing.speedoh.selectors.Selectors;
import com.microsoft.playwright.Page;

public final class LoginPage extends BasePage {

    public LoginPage(Page page) {
        super(page);
    }

    public void open(String path) {
        navigate(path);
    }

    public void login(String email, String password) {
        fill(Selectors.Login.EMAIL, email);
        fill(Selectors.Login.PASSWORD, password);
        click(Selectors.Login.SUBMIT);
    }

    public void loginAndWait(TestUser user, String expectedUrl, long timeoutMillis) {
        loginAndWait(user.email(), user.password(), expectedUrl, timeoutMillis);
    }

    public void loginAndWait(String email, String password, String expectedUrl, long timeoutMillis) {
        login(email, password);
        waitForUrl(expectedUrl, timeoutMillis);
    }

    public boolean hasError() {
        return isVisible(Selectors.Login.ERROR);
    }
}
