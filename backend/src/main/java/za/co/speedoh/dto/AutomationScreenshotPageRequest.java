package za.co.speedoh.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record AutomationScreenshotPageRequest(
        @Min(0) Integer page,
        @Min(1) @Max(50) Integer size) {
}
