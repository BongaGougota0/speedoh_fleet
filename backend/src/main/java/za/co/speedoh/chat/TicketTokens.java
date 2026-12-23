package za.co.speedoh.chat;

import java.security.SecureRandom;
import java.util.Base64;

public final class TicketTokens {

    private static final int TICKET_BYTES = 32;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private TicketTokens() {
    }

    public static String generate() {
        var bytes = new byte[TICKET_BYTES];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(bytes);
    }
}
