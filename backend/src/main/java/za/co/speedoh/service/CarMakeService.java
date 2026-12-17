package za.co.speedoh.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import za.co.speedoh.dto.CarMakeResponse;
import za.co.speedoh.mapper.CarMakeMapper;
import za.co.speedoh.repository.CarMakeRepository;
import za.co.speedoh.repository.CarModelRepository;

import java.util.List;
import java.util.stream.Collectors;

@Service
public class CarMakeService {

    private final CarMakeRepository carMakeRepository;
    private final CarModelRepository carModelRepository;

    public CarMakeService(CarMakeRepository carMakeRepository,
                          CarModelRepository carModelRepository) {
        this.carMakeRepository = carMakeRepository;
        this.carModelRepository = carModelRepository;
    }

    @Transactional(readOnly = true)
    public List<CarMakeResponse> findAll() {
        var makes = carMakeRepository.findAllByOrderByNameAscIdAsc();
        var modelsByMakeId = carModelRepository.findAllWithMakeOrderedByName()
                .stream()
                .collect(Collectors.groupingBy(model -> model.getCarMake().getId()));
        return makes.stream()
                .map(make -> CarMakeMapper.toResponse(
                        make,
                        modelsByMakeId.getOrDefault(make.getId(), List.of())))
                .toList();
    }
}
