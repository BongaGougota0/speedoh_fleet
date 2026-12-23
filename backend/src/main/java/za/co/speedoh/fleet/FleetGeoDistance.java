package za.co.speedoh.fleet;

public final class FleetGeoDistance {

    private static final double EARTH_RADIUS_KM = 6371.0088;

    private FleetGeoDistance() {
    }

    public static double distanceKm(double latitudeA,
                                    double longitudeA,
                                    double latitudeB,
                                    double longitudeB) {
        var lat1 = Math.toRadians(latitudeA);
        var lat2 = Math.toRadians(latitudeB);
        var deltaLat = Math.toRadians(latitudeB - latitudeA);
        var deltaLng = Math.toRadians(longitudeB - longitudeA);
        var sinLat = Math.sin(deltaLat / 2);
        var sinLng = Math.sin(deltaLng / 2);
        var a = sinLat * sinLat + Math.cos(lat1) * Math.cos(lat2) * sinLng * sinLng;
        var clamped = Math.min(1.0, a);
        var c = 2 * Math.atan2(Math.sqrt(clamped), Math.sqrt(1 - clamped));
        return EARTH_RADIUS_KM * c;
    }

    public static boolean isWithinRadius(double centerLatitude,
                                         double centerLongitude,
                                         double latitude,
                                         double longitude,
                                         double radiusKm) {
        return distanceKm(centerLatitude, centerLongitude, latitude, longitude) <= radiusKm;
    }
}
