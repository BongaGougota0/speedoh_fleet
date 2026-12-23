package za.co.speedoh.fleet;

import com.fasterxml.jackson.databind.JsonNode;
import za.co.speedoh.fleet.model.FleetViewport;

import java.util.Objects;
import java.util.Optional;

public final class FleetValidation {

    private FleetValidation() {
    }

    public static Optional<FleetViewport> parseViewport(JsonNode frame, double maxRadiusKm) {
        var latitude = readFiniteNumber(frame, "latitude");
        var longitude = readFiniteNumber(frame, "longitude");
        var radiusKm = readFiniteNumber(frame, "radiusKm");
        if (latitude.isEmpty() || longitude.isEmpty() || radiusKm.isEmpty()) {
            return Optional.empty();
        }
        var lat = latitude.get();
        var lng = longitude.get();
        var radius = radiusKm.get();
        if (lat < -90 || lat > 90
                || lng < -180 || lng > 180
                || radius <= 0 || radius > maxRadiusKm) {
            return Optional.empty();
        }
        return Optional.of(new FleetViewport(lat, lng, radius));
    }

    private static Optional<Double> readFiniteNumber(JsonNode frame, String field) {
        if (Objects.isNull(frame)) {
            return Optional.empty();
        }
        var node = frame.get(field);
        if (Objects.isNull(node) || !node.isNumber()) {
            return Optional.empty();
        }
        var value = node.doubleValue();
        if (!Double.isFinite(value)) {
            return Optional.empty();
        }
        return Optional.of(value);
    }
}
