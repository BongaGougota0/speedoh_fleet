package za.co.speedoh.dto;

public record AutomationJobResponse(
        Long id,
        String name,
        String description,
        String status,
        String expression,
        String clazzJndi) {
}
