package za.co.speedoh.dto;

public record ChatTicketResponse(String ticket,
                                 String roomId,
                                 long expiresInSeconds) {
}
