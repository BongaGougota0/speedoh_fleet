package automation.testing.speedoh.controller;

import automation.testing.speedoh.dto.CreateSimulationJobRequest;
import automation.testing.speedoh.dto.PageResponse;
import automation.testing.speedoh.dto.ReportResponse;
import automation.testing.speedoh.dto.SimulationJobResponse;
import automation.testing.speedoh.service.SimulationJobService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@RestController
@RequestMapping("/api/automation/jobs")
public class SimulationJobController {

    private final SimulationJobService service;

    public SimulationJobController(SimulationJobService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<SimulationJobResponse> create(@Valid @RequestBody CreateSimulationJobRequest request) {
        var created = service.create(request);
        return ResponseEntity.created(URI.create("/api/automation/jobs/" + created.id())).body(created);
    }

    @GetMapping
    public PageResponse<SimulationJobResponse> list(
            @RequestParam(name = "page", defaultValue = "0") @Min(0) int page,
            @RequestParam(name = "size", defaultValue = "20") @Min(1) @Max(100) int size) {
        return service.list(page, size);
    }

    @GetMapping("/{id}")
    public SimulationJobResponse get(@PathVariable("id") Long id) {
        return service.get(id);
    }

    @GetMapping("/{id}/reports")
    public PageResponse<ReportResponse> listReports(
            @PathVariable("id") Long id,
            @RequestParam(name = "page", defaultValue = "0") @Min(0) int page,
            @RequestParam(name = "size", defaultValue = "20") @Min(1) @Max(100) int size) {
        return service.listReports(id, page, size);
    }
}
