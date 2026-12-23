package za.co.speedoh.controller;

import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import za.co.speedoh.dto.ChatTicketRequest;
import za.co.speedoh.dto.ChatTicketResponse;
import za.co.speedoh.service.ChatTicketService;

@RestController
@RequestMapping("/api/chat")
public class ChatTicketController {

    private final ChatTicketService chatTicketService;

    public ChatTicketController(ChatTicketService chatTicketService) {
        this.chatTicketService = chatTicketService;
    }

    @PostMapping("/tickets")
    public ChatTicketResponse createTicket(@AuthenticationPrincipal Jwt jwt,
                                           @Valid @RequestBody ChatTicketRequest request) {
        return chatTicketService.issueTicket(jwt.getSubject(), request.roomId());
    }
}
