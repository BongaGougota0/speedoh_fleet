package automation.testing.speedoh.core;

import automation.testing.speedoh.dto.ImageReport;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class ReportRecorder {

    private final List<ImageReport> entries = new ArrayList<>();

    public synchronized void add(String message, Path imagePath) {
        entries.add(new ImageReport(message, imagePath.toString()));
    }

    public synchronized List<ImageReport> snapshot() {
        return List.copyOf(entries);
    }
}
