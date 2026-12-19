package za.co.speedoh.exceptions;

public class ChatAccessDeniedException extends RuntimeException {

    public ChatAccessDeniedException() {
        super("Access denied");
    }
}
