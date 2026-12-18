package za.co.speedoh.exceptions;

public class AccountAccessDeniedException extends RuntimeException {

    public AccountAccessDeniedException() {
        super("Account has no access");
    }
}
