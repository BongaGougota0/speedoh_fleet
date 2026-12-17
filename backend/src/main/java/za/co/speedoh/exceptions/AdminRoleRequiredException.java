package za.co.speedoh.exceptions;

public class AdminRoleRequiredException extends RuntimeException {

    public AdminRoleRequiredException() {
        super("Admin access required");
    }
}
