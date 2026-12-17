package za.co.speedoh.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import za.co.speedoh.dto.CarMakeResponse;
import za.co.speedoh.service.CarMakeService;

import java.util.List;

@RestController
@RequestMapping("/api/car-makes")
public class CarMakesController {

    private final CarMakeService carMakeService;

    public CarMakesController(CarMakeService carMakeService) {
        this.carMakeService = carMakeService;
    }

    @GetMapping
    public List<CarMakeResponse> findAll() {
        return carMakeService.findAll();
    }
}
