package za.co.speedoh.chat.model;

public record PresenceEvent(String type,
                            String event,
                            String userId) {

    public static final String TYPE = "PRESENCE";
    public static final String ONLINE = "ONLINE";
    public static final String OFFLINE = "OFFLINE";

    public static PresenceEvent online(String userId) {
        return new PresenceEvent(TYPE, ONLINE, userId);
    }

    public static PresenceEvent offline(String userId) {
        return new PresenceEvent(TYPE, OFFLINE, userId);
    }
}
