package automation.testing.speedoh.pages;

import automation.testing.speedoh.selectors.Selectors;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.WaitForSelectorState;

public final class ChatPage extends BasePage {

    public ChatPage(Page page) {
        super(page);
    }

    public void waitConnected(long timeoutMillis) {
        waitVisible(Selectors.Chat.CONNECTED, timeoutMillis);
    }

    public void waitThreadTitle(String orderCode, String counterpartName, long timeoutMillis) {
        var title = filtered(Selectors.Chat.THREAD_TITLE, orderCode, counterpartName).first();
        title.waitFor(new Locator.WaitForOptions()
                .setState(WaitForSelectorState.VISIBLE)
                .setTimeout(timeoutMillis));
    }

    public void waitCounterpartOnline(long timeoutMillis) {
        waitVisible(Selectors.Chat.ONLINE_DOT, timeoutMillis);
    }

    public void selectConversation(String orderCode, String counterpartName, long timeoutMillis) {
        if (isVisible(Selectors.Chat.CONNECTED)) {
            waitConnected(timeoutMillis);
            return;
        }
        var item = filtered(Selectors.Chat.CONVERSATION_ITEMS, orderCode, counterpartName).first();
        item.waitFor(new Locator.WaitForOptions()
                .setState(WaitForSelectorState.VISIBLE)
                .setTimeout(timeoutMillis));
        item.click();
        waitConnected(timeoutMillis);
    }

    public void sendMessage(String text, long timeoutMillis) {
        waitConnected(timeoutMillis);
        waitVisible(Selectors.Chat.MESSAGE_INPUT, timeoutMillis);
        fill(Selectors.Chat.MESSAGE_INPUT, text);
        waitVisible(Selectors.Chat.SEND_BUTTON, timeoutMillis);
        click(Selectors.Chat.SEND_BUTTON);
    }

    public void waitForMessage(String text, long timeoutMillis) {
        var message = page.locator(Selectors.Chat.MESSAGES)
                .filter(new Locator.FilterOptions().setHasText(text))
                .first();
        message.waitFor(new Locator.WaitForOptions()
                .setState(WaitForSelectorState.VISIBLE)
                .setTimeout(timeoutMillis));
    }
}
