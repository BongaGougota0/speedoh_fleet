package za.co.speedoh.entity;

public enum RecordStatus {
    ACTIVE("active"),
    INACTIVE("inactive");

    private final String value;

    RecordStatus(String value) {
        this.value = value;
    }

    public String getValue() {
        return value;
    }

    public static RecordStatus fromValue(String value) {
        return switch (value) {
            case "active" -> ACTIVE;
            case "inactive" -> INACTIVE;
            default -> throw new IllegalArgumentException("Unknown record status: " + value);
        };
    }
}
