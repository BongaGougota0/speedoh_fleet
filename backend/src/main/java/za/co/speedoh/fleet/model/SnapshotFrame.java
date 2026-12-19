package za.co.speedoh.fleet.model;

import java.util.List;

public record SnapshotFrame(String type,
                            List<FleetLocation> locations) {

    public static SnapshotFrame of(List<FleetLocation> locations) {
        return new SnapshotFrame("SNAPSHOT", List.copyOf(locations));
    }
}
