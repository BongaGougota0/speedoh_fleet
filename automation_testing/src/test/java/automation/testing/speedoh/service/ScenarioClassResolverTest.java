package automation.testing.speedoh.service;

import automation.testing.speedoh.exceptions.InvalidSimulationJobException;
import automation.testing.speedoh.quartz.SimulateAdminDriverChat;
import automation.testing.speedoh.quartz.SimulateDriverAdminChat;
import automation.testing.speedoh.quartz.SimulateLiveDriverMonitoring;
import automation.testing.speedoh.quartz.SimulateOrderPlacement;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ScenarioClassResolverTest {

    private final ScenarioClassResolver resolver = new ScenarioClassResolver();

    @Test
    void resolvesConcreteScenarioClasses() {
        assertEquals(SimulateDriverAdminChat.class, resolver.resolve("SimulateDriverAdminChat"));
        assertEquals(SimulateLiveDriverMonitoring.class, resolver.resolve("SimulateLiveDriverMonitoring"));
        assertEquals(SimulateAdminDriverChat.class, resolver.resolve("SimulateAdminDriverChat"));
        assertEquals(SimulateOrderPlacement.class, resolver.resolve("SimulateOrderPlacement"));
    }

    @Test
    void rejectsBaseClassUnknownAndMalformedNames() {
        var invalidNames = List.of(
                "QuartzProcessor",
                "DoesNotExist",
                "automation.testing.speedoh.quartz.SimulateDriverAdminChat",
                "SimulateDriverAdminChat$Inner",
                "simulateDriverAdminChat",
                "SimulateDriverAdminChat ",
                "",
                "   "
        );
        for (var name : invalidNames) {
            assertThrows(InvalidSimulationJobException.class,
                    () -> resolver.resolve(name), "Expected rejection for: " + name);
        }
        assertThrows(InvalidSimulationJobException.class, () -> resolver.resolve(null));
    }

    @Test
    void rejectsAbstractScenarioClass() {
        assertThrows(InvalidSimulationJobException.class, () -> resolver.resolve("AbstractScenarioStub"));
    }

    @Test
    void rejectsNonProcessorClass() {
        assertThrows(InvalidSimulationJobException.class, () -> resolver.resolve("NotAProcessorStub"));
    }

    @Test
    void rejectsNonPublicScenarioClass() {
        assertThrows(InvalidSimulationJobException.class, () -> resolver.resolve("NonPublicProcessorStub"));
    }
}
