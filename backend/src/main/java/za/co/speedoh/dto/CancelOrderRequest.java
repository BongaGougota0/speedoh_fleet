package za.co.speedoh.dto;

import jakarta.validation.constraints.Size;

public record CancelOrderRequest(@Size(max = 191) String reason) {
}
