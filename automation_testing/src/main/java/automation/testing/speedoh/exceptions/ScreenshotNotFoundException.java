package automation.testing.speedoh.exceptions;

public class ScreenshotNotFoundException extends RuntimeException {

    public ScreenshotNotFoundException() {
        super("Screenshot not found");
    }
}
