package za.co.speedoh.dto;

public record FleetTicketResponse(String ticket,
                                  long expiresInSeconds) {
}
