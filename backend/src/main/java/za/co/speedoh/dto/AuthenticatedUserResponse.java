package za.co.speedoh.dto;

import java.util.List;
import java.util.Objects;

public record AuthenticatedUserResponse(
        Long id,
        String name,
        String email,
        List<String> roles) {

    public AuthenticatedUserResponse {
        roles = Objects.isNull(roles) ? List.of() : List.copyOf(roles);
    }
}
