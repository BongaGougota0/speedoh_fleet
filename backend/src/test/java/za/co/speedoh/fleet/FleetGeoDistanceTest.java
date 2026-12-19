package za.co.speedoh.fleet;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class FleetGeoDistanceTest {

    @Test
    void computesKnownHaversineDistances() {
        assertThat(FleetGeoDistance.distanceKm(0, 0, 0, 0)).isZero();
        assertThat(FleetGeoDistance.distanceKm(0, 0, 0, 1)).isCloseTo(111.195, within(0.01));
        assertThat(FleetGeoDistance.distanceKm(0, 0, 1, 0)).isCloseTo(111.195, within(0.01));
        assertThat(FleetGeoDistance.distanceKm(-26.2041, 28.0473, -33.9249, 18.4241))
                .isCloseTo(1262.2, within(5.0));
    }

    @Test
    void distanceIsSymmetric() {
        var first = FleetGeoDistance.distanceKm(-26.2041, 28.0473, -33.9249, 18.4241);
        var second = FleetGeoDistance.distanceKm(-33.9249, 18.4241, -26.2041, 28.0473);

        assertThat(first).isCloseTo(second, within(0.000001));
    }

    @Test
    void radiusCheckIncludesBoundaryAndExcludesBeyond() {
        var centerLatitude = -26.2041;
        var centerLongitude = 28.0473;
        var targetLatitude = -26.1041;
        var targetLongitude = 28.0473;
        var distance = FleetGeoDistance.distanceKm(
                centerLatitude,
                centerLongitude,
                targetLatitude,
                targetLongitude
        );

        assertThat(distance).isCloseTo(11.12, within(0.1));
        assertThat(FleetGeoDistance.isWithinRadius(
                centerLatitude,
                centerLongitude,
                targetLatitude,
                targetLongitude,
                distance
        )).isTrue();
        assertThat(FleetGeoDistance.isWithinRadius(
                centerLatitude,
                centerLongitude,
                targetLatitude,
                targetLongitude,
                distance - 0.000001
        )).isFalse();
        assertThat(FleetGeoDistance.isWithinRadius(
                centerLatitude,
                centerLongitude,
                centerLatitude,
                centerLongitude,
                0
        )).isTrue();
    }
}
