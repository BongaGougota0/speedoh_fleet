package za.co.speedoh.service;

import org.springframework.stereotype.Service;
import za.co.speedoh.client.AutomationClient;
import za.co.speedoh.client.AutomationImage;
import za.co.speedoh.dto.AutomationJobPageRequest;
import za.co.speedoh.dto.AutomationJobResponse;
import za.co.speedoh.dto.AutomationPageResponse;
import za.co.speedoh.dto.AutomationReportPageRequest;
import za.co.speedoh.dto.AutomationReportResponse;
import za.co.speedoh.dto.AutomationScreenshotPageRequest;
import za.co.speedoh.dto.AutomationScreenshotResponse;
import za.co.speedoh.dto.CreateAutomationJobRequest;
import za.co.speedoh.exceptions.UnexpectedAutomationResponseException;

import java.util.List;
import java.util.Objects;

@Service
public class AutomationService {

    private static final int JOB_DEFAULT_PAGE = 0;
    private static final int JOB_DEFAULT_SIZE = 20;
    private static final int REPORT_DEFAULT_PAGE = 0;
    private static final int REPORT_DEFAULT_SIZE = 20;
    private static final int SCREENSHOT_DEFAULT_PAGE = 0;
    private static final int SCREENSHOT_DEFAULT_SIZE = 10;

    private final AutomationClient automationClient;

    public AutomationService(AutomationClient automationClient) {
        this.automationClient = automationClient;
    }

    public List<String> getScenarios() {
        var scenarios = automationClient.getScenarios();
        if (Objects.isNull(scenarios)) {
            throw new UnexpectedAutomationResponseException();
        }
        return scenarios;
    }

    public AutomationJobResponse createJob(CreateAutomationJobRequest request) {
        var response = automationClient.createJob(request);
        if (Objects.isNull(response) || Objects.isNull(response.id())) {
            throw new UnexpectedAutomationResponseException();
        }
        return response;
    }

    public AutomationPageResponse<AutomationJobResponse> getJobs(AutomationJobPageRequest request) {
        var page = Objects.isNull(request.page()) ? JOB_DEFAULT_PAGE : request.page();
        var size = Objects.isNull(request.size()) ? JOB_DEFAULT_SIZE : request.size();
        return requirePage(automationClient.getJobs(page, size));
    }

    public AutomationJobResponse getJob(Long id) {
        var response = automationClient.getJob(id);
        if (Objects.isNull(response)) {
            throw new UnexpectedAutomationResponseException();
        }
        return response;
    }

    public AutomationPageResponse<AutomationReportResponse> getJobReports(Long id,
                                                                         AutomationJobPageRequest request) {
        var page = Objects.isNull(request.page()) ? JOB_DEFAULT_PAGE : request.page();
        var size = Objects.isNull(request.size()) ? JOB_DEFAULT_SIZE : request.size();
        return requirePage(automationClient.getJobReports(id, page, size));
    }

    public AutomationPageResponse<AutomationReportResponse> getReports(AutomationReportPageRequest request) {
        var page = Objects.isNull(request.page()) ? REPORT_DEFAULT_PAGE : request.page();
        var size = Objects.isNull(request.size()) ? REPORT_DEFAULT_SIZE : request.size();
        return requirePage(automationClient.getReports(page, size));
    }

    public AutomationReportResponse getReport(String id) {
        var response = automationClient.getReport(id);
        if (Objects.isNull(response)) {
            throw new UnexpectedAutomationResponseException();
        }
        return response;
    }

    public AutomationPageResponse<AutomationScreenshotResponse> getScreenshots(String id,
                                                                              AutomationScreenshotPageRequest request) {
        var page = Objects.isNull(request.page()) ? SCREENSHOT_DEFAULT_PAGE : request.page();
        var size = Objects.isNull(request.size()) ? SCREENSHOT_DEFAULT_SIZE : request.size();
        return requirePage(automationClient.getScreenshots(id, page, size));
    }

    public AutomationImage getImage(String id, int index) {
        var image = automationClient.getImage(id, index);
        if (Objects.isNull(image)) {
            throw new UnexpectedAutomationResponseException();
        }
        return image;
    }

    private static <T> AutomationPageResponse<T> requirePage(AutomationPageResponse<T> response) {
        if (Objects.isNull(response) || Objects.isNull(response.content())) {
            throw new UnexpectedAutomationResponseException();
        }
        return response;
    }
}
