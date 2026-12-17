package za.co.speedoh.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import za.co.speedoh.dto.PackageTypeResponse;
import za.co.speedoh.service.PackageTypeService;

import java.util.List;

@RestController
@RequestMapping("/api/package-types")
public class PackageTypesController {

    private final PackageTypeService packageTypeService;

    public PackageTypesController(PackageTypeService packageTypeService) {
        this.packageTypeService = packageTypeService;
    }

    @GetMapping
    public List<PackageTypeResponse> findAll() {
        return packageTypeService.findAll();
    }
}
