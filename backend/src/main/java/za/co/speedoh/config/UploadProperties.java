package za.co.speedoh.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Path;
import java.util.Objects;

@ConfigurationProperties(prefix = "app.uploads")
public record UploadProperties(
        String dir,
        String publicBaseUrl) {

    private static final String DEFAULT_DIR = "uploads";
    private static final String DEFAULT_PUBLIC_BASE_URL = "http://localhost:9000";

    public UploadProperties {
        dir = Objects.isNull(dir) || dir.isBlank() ? DEFAULT_DIR : dir.trim();
        publicBaseUrl = Objects.isNull(publicBaseUrl) || publicBaseUrl.isBlank()
                ? DEFAULT_PUBLIC_BASE_URL
                : stripTrailingSlash(publicBaseUrl.trim());
    }

    public Path uploadRoot() {
        return Path.of(dir)
                .toAbsolutePath()
                .normalize();
    }

    public String publicUrl(String relativePath) {
        var normalized = relativePath.startsWith("/") ? relativePath.substring(1) : relativePath;
        return publicBaseUrl + "/" + normalized;
    }

    private static String stripTrailingSlash(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }
}
