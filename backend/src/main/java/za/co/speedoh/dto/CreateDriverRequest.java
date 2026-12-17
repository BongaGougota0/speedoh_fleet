package za.co.speedoh.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record CreateDriverRequest(
        @NotBlank @Size(max = 191) String name,
        @NotBlank @Email @Size(max = 191) String email,
        @NotBlank @Size(max = 191) String phone,
        @Size(max = 191) String code,
        @Size(max = 191) String countryCode,
        @Size(max = 191) String language,
        @DecimalMin("0.00") BigDecimal commission,
        @NotBlank @Size(min = 8) String password) {
}
