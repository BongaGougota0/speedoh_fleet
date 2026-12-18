package za.co.speedoh.chat.model;

import java.util.List;

public record OnlineUsersFrame(String type,
                               List<String> userIds) {

    public static OnlineUsersFrame of(List<String> userIds) {
        return new OnlineUsersFrame("ONLINE_USERS", List.copyOf(userIds));
    }
}
