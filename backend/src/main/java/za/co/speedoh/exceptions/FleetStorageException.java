package za.co.speedoh.exceptions;

public class FleetStorageException extends RuntimeException {

    public FleetStorageException(String message) {
        super(message);
    }

    public FleetStorageException(String message, Throwable cause) {
        super(message, cause);
    }
}
