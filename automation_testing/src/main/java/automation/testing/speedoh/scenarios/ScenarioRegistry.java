package automation.testing.speedoh.scenarios;

import automation.testing.speedoh.config.SimulationConfig;
import automation.testing.speedoh.core.TestUser;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

public final class ScenarioRegistry {

    private static final Map<String, Supplier<Scenario>> REGISTRY = new LinkedHashMap<>();

    static {
        // ---- Register every scenario here: one line each ----
        register("MoveOnly", MoveOnlyScenario::new);
        register("AdminCloseModal", AdminCloseModalScenario::new);
        // register("SearchUser", SearchUserScenario::new);
    }

    private ScenarioRegistry() {}

    public static void register(String name, Supplier<Scenario> factory) {
        REGISTRY.put(name, factory);
    }

    public static Scenario create(String name) {
        Supplier<Scenario> factory = REGISTRY.get(name);
        if (factory == null) {
            throw new IllegalArgumentException("Unknown scenario '" + name + "'. Known: " + REGISTRY.keySet());
        }
        return factory.get();
    }

    /**
     * Assigns a scenario to every user using the mix for that user's role.
     * Users of the same role are assigned in order, and the mix repeats.
     */
    public static Map<TestUser, String> assign(List<TestUser> users, SimulationConfig cfg) {
        Map<String, List<String>> expandedByRole = new HashMap<>();
        Map<String, Integer> cursorByRole = new HashMap<>();
        Map<TestUser, String> plan = new LinkedHashMap<>();

        for (TestUser user : users) {
            List<String> names = expandedByRole.computeIfAbsent(user.role(),
                    role -> expand(mixFor(cfg, role)));
            int index = cursorByRole.merge(user.role(), 1, Integer::sum) - 1;
            plan.put(user, names.get(index % names.size()));
        }
        return plan;
    }

    private static String mixFor(SimulationConfig cfg, String role) {
        String mix = cfg.str("scenario.mix." + role);
        if (mix == null) throw new IllegalStateException("Missing config key scenario.mix." + role);
        return mix;
    }

    /** "MoveOnly:3,AdminCloseModal:1" becomes [MoveOnly, MoveOnly, MoveOnly, AdminCloseModal]. */
    private static List<String> expand(String mix) {
        List<String> names = new ArrayList<>();
        for (String part : mix.split(",")) {
            String[] kv = part.trim().split(":");
            int weight = kv.length > 1 ? Integer.parseInt(kv[1].trim()) : 1;
            for (int i = 0; i < weight; i++) names.add(kv[0].trim());
        }
        if (names.isEmpty()) throw new IllegalStateException("Empty scenario mix: " + mix);
        return names;
    }
}
