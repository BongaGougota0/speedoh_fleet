package za.co.speedoh.entity;

public enum DeliveryStatus {
    PENDING("pending"),
    COMPLETED("completed");

    private final String value;

    DeliveryStatus(String value) {
        this.value = value;
    }

    public String getValue() {
        return value;
    }

    public static DeliveryStatus fromValue(String value) {
        return switch (value) {
            case "pending" -> PENDING;
            case "completed" -> COMPLETED;
            default -> throw new IllegalArgumentException("Unknown delivery status: " + value);
        };
    }
}
