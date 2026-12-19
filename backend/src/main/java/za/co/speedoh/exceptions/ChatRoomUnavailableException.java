package za.co.speedoh.exceptions;

public class ChatRoomUnavailableException extends RuntimeException {

    public ChatRoomUnavailableException() {
        super("Chat room is no longer available");
    }
}
