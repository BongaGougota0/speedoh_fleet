package za.co.speedoh.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConversionException;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse;
import org.springframework.web.client.RestClientException;
import za.co.speedoh.dto.AutomationJobResponse;
import za.co.speedoh.dto.AutomationPageResponse;
import za.co.speedoh.dto.AutomationReportResponse;
import za.co.speedoh.dto.AutomationScreenshotResponse;
import za.co.speedoh.dto.CreateAutomationJobRequest;
import za.co.speedoh.exceptions.AutomationServiceUnavailableException;
import za.co.speedoh.exceptions.AutomationUpstreamException;
import za.co.speedoh.exceptions.UnexpectedAutomationResponseException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

@Component
public class AutomationClient {

    private static final Logger log = LoggerFactory.getLogger(AutomationClient.class);
    private static final MediaType FALLBACK_IMAGE_CONTENT_TYPE = MediaType.APPLICATION_OCTET_STREAM;

    private final RestClient automationRestClient;
    private final ObjectMapper objectMapper;

    public AutomationClient(RestClient automationRestClient, ObjectMapper objectMapper) {
        this.automationRestClient = automationRestClient;
        this.objectMapper = objectMapper;
    }

    public List<String> getScenarios() {
        return call(() -> automationRestClient.get()
                .uri("/api/automation/scenarios")
                .exchange((httpRequest, response) -> readJson(
                        response,
                        new ParameterizedTypeReference<List<String>>() {
                        }
                )));
    }

    public AutomationJobResponse createJob(CreateAutomationJobRequest request) {
        return call(() -> automationRestClient.post()
                .uri("/api/automation/jobs")
                .body(request)
                .exchange((httpRequest, response) -> readJson(response, AutomationJobResponse.class)));
    }

    public AutomationPageResponse<AutomationJobResponse> getJobs(int page, int size) {
        return call(() -> automationRestClient.get()
                .uri("/api/automation/jobs?page={page}&size={size}", page, size)
                .exchange((httpRequest, response) -> readJson(
                        response,
                        new ParameterizedTypeReference<AutomationPageResponse<AutomationJobResponse>>() {
                        }
                )));
    }

    public AutomationJobResponse getJob(Long id) {
        return call(() -> automationRestClient.get()
                .uri("/api/automation/jobs/{id}", id)
                .exchange((httpRequest, response) -> readJson(response, AutomationJobResponse.class)));
    }

    public AutomationPageResponse<AutomationReportResponse> getJobReports(Long id, int page, int size) {
        return call(() -> automationRestClient.get()
                .uri("/api/automation/jobs/{id}/reports?page={page}&size={size}", id, page, size)
                .exchange((httpRequest, response) -> readJson(
                        response,
                        new ParameterizedTypeReference<AutomationPageResponse<AutomationReportResponse>>() {
                        }
                )));
    }

    public AutomationPageResponse<AutomationReportResponse> getReports(int page, int size) {
        return call(() -> automationRestClient.get()
                .uri("/api/automation/reports?page={page}&size={size}", page, size)
                .exchange((httpRequest, response) -> readJson(
                        response,
                        new ParameterizedTypeReference<AutomationPageResponse<AutomationReportResponse>>() {
                        }
                )));
    }

    public AutomationReportResponse getReport(String id) {
        return call(() -> automationRestClient.get()
                .uri("/api/automation/reports/{id}", id)
                .exchange((httpRequest, response) -> readJson(response, AutomationReportResponse.class)));
    }

    public AutomationPageResponse<AutomationScreenshotResponse> getScreenshots(String id, int page, int size) {
        return call(() -> automationRestClient.get()
                .uri("/api/automation/reports/{id}/screenshots?page={page}&size={size}", id, page, size)
                .exchange((httpRequest, response) -> readJson(
                        response,
                        new ParameterizedTypeReference<AutomationPageResponse<AutomationScreenshotResponse>>() {
                        }
                )));
    }

    public AutomationImage getImage(String id, int index) {
        return call(() -> automationRestClient.get()
                .uri("/api/automation/reports/{id}/images/{index}", id, index)
                .exchange((httpRequest, response) -> readImage(response)));
    }

    private <T> T call(Supplier<T> supplier) {
        try {
            return supplier.get();
        } catch (ResourceAccessException ex) {
            log.warn("Automation service is unavailable: {}", ex.getMessage());
            throw new AutomationServiceUnavailableException();
        } catch (RestClientException | HttpMessageConversionException | InvalidMediaTypeException ex) {
            log.warn("Unexpected response from automation service: {}", ex.getMessage());
            throw new UnexpectedAutomationResponseException();
        }
    }

    private <T> T readJson(ConvertibleClientHttpResponse response, Class<T> type) {
        ensureSuccessful(response);
        var body = response.bodyTo(type);
        if (Objects.isNull(body)) {
            throw new UnexpectedAutomationResponseException();
        }
        return body;
    }

    private <T> T readJson(ConvertibleClientHttpResponse response, ParameterizedTypeReference<T> type) {
        ensureSuccessful(response);
        var body = response.bodyTo(type);
        if (Objects.isNull(body)) {
            throw new UnexpectedAutomationResponseException();
        }
        return body;
    }

    private AutomationImage readImage(ConvertibleClientHttpResponse response) {
        ensureSuccessful(response);
        var contentType = response.getHeaders().getContentType();
        var bytes = readBytes(response);
        if (bytes.length == 0) {
            throw new UnexpectedAutomationResponseException();
        }
        return new AutomationImage(
                bytes,
                Objects.isNull(contentType) ? FALLBACK_IMAGE_CONTENT_TYPE : contentType
        );
    }

    private void ensureSuccessful(ConvertibleClientHttpResponse response) {
        var status = readStatus(response);
        if (!status.is2xxSuccessful()) {
            throw mapUpstreamError(response, status);
        }
    }

    private HttpStatusCode readStatus(ConvertibleClientHttpResponse response) {
        try {
            return response.getStatusCode();
        } catch (IOException ex) {
            throw new UnexpectedAutomationResponseException();
        }
    }

    private RuntimeException mapUpstreamError(ConvertibleClientHttpResponse response, HttpStatusCode status) {
        if (!status.isError()) {
            log.warn("Automation service returned unexpected non-error status {}", status.value());
            return new UnexpectedAutomationResponseException();
        }
        var message = parseErrorMessage(readBody(response));
        if (Objects.isNull(message) || message.isBlank()) {
            log.warn("Automation service returned status {} with an unreadable error body", status.value());
            return new UnexpectedAutomationResponseException();
        }
        log.warn("Automation service returned status {}: {}", status.value(), message);
        return new AutomationUpstreamException(status, message);
    }

    private String readBody(ConvertibleClientHttpResponse response) {
        try {
            return new String(response.getBody().readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            return "";
        }
    }

    private byte[] readBytes(ConvertibleClientHttpResponse response) {
        try {
            return response.getBody().readAllBytes();
        } catch (IOException ex) {
            throw new UnexpectedAutomationResponseException();
        }
    }

    private String parseErrorMessage(String body) {
        if (body.isBlank()) {
            return null;
        }
        try {
            var error = objectMapper.readValue(body, AutomationApiError.class);
            return Objects.isNull(error) ? null : error.message();
        } catch (IOException ex) {
            return null;
        }
    }
}
