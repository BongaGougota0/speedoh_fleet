package za.co.speedoh.chat.model;

public record ErrorFrame(String type,
                         String code,
                         String message) {

    public static ErrorFrame of(String code, String message) {
        return new ErrorFrame("ERROR", code, message);
    }
}
