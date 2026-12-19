package za.co.speedoh.dto;

public record PresenceTicketResponse(String ticket,
                                     long expiresInSeconds) {
}
