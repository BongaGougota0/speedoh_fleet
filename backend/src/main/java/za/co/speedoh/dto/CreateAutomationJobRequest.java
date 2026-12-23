package za.co.speedoh.dto;

public record CreateAutomationJobRequest(
        String name,
        String description,
        String expression,
        String clazzJndi) {
}
