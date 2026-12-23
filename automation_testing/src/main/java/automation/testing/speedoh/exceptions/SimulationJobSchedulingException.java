package automation.testing.speedoh.exceptions;

public class SimulationJobSchedulingException extends RuntimeException {

    public SimulationJobSchedulingException(String message) {
        super(message);
    }

    public SimulationJobSchedulingException(String message, Throwable cause) {
        super(message, cause);
    }
}
