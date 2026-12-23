package automation.testing.speedoh.scenarios;

import automation.testing.speedoh.pages.AdminPage;

public final class AdminCloseModalScenario implements Scenario {

    @Override
    public void run(ScenarioContext ctx) {
        var admin = new AdminPage(ctx.page());
        ctx.step("open admin orders", () -> admin.open("/orders"));
        ctx.step("wait for modal", admin::waitForModal);
        ctx.step("close modal", admin::closeModal);
        ctx.step("modal is closed", admin::waitModalClosed);
    }
}
