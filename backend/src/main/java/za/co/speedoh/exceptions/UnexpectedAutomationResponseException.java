package za.co.speedoh.exceptions;

public class UnexpectedAutomationResponseException extends RuntimeException {

    public UnexpectedAutomationResponseException() {
        super("Unexpected response from automation service");
    }
}
