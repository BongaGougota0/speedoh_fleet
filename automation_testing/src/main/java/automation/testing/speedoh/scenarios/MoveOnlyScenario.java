package automation.testing.speedoh.scenarios;

public final class MoveOnlyScenario implements Scenario {

    @Override
    public void run(ScenarioContext ctx) {
        ctx.step("move along route",
                () -> ctx.moveFor(ctx.cfg().asLong("scenario.moveMillis")));
    }
}
