package za.co.speedoh.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.Objects;

public record LoginRequest(
        @NotBlank @Email @Size(max = 191) String email,
        @NotBlank @Size(max = 191) String password) {

    public LoginRequest {
        if (Objects.nonNull(email)) {
            email = email.trim();
        }
    }
}
