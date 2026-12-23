package za.co.speedoh.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import za.co.speedoh.dto.FleetTicketResponse;
import za.co.speedoh.service.FleetTicketService;

@RestController
@RequestMapping("/api/fleet")
public class FleetTicketController {

    private final FleetTicketService fleetTicketService;

    public FleetTicketController(FleetTicketService fleetTicketService) {
        this.fleetTicketService = fleetTicketService;
    }

    @PostMapping("/tickets")
    public FleetTicketResponse createTicket(@AuthenticationPrincipal Jwt jwt) {
        return fleetTicketService.issueTicket(jwt.getSubject());
    }
}
