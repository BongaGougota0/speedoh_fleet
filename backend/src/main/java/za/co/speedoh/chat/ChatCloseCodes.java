package za.co.speedoh.chat;

public final class ChatCloseCodes {

    public static final int UNAUTHORIZED = 4001;
    public static final int INVALID_ROOM = 4002;
    public static final int SERVER_ERROR = 1011;

    public static final String REASON_UNAUTHORIZED = "Unauthorized";
    public static final String REASON_INVALID_ROOM = "Invalid room";
    public static final String REASON_SERVER_ERROR = "Server error";

    private ChatCloseCodes() {
    }
}
