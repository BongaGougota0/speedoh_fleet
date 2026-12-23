package za.co.speedoh.client;

public record AutomationApiError(
        Integer status,
        String error,
        String message) {
}
