package za.co.speedoh.exceptions;

public class InvalidChatRoomException extends RuntimeException {

    public InvalidChatRoomException() {
        super("Invalid room");
    }
}
