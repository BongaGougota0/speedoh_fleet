package za.co.speedoh.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

public record OrderSearchRequest(
        @Size(max = 191) String search,
        @Min(0) Integer page,
        @Min(1) @Max(50) Integer size) {
}
