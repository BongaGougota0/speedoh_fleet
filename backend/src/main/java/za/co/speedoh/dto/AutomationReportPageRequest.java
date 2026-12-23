package za.co.speedoh.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record AutomationReportPageRequest(
        @Min(0) Integer page,
        @Min(1) @Max(100) Integer size) {
}
