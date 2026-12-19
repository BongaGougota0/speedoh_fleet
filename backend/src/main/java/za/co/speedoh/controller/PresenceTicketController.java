package za.co.speedoh.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import za.co.speedoh.dto.PresenceTicketResponse;
import za.co.speedoh.service.PresenceTicketService;

@RestController
@RequestMapping("/api/presence")
public class PresenceTicketController {

    private final PresenceTicketService presenceTicketService;

    public PresenceTicketController(PresenceTicketService presenceTicketService) {
        this.presenceTicketService = presenceTicketService;
    }

    @PostMapping("/tickets")
    public PresenceTicketResponse createTicket(@AuthenticationPrincipal Jwt jwt) {
        return presenceTicketService.issueTicket(jwt.getSubject());
    }
}
