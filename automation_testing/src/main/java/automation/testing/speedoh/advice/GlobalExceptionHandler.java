package automation.testing.speedoh.advice;

import automation.testing.speedoh.dto.ApiError;
import automation.testing.speedoh.exceptions.DuplicateSimulationJobException;
import automation.testing.speedoh.exceptions.InvalidSimulationJobException;
import automation.testing.speedoh.exceptions.JobNotFoundException;
import automation.testing.speedoh.exceptions.ReportNotFoundException;
import automation.testing.speedoh.exceptions.ScreenshotImageNotFoundException;
import automation.testing.speedoh.exceptions.ScreenshotNotFoundException;
import automation.testing.speedoh.exceptions.SimulationJobSchedulingException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.stream.Collectors;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(DuplicateSimulationJobException.class)
    ResponseEntity<ApiError> duplicate(DuplicateSimulationJobException ex) {
        return error(HttpStatus.CONFLICT, ex.getMessage());
    }

    @ExceptionHandler(InvalidSimulationJobException.class)
    ResponseEntity<ApiError> invalid(InvalidSimulationJobException ex) {
        return error(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    @ExceptionHandler(JobNotFoundException.class)
    ResponseEntity<ApiError> jobNotFound(JobNotFoundException ex) {
        return error(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(ReportNotFoundException.class)
    ResponseEntity<ApiError> reportNotFound(ReportNotFoundException ex) {
        return error(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(ScreenshotNotFoundException.class)
    ResponseEntity<ApiError> screenshotNotFound(ScreenshotNotFoundException ex) {
        return error(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(ScreenshotImageNotFoundException.class)
    ResponseEntity<ApiError> screenshotImageNotFound(ScreenshotImageNotFoundException ex) {
        return error(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiError> invalidBody(MethodArgumentNotValidException ex) {
        var detail = ex.getBindingResult()
                .getFieldErrors()
                .stream()
                .map(err -> err.getField() + ": " + err.getDefaultMessage())
                .sorted()
                .collect(Collectors.joining("; "));
        return error(HttpStatus.BAD_REQUEST, detail.isBlank() ? "Validation failed" : detail);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    ResponseEntity<ApiError> invalidParam(HandlerMethodValidationException ex) {
        return error(HttpStatus.BAD_REQUEST, "Validation failed");
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ApiError> typeMismatch(MethodArgumentTypeMismatchException ex) {
        return error(HttpStatus.BAD_REQUEST, "Invalid value for parameter '" + ex.getName() + "'");
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ApiError> unreadable(HttpMessageNotReadableException ex) {
        return error(HttpStatus.BAD_REQUEST, "Malformed JSON request");
    }

    @ExceptionHandler(SimulationJobSchedulingException.class)
    ResponseEntity<ApiError> scheduling(SimulationJobSchedulingException ex) {
        log.error("Simulation job scheduling failed", ex);
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "Unable to schedule simulation job");
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiError> unexpected(Exception ex) {
        log.error("Unexpected API error", ex);
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "Unexpected error");
    }

    private ResponseEntity<ApiError> error(HttpStatus status, String message) {
        return ResponseEntity.status(status)
                .body(new ApiError(status.value(), status.getReasonPhrase(), message));
    }
}
