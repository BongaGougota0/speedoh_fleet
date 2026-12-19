package za.co.speedoh.chat;

public final class ChatKeys {

    private static final String TICKET_PREFIX = "chat:ticket:";
    private static final String ROOM_PREFIX = "chat:room:";
    private static final String USER_PREFIX = "chat:user:";
    private static final String PRESENCE_TICKET_PREFIX = "chat:presence-ticket:";
    private static final String PRESENCE_CONNECTION_PREFIX = "chat:presence:conn:";
    private static final String PRESENCE_ONLINE_KEY = "chat:presence:online";
    private static final String PRESENCE_EVENTS_TOPIC = "chat:presence:events";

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

    public static String roomMeta(String roomId) {
        return ROOM_PREFIX + roomId + ":meta";
    }

    public static String userRooms(String userId) {
        return USER_PREFIX + userId + ":rooms";
    }

    public static String presenceTicket(String ticket) {
        return PRESENCE_TICKET_PREFIX + ticket;
    }

    public static String presenceConnection(String userId) {
        return PRESENCE_CONNECTION_PREFIX + userId;
    }

    public static String presenceOnline() {
        return PRESENCE_ONLINE_KEY;
    }

    public static String presenceEvents() {
        return PRESENCE_EVENTS_TOPIC;
    }
}
