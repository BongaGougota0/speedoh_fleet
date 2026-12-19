package za.co.speedoh.dto;

import java.time.Instant;

public record ChatRoomResponse(String roomId,
                               Long orderId,
                               String orderCode,
                               ChatCounterpartResponse counterpart,
                               boolean counterpartOnline,
                               Instant createdAt) {
}
