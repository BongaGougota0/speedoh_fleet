package za.co.speedoh.mapper;

import za.co.speedoh.dto.CarMakeResponse;
import za.co.speedoh.dto.CarModelResponse;
import za.co.speedoh.entity.CarMake;
import za.co.speedoh.entity.CarModel;

import java.util.List;

public final class CarMakeMapper {

    private CarMakeMapper() {
    }

    public static CarMakeResponse toResponse(CarMake make, List<CarModel> models) {
        var modelResponses = models.stream()
                .map(CarMakeMapper::toModelResponse)
                .toList();
        return new CarMakeResponse(
                make.getId(),
                make.getName(),
                modelResponses
        );
    }

    private static CarModelResponse toModelResponse(CarModel model) {
        return new CarModelResponse(
                model.getId(),
                model.getName()
        );
    }
}
