package za.co.speedoh.fleet.model;

public record RemovedFrame(String type,
                           Long driverId) {

    public static RemovedFrame of(Long driverId) {
        return new RemovedFrame("REMOVED", driverId);
    }
}
