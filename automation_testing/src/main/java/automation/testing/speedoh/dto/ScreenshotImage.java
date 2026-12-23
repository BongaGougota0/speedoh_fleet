package automation.testing.speedoh.dto;

import org.springframework.http.MediaType;

public record ScreenshotImage(byte[] content,
                              MediaType contentType) {
}
