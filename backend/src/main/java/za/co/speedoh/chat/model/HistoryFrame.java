package za.co.speedoh.chat.model;

import java.util.List;

public record HistoryFrame(String type,
                           List<ChatMessage> messages) {

    public static HistoryFrame of(List<ChatMessage> messages) {
        return new HistoryFrame("HISTORY", List.copyOf(messages));
    }
}
