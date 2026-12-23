package za.co.speedoh.dto;

import jakarta.validation.constraints.NotNull;

public record CreateChatRoomRequest(@NotNull Long orderId) {
}
