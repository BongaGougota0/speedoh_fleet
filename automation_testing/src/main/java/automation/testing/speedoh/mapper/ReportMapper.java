package automation.testing.speedoh.mapper;

import automation.testing.speedoh.dto.ImageReport;
import automation.testing.speedoh.dto.ReportResponse;
import automation.testing.speedoh.dto.ReportScreenshotResponse;
import automation.testing.speedoh.models.Report;

import java.util.Objects;

public final class ReportMapper {

    private static final String IMAGE_URL_TEMPLATE = "/api/automation/reports/%s/images/%d";

    private ReportMapper() {
    }

    public static ReportResponse toResponse(Report report) {
        var screenshots = report.getScreenshots();
        var screenshotCount = Objects.isNull(screenshots) ? 0 : screenshots.size();
        return new ReportResponse(
                report.getId(),
                report.getName(),
                report.getDescription(),
                report.getStatus(),
                report.getCreated(),
                report.getCompleted(),
                screenshotCount
        );
    }

    public static ReportScreenshotResponse toScreenshotResponse(String reportId,
                                                                 int index,
                                                                 ImageReport screenshot) {
        return new ReportScreenshotResponse(
                index,
                screenshot.message(),
                IMAGE_URL_TEMPLATE.formatted(reportId, index)
        );
    }
}
