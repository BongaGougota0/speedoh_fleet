package za.co.speedoh.exceptions;

import org.springframework.http.HttpStatusCode;

public class AutomationUpstreamException extends RuntimeException {

    private final HttpStatusCode status;

    public AutomationUpstreamException(HttpStatusCode status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatusCode status() {
        return status;
    }
}
