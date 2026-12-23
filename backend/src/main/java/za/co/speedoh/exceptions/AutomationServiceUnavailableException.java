package za.co.speedoh.exceptions;

public class AutomationServiceUnavailableException extends RuntimeException {

    public AutomationServiceUnavailableException() {
        super("Automation service is unavailable");
    }
}
