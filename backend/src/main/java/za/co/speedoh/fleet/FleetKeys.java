package za.co.speedoh.fleet;

public final class FleetKeys {

    private static final String LOCATIONS_GEO_KEY = "fleet:locations:geo";
    private static final String LOCATIONS_UPDATED_KEY = "fleet:locations:updated";
    private static final String TICKET_PREFIX = "fleet:tickets:";
    private static final String EVENTS_TOPIC = "fleet:events";

    private FleetKeys() {
    }

    public static String locationsGeo() {
        return LOCATIONS_GEO_KEY;
    }

    public static String locationsUpdated() {
        return LOCATIONS_UPDATED_KEY;
    }

    public static String ticket(String ticket) {
        return TICKET_PREFIX + ticket;
    }

    public static String events() {
        return EVENTS_TOPIC;
    }
}
