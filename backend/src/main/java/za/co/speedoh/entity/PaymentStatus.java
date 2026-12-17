package za.co.speedoh.entity;

public enum PaymentStatus {
    PENDING("pending"),
    FAILED("failed"),
    REVIEW("review"),
    SUCCESSFUL("successful");

    private final String value;

    PaymentStatus(String value) {
        this.value = value;
    }

    public String getValue() {
        return value;
    }

    public static PaymentStatus fromValue(String value) {
        return switch (value) {
            case "pending" -> PENDING;
            case "failed" -> FAILED;
            case "review" -> REVIEW;
            case "successful" -> SUCCESSFUL;
            default -> throw new IllegalArgumentException("Unknown payment status: " + value);
        };
    }
}
