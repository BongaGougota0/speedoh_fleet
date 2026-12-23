package automation.testing.speedoh.exceptions;

public class ReportNotFoundException extends RuntimeException {

    public ReportNotFoundException() {
        super("Report not found");
    }
}
