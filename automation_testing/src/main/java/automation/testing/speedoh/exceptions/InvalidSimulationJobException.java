package automation.testing.speedoh.exceptions;

public class InvalidSimulationJobException extends RuntimeException {

    public InvalidSimulationJobException(String message) {
        super(message);
    }

    public InvalidSimulationJobException(String message, Throwable cause) {
        super(message, cause);
    }
}
