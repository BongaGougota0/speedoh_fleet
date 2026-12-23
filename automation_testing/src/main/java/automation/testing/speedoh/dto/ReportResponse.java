package automation.testing.speedoh.dto;

import java.time.LocalDateTime;

public record ReportResponse(String id,
                             String name,
                             String description,
                             String status,
                             LocalDateTime created,
                             LocalDateTime completed,
                             int screenshotCount) {
}
