package za.co.speedoh.chat;

public final class ChatErrorCodes {

    public static final String INVALID_MESSAGE = "4000";
    public static final String MESSAGE_TOO_LONG = "4003";
    public static final String ROOM_UNAVAILABLE = "4004";
    public static final String SERVER_FAILURE = "5000";

    public static final String INVALID_MESSAGE_TEXT = "Invalid message";
    public static final String ROOM_UNAVAILABLE_TEXT = "Chat room is no longer available";
    public static final String SERVER_FAILURE_TEXT = "Message could not be sent";

    private ChatErrorCodes() {
    }
}
