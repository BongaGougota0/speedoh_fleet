package automation.testing.speedoh.exceptions;

public class ScenarioExecutionException extends RuntimeException {

    public ScenarioExecutionException(String message) {
        super(message);
    }

    public ScenarioExecutionException(String message, Throwable cause) {
        super(message, cause);
    }
}
