package za.co.speedoh.chat.model;

import java.time.Instant;

public record ChatMessage(String id,
                          String roomId,
                          String senderId,
                          String content,
                          Instant sentAt) {
}
