package za.co.speedoh.service;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import za.co.speedoh.config.JwtProperties;
import za.co.speedoh.dto.AuthenticatedUserResponse;
import za.co.speedoh.dto.LoginRequest;
import za.co.speedoh.dto.LoginResponse;
import za.co.speedoh.entity.ModelHasRole;
import za.co.speedoh.entity.User;
import za.co.speedoh.exceptions.AccountAccessDeniedException;
import za.co.speedoh.exceptions.InvalidCredentialsException;
import za.co.speedoh.mapper.AuthMapper;
import za.co.speedoh.repository.RoleRepository;
import za.co.speedoh.repository.UserRepository;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

@Service
public class AuthService {

    private static final Set<String> ALLOWED_ROLES = Set.of("admin", "driver", "customer");
    private static final String TOKEN_TYPE = "Bearer";
    private static final String CLAIM_EMAIL = "email";
    private static final String CLAIM_NAME = "name";
    private static final String CLAIM_ROLES = "roles";

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtEncoder jwtEncoder;
    private final JwtProperties jwtProperties;

    public AuthService(UserRepository userRepository,
                       RoleRepository roleRepository,
                       PasswordEncoder passwordEncoder,
                       JwtEncoder jwtEncoder,
                       JwtProperties jwtProperties) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtEncoder = jwtEncoder;
        this.jwtProperties = jwtProperties;
    }

    @Transactional(readOnly = true)
    public LoginResponse login(LoginRequest request) {
        var user = authenticate(request);
        var roles = loadRoles(user);
        var hasAccess = roles.stream()
                .anyMatch(ALLOWED_ROLES::contains);
        if (!hasAccess) {
            throw new AccountAccessDeniedException();
        }
        var issuedAt = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        var expiresAt = issuedAt.plus(jwtProperties.expiration());
        var token = issueToken(user, roles, issuedAt, expiresAt);
        var authenticatedUser = AuthMapper.toAuthenticatedUser(user, roles);
        return new LoginResponse(
                token,
                TOKEN_TYPE,
                jwtProperties.expiration().toSeconds(),
                expiresAt,
                authenticatedUser
        );
    }

    public AuthenticatedUserResponse currentUser(Jwt jwt) {
        return AuthMapper.fromJwt(jwt);
    }

    private User authenticate(LoginRequest request) {
        var email = request.email().trim();
        var user = userRepository.findByEmailIgnoreCase(email)
                .orElseThrow(InvalidCredentialsException::new);
        if (!user.isActive() || Objects.nonNull(user.getDeletedAt())) {
            throw new InvalidCredentialsException();
        }
        if (!passwordEncoder.matches(request.password(), user.getPassword())) {
            throw new InvalidCredentialsException();
        }
        return user;
    }

    private List<String> loadRoles(User user) {
        return roleRepository.findRoleNamesByModelIdAndModelType(user.getId(), ModelHasRole.USER_MODEL_TYPE)
                .stream()
                .filter(Objects::nonNull)
                .map(role -> role.trim().toLowerCase(Locale.ROOT))
                .filter(role -> !role.isEmpty())
                .distinct()
                .toList();
    }

    private String issueToken(User user, List<String> roles, Instant issuedAt, Instant expiresAt) {
        var claims = JwtClaimsSet.builder()
                .issuer(jwtProperties.issuer())
                .subject(String.valueOf(user.getId()))
                .claim(CLAIM_EMAIL, user.getEmail())
                .claim(CLAIM_NAME, user.getName())
                .claim(CLAIM_ROLES, roles)
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
                .build();
        var header = JwsHeader.with(SignatureAlgorithm.RS256)
                .type("JWT")
                .build();
        return jwtEncoder.encode(JwtEncoderParameters.from(header, claims))
                .getTokenValue();
    }
}
