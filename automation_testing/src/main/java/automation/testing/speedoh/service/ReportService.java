package automation.testing.speedoh.service;

import automation.testing.speedoh.dto.ImageReport;
import automation.testing.speedoh.dto.PageResponse;
import automation.testing.speedoh.dto.ReportResponse;
import automation.testing.speedoh.dto.ReportScreenshotResponse;
import automation.testing.speedoh.dto.ScreenshotImage;
import automation.testing.speedoh.exceptions.ReportNotFoundException;
import automation.testing.speedoh.exceptions.ScreenshotImageNotFoundException;
import automation.testing.speedoh.exceptions.ScreenshotNotFoundException;
import automation.testing.speedoh.mapper.ReportMapper;
import automation.testing.speedoh.models.Report;
import automation.testing.speedoh.repository.IReportRepository;
import automation.testing.speedoh.util.SimulationStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.IntStream;

@Service
public class ReportService {

    private static final Logger log = LoggerFactory.getLogger(ReportService.class);
    private static final MediaType IMAGE_WEBP = MediaType.parseMediaType("image/webp");

    private final IReportRepository reportRepository;

    public ReportService(IReportRepository reportRepository) {
        this.reportRepository = reportRepository;
    }

    @Transactional(readOnly = true)
    public PageResponse<ReportResponse> list(int page, int size) {
        var result = reportRepository.findAllByOrderByCreatedDescIdDesc(PageRequest.of(page, size));
        return new PageResponse<>(
                result.getContent()
                        .stream()
                        .map(ReportMapper::toResponse)
                        .toList(),
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.getTotalPages(),
                result.isLast()
        );
    }

    @Transactional(readOnly = true)
    public ReportResponse get(String id) {
        return ReportMapper.toResponse(requireReport(id));
    }

    @Transactional(readOnly = true)
    public PageResponse<ReportScreenshotResponse> listScreenshots(String id, int page, int size) {
        var report = requireReport(id);
        var screenshots = screenshotsOf(report);
        var total = screenshots.size();
        var totalPages = (int) ((total + (long) size - 1) / size);
        var from = (int) Math.min((long) page * size, total);
        var to = Math.min(from + size, total);
        var content = IntStream.range(from, to)
                .mapToObj(index -> ReportMapper.toScreenshotResponse(
                        id, index, screenshots.get(index)))
                .toList();
        var last = (long) page + 1 >= totalPages;
        return new PageResponse<>(content, page, size, total, totalPages, last);
    }

    @Transactional(readOnly = true)
    public ScreenshotImage getImage(String id, int index) {
        var report = requireReport(id);
        var screenshots = screenshotsOf(report);
        if (index < 0 || index >= screenshots.size()) {
            throw new ScreenshotNotFoundException();
        }
        var screenshot = screenshots.get(index);
        if (Objects.isNull(screenshot)
                || Objects.isNull(screenshot.imagePath())
                || screenshot.imagePath().isBlank()) {
            throw new ScreenshotImageNotFoundException();
        }
        var imagePath = resolveSafeImagePath(screenshot.imagePath());
        try {
            var content = Files.readAllBytes(imagePath);
            return new ScreenshotImage(content, contentTypeFor(imagePath));
        } catch (IOException ex) {
            log.warn("Unable to read screenshot image for report {} index {}", id, index);
            throw new ScreenshotImageNotFoundException();
        }
    }

    @Transactional
    public Report start(String name, String description) {
        var report = new Report();
        report.setName(name);
        report.setDescription(description);
        report.setStatus(SimulationStatus.IN_PROGRESS);
        report.setCreated(LocalDateTime.now());
        report.setCompleted(null);
        report.setScreenshots(new ArrayList<>());
        return reportRepository.saveAndFlush(report);
    }

    @Transactional
    public void complete(String reportId, List<ImageReport> screenshots) {
        reportRepository.findById(reportId).ifPresentOrElse(report -> {
            report.setStatus(SimulationStatus.COMPLETED);
            report.setCompleted(LocalDateTime.now());
            report.setScreenshots(copyOf(screenshots));
            reportRepository.save(report);
        }, () -> log.warn("Report {} not found while completing", reportId));
    }

    @Transactional
    public void fail(String reportId, String failureMessage, List<ImageReport> screenshots) {
        reportRepository.findById(reportId).ifPresentOrElse(report -> {
            report.setStatus(SimulationStatus.FAILED);
            report.setDescription(failureMessage);
            report.setCompleted(LocalDateTime.now());
            report.setScreenshots(copyOf(screenshots));
            reportRepository.save(report);
        }, () -> log.warn("Report {} not found while failing", reportId));
    }

    private Report requireReport(String id) {
        return reportRepository.findById(id)
                .orElseThrow(ReportNotFoundException::new);
    }

    private static List<ImageReport> screenshotsOf(Report report) {
        var screenshots = report.getScreenshots();
        return Objects.isNull(screenshots) ? List.of() : screenshots;
    }

    private static Path resolveSafeImagePath(String storedPath) {
        try {
            var root = ScreenShotService.screenshotDirectory().toRealPath();
            var resolved = Path.of(storedPath).toRealPath();
            if (!resolved.startsWith(root) || !Files.isRegularFile(resolved)) {
                log.warn("Rejected screenshot image path outside configured screenshot root");
                throw new ScreenshotImageNotFoundException();
            }
            return resolved;
        } catch (InvalidPathException | IOException ex) {
            log.warn("Unable to resolve screenshot image path");
            throw new ScreenshotImageNotFoundException();
        }
    }

    private static MediaType contentTypeFor(Path path) {
        var fileName = path.getFileName()
                .toString()
                .toLowerCase(Locale.ROOT);
        if (fileName.endsWith(".jpg") || fileName.endsWith(".jpeg")) {
            return MediaType.IMAGE_JPEG;
        }
        if (fileName.endsWith(".webp")) {
            return IMAGE_WEBP;
        }
        return MediaType.IMAGE_PNG;
    }

    private static List<ImageReport> copyOf(List<ImageReport> screenshots) {
        if (Objects.isNull(screenshots)) {
            return new ArrayList<>();
        }
        return new ArrayList<>(screenshots);
    }
}
