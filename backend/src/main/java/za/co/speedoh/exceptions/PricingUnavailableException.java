package za.co.speedoh.exceptions;

public class PricingUnavailableException extends RuntimeException {

    public PricingUnavailableException() {
        super("No active pricing available for the selected delivery zone and package type");
    }
}
