package za.co.speedoh.chat;

import za.co.speedoh.exceptions.InvalidChatRoomException;

import java.util.Objects;
import java.util.regex.Pattern;

public final class ChatValidation {

    private static final Pattern ROOM_ID_PATTERN = Pattern.compile("^[a-zA-Z0-9_-]{1,64}$");
    private static final Pattern TICKET_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{32,128}$");

    private ChatValidation() {
    }

    public static boolean isValidRoomId(String roomId) {
        return Objects.nonNull(roomId) && ROOM_ID_PATTERN.matcher(roomId)
                .matches();
    }

    public static String requireValidRoomId(String roomId) {
        if (!isValidRoomId(roomId)) {
            throw new InvalidChatRoomException();
        }
        return roomId;
    }

    public static boolean isValidTicket(String ticket) {
        return Objects.nonNull(ticket) && TICKET_PATTERN.matcher(ticket)
                .matches();
    }

    public static String requireValidUserId(String userId) {
        if (Objects.isNull(userId) || userId.isBlank()) {
            throw new IllegalArgumentException("User id is required");
        }
        return userId;
    }
}
