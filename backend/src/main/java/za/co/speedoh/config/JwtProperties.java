package za.co.speedoh.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.core.io.Resource;

import java.time.Duration;

@ConfigurationProperties(prefix = "app.jwt")
public record JwtProperties(
        String issuer,
        Duration expiration,
        Resource privateKeyLocation,
        Resource publicKeyLocation) {
}
