package za.co.speedoh.advice;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import za.co.speedoh.exceptions.AccountAccessDeniedException;
import za.co.speedoh.exceptions.AutomationServiceUnavailableException;
import za.co.speedoh.exceptions.AutomationUpstreamException;
import za.co.speedoh.exceptions.ChatAccessDeniedException;
import za.co.speedoh.exceptions.ChatStorageException;
import za.co.speedoh.exceptions.DuplicateResourceException;
import za.co.speedoh.exceptions.FleetStorageException;
import za.co.speedoh.exceptions.InvalidChatRoomException;
import za.co.speedoh.exceptions.InvalidBookingDateException;
import za.co.speedoh.exceptions.InvalidCredentialsException;
import za.co.speedoh.exceptions.InvalidOrderStateException;
import za.co.speedoh.exceptions.InvalidUploadException;
import za.co.speedoh.exceptions.PricingUnavailableException;
import za.co.speedoh.exceptions.ResourceNotFoundException;
import za.co.speedoh.exceptions.UnexpectedAutomationResponseException;
import za.co.speedoh.exceptions.UploadStorageException;

import java.util.Objects;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ResourceNotFoundException.class)
    public ProblemDetail handleNotFound(ResourceNotFoundException ex) {
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
        problem.setTitle("Not Found");
        return problem;
    }

    @ExceptionHandler(DuplicateResourceException.class)
    public ProblemDetail handleDuplicate(DuplicateResourceException ex) {
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
        problem.setTitle("Conflict");
        return problem;
    }

    @ExceptionHandler(InvalidOrderStateException.class)
    public ProblemDetail handleInvalidOrderState(InvalidOrderStateException ex) {
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
        problem.setTitle("Conflict");
        return problem;
    }

    @ExceptionHandler(InvalidCredentialsException.class)
    public ResponseEntity<ProblemDetail> handleInvalidCredentials(InvalidCredentialsException ex) {
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, ex.getMessage());
        problem.setTitle("Unauthorized");
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }

    @ExceptionHandler(AccountAccessDeniedException.class)
    public ResponseEntity<ProblemDetail> handleAccountAccessDenied(AccountAccessDeniedException ex) {
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, ex.getMessage());
        problem.setTitle("Forbidden");
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }

    @ExceptionHandler(ChatAccessDeniedException.class)
    public ProblemDetail handleChatAccessDenied(ChatAccessDeniedException ex) {
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, ex.getMessage());
        problem.setTitle("Forbidden");
        return problem;
    }

    @ExceptionHandler({PricingUnavailableException.class,
            InvalidBookingDateException.class,
            InvalidUploadException.class,
            InvalidChatRoomException.class})
    public ProblemDetail handleBadRequestDomain(RuntimeException ex) {
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
        problem.setTitle("Bad Request");
        return problem;
    }

    @ExceptionHandler(ChatStorageException.class)
    public ProblemDetail handleChatStorageFailure(ChatStorageException ex) {
        log.error("Chat storage failure", ex);
        return genericServerErrorProblem();
    }

    @ExceptionHandler(FleetStorageException.class)
    public ProblemDetail handleFleetStorageFailure(FleetStorageException ex) {
        log.error("Fleet storage failure", ex);
        return genericServerErrorProblem();
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ProblemDetail handleMaxUploadSizeExceeded(MaxUploadSizeExceededException ex) {
        return payloadTooLargeProblem();
    }

    @ExceptionHandler(MultipartException.class)
    public ProblemDetail handleMultipart(MultipartException ex) {
        if (hasCause(ex, MaxUploadSizeExceededException.class)) {
            return payloadTooLargeProblem();
        }
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Malformed or invalid request");
        problem.setTitle("Bad Request");
        return problem;
    }

    @ExceptionHandler({MethodArgumentNotValidException.class,
            HandlerMethodValidationException.class,
            BindException.class})
    public ProblemDetail handleValidation(Exception ex) {
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Validation failed");
        problem.setTitle("Bad Request");
        return problem;
    }

    @ExceptionHandler({HttpMessageNotReadableException.class,
            MethodArgumentTypeMismatchException.class,
            MissingServletRequestParameterException.class,
            MissingServletRequestPartException.class})
    public ProblemDetail handleMalformedRequest(Exception ex) {
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Malformed or invalid request");
        problem.setTitle("Bad Request");
        return problem;
    }

    @ExceptionHandler(UploadStorageException.class)
    public ProblemDetail handleUploadStorage(UploadStorageException ex) {
        log.error("Upload storage failure", ex);
        return genericServerErrorProblem();
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ProblemDetail handleNoResourceFound(NoResourceFoundException ex) {
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "Resource not found");
        problem.setTitle("Not Found");
        return problem;
    }

    @ExceptionHandler(AutomationUpstreamException.class)
    public ProblemDetail handleAutomationUpstream(AutomationUpstreamException ex) {
        var problem = ProblemDetail.forStatusAndDetail(ex.status(), ex.getMessage());
        var status = HttpStatus.resolve(ex.status().value());
        problem.setTitle(Objects.nonNull(status) ? status.getReasonPhrase() : "Automation Service Error");
        return problem;
    }

    @ExceptionHandler(AutomationServiceUnavailableException.class)
    public ProblemDetail handleAutomationUnavailable(AutomationServiceUnavailableException ex) {
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, ex.getMessage());
        problem.setTitle("Service Unavailable");
        return problem;
    }

    @ExceptionHandler(UnexpectedAutomationResponseException.class)
    public ProblemDetail handleUnexpectedAutomationResponse(UnexpectedAutomationResponseException ex) {
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_GATEWAY, ex.getMessage());
        problem.setTitle("Bad Gateway");
        return problem;
    }

    @ExceptionHandler(Exception.class)
    public ProblemDetail handleUnexpected(Exception ex) {
        log.error("Unexpected error occurred", ex);
        return genericServerErrorProblem();
    }

    private ProblemDetail payloadTooLargeProblem() {
        var problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.PAYLOAD_TOO_LARGE,
                "Upload exceeds the allowed size"
        );
        problem.setTitle("Payload Too Large");
        return problem;
    }

    private ProblemDetail genericServerErrorProblem() {
        var problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "An unexpected error occurred"
        );
        problem.setTitle("Internal Server Error");
        return problem;
    }

    private boolean hasCause(Throwable throwable, Class<? extends Throwable> type) {
        var current = throwable;
        while (Objects.nonNull(current)) {
            if (type.isInstance(current)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}
