package za.co.speedoh.mapper;

import org.springframework.security.oauth2.jwt.Jwt;
import za.co.speedoh.dto.AuthenticatedUserResponse;
import za.co.speedoh.entity.User;

import java.util.List;
import java.util.Objects;

public final class AuthMapper {

    private AuthMapper() {
    }

    public static AuthenticatedUserResponse toAuthenticatedUser(User user, List<String> roles) {
        return new AuthenticatedUserResponse(
                user.getId(),
                user.getName(),
                user.getEmail(),
                List.copyOf(roles)
        );
    }

    public static AuthenticatedUserResponse fromJwt(Jwt jwt) {
        var roles = jwt.getClaimAsStringList("roles");
        return new AuthenticatedUserResponse(
                Long.valueOf(jwt.getSubject()),
                jwt.getClaimAsString("name"),
                jwt.getClaimAsString("email"),
                Objects.isNull(roles) ? List.of() : List.copyOf(roles)
        );
    }
}
