package za.co.speedoh.controller;

import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import za.co.speedoh.chat.ChatRole;
import za.co.speedoh.dto.ChatRoomResponse;
import za.co.speedoh.dto.ConversationResponse;
import za.co.speedoh.dto.CreateChatRoomRequest;
import za.co.speedoh.service.ChatRoomService;

import java.util.List;

@RestController
@RequestMapping("/api/chat")
public class ChatRoomController {

    private final ChatRoomService chatRoomService;

    public ChatRoomController(ChatRoomService chatRoomService) {
        this.chatRoomService = chatRoomService;
    }

    @PostMapping("/rooms")
    public ChatRoomResponse createRoom(@AuthenticationPrincipal Jwt jwt,
                                       @Valid @RequestBody CreateChatRoomRequest request) {
        return chatRoomService.createOrGetRoom(
                Long.valueOf(jwt.getSubject()),
                resolveRole(jwt),
                request.orderId()
        );
    }

    @GetMapping("/conversations")
    public List<ConversationResponse> getConversations(@AuthenticationPrincipal Jwt jwt) {
        return chatRoomService.getConversations(
                Long.valueOf(jwt.getSubject()),
                resolveRole(jwt)
        );
    }

    private ChatRole resolveRole(Jwt jwt) {
        return ChatRole.resolve(jwt.getClaimAsStringList("roles"));
    }
}
