package za.co.speedoh.exceptions;

public class InvalidChatMessageException extends RuntimeException {

    private final String code;

    public InvalidChatMessageException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }

    public static InvalidChatMessageException invalid() {
        return new InvalidChatMessageException("4000", "Invalid message");
    }

    public static InvalidChatMessageException tooLong(int maxLength) {
        return new InvalidChatMessageException("4003", "Message exceeds " + maxLength + " characters");
    }
}
