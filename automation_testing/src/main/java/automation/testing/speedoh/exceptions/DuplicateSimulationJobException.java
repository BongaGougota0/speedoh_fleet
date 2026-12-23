package automation.testing.speedoh.exceptions;

public class DuplicateSimulationJobException extends RuntimeException {

    public DuplicateSimulationJobException(String message) {
        super(message);
    }

    public DuplicateSimulationJobException(String message, Throwable cause) {
        super(message, cause);
    }
}
