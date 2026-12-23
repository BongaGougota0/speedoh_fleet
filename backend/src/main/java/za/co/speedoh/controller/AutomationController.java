package za.co.speedoh.controller;

import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import za.co.speedoh.dto.AutomationJobPageRequest;
import za.co.speedoh.dto.AutomationJobResponse;
import za.co.speedoh.dto.AutomationPageResponse;
import za.co.speedoh.dto.AutomationReportPageRequest;
import za.co.speedoh.dto.AutomationReportResponse;
import za.co.speedoh.dto.AutomationScreenshotPageRequest;
import za.co.speedoh.dto.AutomationScreenshotResponse;
import za.co.speedoh.dto.CreateAutomationJobRequest;
import za.co.speedoh.service.AutomationService;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/automation")
public class AutomationController {

    private final AutomationService automationService;

    public AutomationController(AutomationService automationService) {
        this.automationService = automationService;
    }

    @GetMapping("/scenarios")
    public List<String> getScenarios() {
        return automationService.getScenarios();
    }

    @GetMapping("/jobs")
    public AutomationPageResponse<AutomationJobResponse> getJobs(@Valid AutomationJobPageRequest request) {
        return automationService.getJobs(request);
    }

    @GetMapping("/jobs/{id}")
    public AutomationJobResponse getJob(@PathVariable Long id) {
        return automationService.getJob(id);
    }

    @GetMapping("/jobs/{id}/reports")
    public AutomationPageResponse<AutomationReportResponse> getJobReports(
            @PathVariable Long id,
            @Valid AutomationJobPageRequest request) {
        return automationService.getJobReports(id, request);
    }

    @PostMapping("/jobs")
    public ResponseEntity<AutomationJobResponse> createJob(@RequestBody CreateAutomationJobRequest request) {
        var response = automationService.createJob(request);
        var location = URI.create("/api/automation/jobs/" + response.id());
        return ResponseEntity.created(location)
                .body(response);
    }

    @GetMapping("/reports")
    public AutomationPageResponse<AutomationReportResponse> getReports(
            @Valid AutomationReportPageRequest request) {
        return automationService.getReports(request);
    }

    @GetMapping("/reports/{id}")
    public AutomationReportResponse getReport(@PathVariable String id) {
        return automationService.getReport(id);
    }

    @GetMapping("/reports/{id}/screenshots")
    public AutomationPageResponse<AutomationScreenshotResponse> getScreenshots(
            @PathVariable String id,
            @Valid AutomationScreenshotPageRequest request) {
        return automationService.getScreenshots(id, request);
    }

    @GetMapping("/reports/{id}/images/{index}")
    public ResponseEntity<byte[]> getImage(@PathVariable String id, @PathVariable int index) {
        var image = automationService.getImage(id, index);
        return ResponseEntity.ok()
                .contentType(image.contentType())
                .contentLength(image.bytes().length)
                .body(image.bytes());
    }
}
