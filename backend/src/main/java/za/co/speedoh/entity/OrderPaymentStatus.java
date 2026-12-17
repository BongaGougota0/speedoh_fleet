package za.co.speedoh.entity;

public enum OrderPaymentStatus {
    PENDING("pending"),
    REQUEST("request"),
    REVIEW("review"),
    FAILED("failed"),
    CANCELLED("cancelled"),
    SUCCESSFUL("successful");

    private final String value;

    OrderPaymentStatus(String value) {
        this.value = value;
    }

    public String getValue() {
        return value;
    }

    public static OrderPaymentStatus fromValue(String value) {
        return switch (value) {
            case "pending" -> PENDING;
            case "request" -> REQUEST;
            case "review" -> REVIEW;
            case "failed" -> FAILED;
            case "cancelled" -> CANCELLED;
            case "successful" -> SUCCESSFUL;
            default -> throw new IllegalArgumentException("Unknown order payment status: " + value);
        };
    }
}
