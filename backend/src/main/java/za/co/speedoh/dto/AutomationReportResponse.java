package za.co.speedoh.dto;

import java.time.LocalDateTime;

public record AutomationReportResponse(
        String id,
        String name,
        String description,
        String status,
        LocalDateTime created,
        LocalDateTime completed,
        int screenshotCount) {
}
