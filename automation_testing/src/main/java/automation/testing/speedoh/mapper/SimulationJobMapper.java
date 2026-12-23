package automation.testing.speedoh.mapper;

import automation.testing.speedoh.dto.CreateSimulationJobRequest;
import automation.testing.speedoh.dto.SimulationJobResponse;
import automation.testing.speedoh.models.AutomationTestingSpeedoh;

public final class SimulationJobMapper {

    private SimulationJobMapper() {
    }

    public static AutomationTestingSpeedoh toEntity(CreateSimulationJobRequest request) {
        var job = new AutomationTestingSpeedoh();
        job.setName(request.name());
        job.setDescription(request.description());
        job.setExpression(request.expression());
        job.setClazzJndi(request.clazzJndi());
        return job;
    }

    public static SimulationJobResponse toResponse(AutomationTestingSpeedoh job) {
        return new SimulationJobResponse(
                job.getId(),
                job.getName(),
                job.getDescription(),
                job.getStatus(),
                job.getExpression(),
                job.getClazzJndi()
        );
    }
}
