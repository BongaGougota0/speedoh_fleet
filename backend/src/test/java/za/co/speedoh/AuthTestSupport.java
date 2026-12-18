package za.co.speedoh;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

public final class AuthTestSupport {

    private static final String ADMIN_EMAIL = "admin@speedoh.co.za";
    private static final String DRIVER_EMAIL = "thabo.mokoena@speedoh.co.za";
    private static final String CUSTOMER_EMAIL = "naledi.khumalo@example.co.za";
    private static final String DEFAULT_PASSWORD = "Speedoh@123";

    private AuthTestSupport() {
    }

    public static String loginAsAdmin(MockMvc mockMvc, ObjectMapper objectMapper) throws Exception {
        return login(mockMvc, objectMapper, ADMIN_EMAIL, DEFAULT_PASSWORD);
    }

    public static String loginAsDriver(MockMvc mockMvc, ObjectMapper objectMapper) throws Exception {
        return login(mockMvc, objectMapper, DRIVER_EMAIL, DEFAULT_PASSWORD);
    }

    public static String loginAsCustomer(MockMvc mockMvc, ObjectMapper objectMapper) throws Exception {
        return login(mockMvc, objectMapper, CUSTOMER_EMAIL, DEFAULT_PASSWORD);
    }

    public static String login(MockMvc mockMvc,
                               ObjectMapper objectMapper,
                               String email,
                               String password) throws Exception {
        var body = objectMapper.writeValueAsString(Map.of(
                "email", email,
                "password", password
        ));
        var result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .get("token")
                .asText();
    }

    public static String bearer(String token) {
        return "Bearer " + token;
    }

    public static String mintToken(JwtEncoder jwtEncoder,
                                   String issuer,
                                   String subject,
                                   String email,
                                   String name,
                                   List<String> roles,
                                   Instant issuedAt,
                                   Instant expiresAt) {
        var claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .subject(subject)
                .claim("email", email)
                .claim("name", name)
                .claim("roles", roles)
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
                .build();
        var header = JwsHeader.with(SignatureAlgorithm.RS256)
                .type("JWT")
                .build();
        return jwtEncoder.encode(JwtEncoderParameters.from(header, claims))
                .getTokenValue();
    }

    public static JsonNode decodeJwtHeader(String token, ObjectMapper objectMapper) throws Exception {
        var segments = token.split("\\.");
        return decodeSegment(segments[0], objectMapper);
    }

    public static JsonNode decodeJwtPayload(String token, ObjectMapper objectMapper) throws Exception {
        var segments = token.split("\\.");
        return decodeSegment(segments[1], objectMapper);
    }

    private static JsonNode decodeSegment(String segment, ObjectMapper objectMapper) throws Exception {
        var decoded = Base64.getUrlDecoder()
                .decode(segment);
        return objectMapper.readTree(decoded);
    }
}
