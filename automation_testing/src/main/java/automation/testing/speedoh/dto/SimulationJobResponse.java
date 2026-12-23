package automation.testing.speedoh.dto;

public record SimulationJobResponse(
        Long id,
        String name,
        String description,
        String status,
        String expression,
        String clazzJndi
) {
}
