package automation.testing.speedoh.exceptions;

public class ScreenshotImageNotFoundException extends RuntimeException {

    public ScreenshotImageNotFoundException() {
        super("Screenshot image not found");
    }
}
