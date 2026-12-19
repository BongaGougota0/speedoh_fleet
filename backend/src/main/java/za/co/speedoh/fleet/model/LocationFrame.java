package za.co.speedoh.fleet.model;

public record LocationFrame(String type,
                            FleetLocation location) {

    public static LocationFrame of(FleetLocation location) {
        return new LocationFrame("LOCATION", location);
    }
}
