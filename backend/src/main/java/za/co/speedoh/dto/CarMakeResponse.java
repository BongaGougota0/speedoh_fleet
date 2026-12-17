package za.co.speedoh.dto;

import java.util.List;

public record CarMakeResponse(
        Long id,
        String name,
        List<CarModelResponse> models) {
}
