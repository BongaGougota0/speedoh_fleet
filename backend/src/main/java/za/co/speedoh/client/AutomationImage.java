package za.co.speedoh.client;

import org.springframework.http.MediaType;

public record AutomationImage(
        byte[] bytes,
        MediaType contentType) {
}
