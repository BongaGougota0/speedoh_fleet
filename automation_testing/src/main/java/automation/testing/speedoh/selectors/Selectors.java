package automation.testing.speedoh.selectors;

/**
 * Single source of truth for every selector used by the simulator.
 * Constants are static, so no instance is needed: Selectors.Login.SUBMIT
 */
public final class Selectors {

    private Selectors() {
    }

    private static String escapeCss(String value) {
        return value.replace("\\", "\\\\")
                .replace("\"", "\\\"");
    }

    public static final class Login {
        private Login() {
        }

        public static final String EMAIL = "input[formControlName='email']";
        public static final String PASSWORD = "input[formControlName='password']";
        public static final String SUBMIT = "button[type='submit']";
        public static final String ERROR = "[role='alert']";
    }

    public static final class Admin {
        private Admin() {
        }

        public static final String SHELL = "app-dashboard-shell aside.sidebar";
        public static final String SEARCH = "input[aria-label='Search']";
        public static final String ORDER_ROWS = ".card.table-wrap tbody tr";
        public static final String CHAT_ACTION = "button.chat-action[aria-label='Chat']";
        public static final String LIVE_STATUS_CONNECTED = ".fleet-status[data-state='connected']";
        public static final String MAP = "#mapContainer";
        public static final String MAP_READY = "#mapContainer.leaflet-container";
        public static final String FLEET_MARKER = ".fleet-marker";
        public static final String MODAL = "dialog#order-modal";
        public static final String CLOSE_BUTTON = "dialog#order-modal button[aria-label='Close']";

        public static String fleetMarker(String driverName) {
            return ".fleet-marker[title=\"" + escapeCss(driverName) + "\"]";
        }
    }

    public static final class Portal {
        private Portal() {
        }

        public static final String SHELL = "app-portal-shell aside.sidebar";
        public static final String CHAT_LINK = "aside.sidebar a[href='/driver/chat']";
        public static final String DELIVERIES_LINK = "aside.sidebar a[href='/driver/deliveries']";
    }

    public static final class Chat {
        private Chat() {
        }

        public static final String CONVERSATION_ITEMS = "button.conversation-item";
        public static final String THREAD = "section.thread-panel";
        public static final String THREAD_TITLE = "section.thread-panel .thread-title strong";
        public static final String ONLINE_DOT = "section.thread-panel .thread-header .online-dot";
        public static final String CONNECTED = "section.thread-panel .connection-state[data-state='connected']";
        public static final String MESSAGE_INPUT = "input[aria-label='Message']";
        public static final String SEND_BUTTON = "button[aria-label='Send message']";
        public static final String MESSAGES = ".thread-messages .message-bubble";
    }
}
