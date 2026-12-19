package za.co.speedoh.chat;

import za.co.speedoh.exceptions.ChatAccessDeniedException;

import java.util.Collection;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

public enum ChatRole {
    ADMIN("admin"),
    DRIVER("driver");

    private final String value;

    ChatRole(String value) {
        this.value = value;
    }

    public String value() {
        return value;
    }

    public static ChatRole resolve(Collection<String> roles) {
        var normalized = Objects.isNull(roles)
                ? Set.<String>of()
                : roles.stream()
                        .filter(Objects::nonNull)
                        .map(role -> role.trim()
                                .toLowerCase(Locale.ROOT))
                        .filter(role -> !role.isEmpty())
                        .collect(Collectors.toSet());
        if (normalized.contains(ADMIN.value)) {
            return ADMIN;
        }
        if (normalized.contains(DRIVER.value)) {
            return DRIVER;
        }
        throw new ChatAccessDeniedException();
    }
}
