package za.co.speedoh.chat.model;

public record MessageFrame(String type,
                           ChatMessage message) {

    public static MessageFrame of(ChatMessage message) {
        return new MessageFrame("MESSAGE", message);
    }
}
