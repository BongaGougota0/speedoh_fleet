package za.co.speedoh.chat.model;

import java.time.Instant;

public record ChatRoomMeta(String roomId,
                           Long orderId,
                           Long adminUserId,
                           Long driverUserId,
                           Instant createdAt) {
}
