package za.co.speedoh.dto;

import java.time.Instant;

public record ConversationResponse(String roomId,
                                   Long orderId,
                                   String orderCode,
                                   String orderStatus,
                                   String deliveryStatus,
                                   ChatCounterpartResponse counterpart,
                                   String lastMessagePreview,
                                   Instant lastMessageAt,
                                   boolean counterpartOnline,
                                   Instant createdAt) {
}
