package automation.testing.speedoh.controller;

import automation.testing.speedoh.dto.PageResponse;
import automation.testing.speedoh.dto.ReportResponse;
import automation.testing.speedoh.dto.ReportScreenshotResponse;
import automation.testing.speedoh.service.ReportService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/automation/reports")
public class ReportController {

    private final ReportService reportService;

    public ReportController(ReportService reportService) {
        this.reportService = reportService;
    }

    @GetMapping
    public PageResponse<ReportResponse> list(
            @RequestParam(name = "page", defaultValue = "0") @Min(0) int page,
            @RequestParam(name = "size", defaultValue = "20") @Min(1) @Max(100) int size) {
        return reportService.list(page, size);
    }

    @GetMapping("/{id}")
    public ReportResponse get(@PathVariable("id") String id) {
        return reportService.get(id);
    }

    @GetMapping("/{id}/screenshots")
    public PageResponse<ReportScreenshotResponse> screenshots(
            @PathVariable("id") String id,
            @RequestParam(name = "page", defaultValue = "0") @Min(0) int page,
            @RequestParam(name = "size", defaultValue = "10") @Min(1) @Max(50) int size) {
        return reportService.listScreenshots(id, page, size);
    }

    @GetMapping("/{id}/images/{index}")
    public ResponseEntity<byte[]> image(@PathVariable("id") String id,
                                        @PathVariable("index") int index) {
        var image = reportService.getImage(id, index);
        return ResponseEntity.ok()
                .contentType(image.contentType())
                .contentLength(image.content().length)
                .body(image.content());
    }
}
