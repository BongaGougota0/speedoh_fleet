package za.co.speedoh.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import za.co.speedoh.dto.DeliveryZoneResponse;
import za.co.speedoh.dto.PackageTypeResponse;
import za.co.speedoh.service.DeliveryZoneService;
import za.co.speedoh.service.PackageTypeService;

import java.util.List;

@RestController
@RequestMapping("/api/client")
public class ClientReferenceController {

    private final PackageTypeService packageTypeService;
    private final DeliveryZoneService deliveryZoneService;

    public ClientReferenceController(PackageTypeService packageTypeService,
                                     DeliveryZoneService deliveryZoneService) {
        this.packageTypeService = packageTypeService;
        this.deliveryZoneService = deliveryZoneService;
    }

    @GetMapping("/package-types")
    public List<PackageTypeResponse> findPackageTypes() {
        return packageTypeService.findAll();
    }

    @GetMapping("/delivery-zones")
    public List<DeliveryZoneResponse> findDeliveryZones() {
        return deliveryZoneService.findAllActive();
    }
}
