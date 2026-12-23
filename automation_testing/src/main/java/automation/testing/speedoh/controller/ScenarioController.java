package automation.testing.speedoh.controller;

import automation.testing.speedoh.service.ScenarioClassResolver;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/automation/scenarios")
public class ScenarioController {

    private final ScenarioClassResolver scenarioClassResolver;

    public ScenarioController(ScenarioClassResolver scenarioClassResolver) {
        this.scenarioClassResolver = scenarioClassResolver;
    }

    @GetMapping
    public List<String> list() {
        return scenarioClassResolver.listAvailable();
    }
}
