package za.co.speedoh.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record ChatTicketRequest(@NotBlank
                                @Pattern(regexp = "^[a-zA-Z0-9_-]{1,64}$")
                                String roomId) {
}
