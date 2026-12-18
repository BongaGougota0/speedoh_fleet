package za.co.speedoh.chat;

public final class ChatKeys {

    private static final String TICKET_PREFIX = "chat:ticket:";
    private static final String ROOM_PREFIX = "chat:room:";

    private ChatKeys() {
    }

    public static String ticket(String ticket) {
        return TICKET_PREFIX + ticket;
    }

    public static String topic(String roomId) {
        return ROOM_PREFIX + roomId;
    }

    public static String history(String roomId) {
        return ROOM_PREFIX + roomId + ":history";
    }

    public static String presence(String roomId) {
        return ROOM_PREFIX + roomId + ":presence";
    }

    public static String connections(String roomId, String userId) {
        return ROOM_PREFIX + roomId + ":conn:" + userId;
    }
}
