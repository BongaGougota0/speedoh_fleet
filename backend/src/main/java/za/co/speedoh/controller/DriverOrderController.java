package za.co.speedoh.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import za.co.speedoh.dto.DriverOrderResponse;
import za.co.speedoh.service.DriverOrderService;

import java.util.List;

@RestController
@RequestMapping("/api/driver/orders")
public class DriverOrderController {

    private final DriverOrderService driverOrderService;

    public DriverOrderController(DriverOrderService driverOrderService) {
        this.driverOrderService = driverOrderService;
    }

    @GetMapping
    public List<DriverOrderResponse> findAssignedOrders(@AuthenticationPrincipal Jwt jwt) {
        return driverOrderService.findAssignedOrders(Long.valueOf(jwt.getSubject()));
    }

    @PostMapping("/{id}/complete")
    public DriverOrderResponse complete(@AuthenticationPrincipal Jwt jwt,
                                        @PathVariable Long id) {
        return driverOrderService.complete(
                id,
                Long.valueOf(jwt.getSubject())
        );
    }
}
