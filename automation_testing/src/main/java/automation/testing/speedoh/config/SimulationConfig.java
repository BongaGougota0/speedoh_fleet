package automation.testing.speedoh.config;

import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Properties;

public final class SimulationConfig {

    private static final String CONFIG_RESOURCE = "/config.properties";

    private final Properties properties;

    public SimulationConfig() throws IOException {
        this(readClasspathProperties());
    }

    public SimulationConfig(Properties properties) {
        this.properties = new Properties();
        if (Objects.nonNull(properties)) {
            this.properties.putAll(properties);
        }
    }

    public static SimulationConfig load() throws IOException {
        return new SimulationConfig();
    }

    private static Properties readClasspathProperties() throws IOException {
        var loaded = new Properties();
        try (InputStream in = SimulationConfig.class.getResourceAsStream(CONFIG_RESOURCE)) {
            if (Objects.isNull(in)) {
                throw new IOException("config.properties not found on classpath");
            }
            loaded.load(in);
        }
        return loaded;
    }

    public String str(String key) {
        var value = properties.getProperty(key);
        if (Objects.isNull(value) || value.isBlank()) {
            throw new IllegalStateException("Missing config key: " + key);
        }
        return value.trim();
    }

    public String str(String key, String defaultValue) {
        var value = properties.getProperty(key);
        if (Objects.isNull(value) || value.isBlank()) {
            return defaultValue;
        }
        return value.trim();
    }

    public int asInt(String key) {
        return Integer.parseInt(str(key));
    }

    public int asInt(String key, int defaultValue) {
        var value = properties.getProperty(key);
        if (Objects.isNull(value) || value.isBlank()) {
            return defaultValue;
        }
        return Integer.parseInt(value.trim());
    }

    public long asLong(String key) {
        return Long.parseLong(str(key));
    }

    public long asLong(String key, long defaultValue) {
        var value = properties.getProperty(key);
        if (Objects.isNull(value) || value.isBlank()) {
            return defaultValue;
        }
        return Long.parseLong(value.trim());
    }

    public double asDouble(String key) {
        return Double.parseDouble(str(key));
    }

    public double asDouble(String key, double defaultValue) {
        var value = properties.getProperty(key);
        if (Objects.isNull(value) || value.isBlank()) {
            return defaultValue;
        }
        return Double.parseDouble(value.trim());
    }

    public boolean asBool(String key) {
        return Boolean.parseBoolean(str(key));
    }

    public boolean asBool(String key, boolean defaultValue) {
        var value = properties.getProperty(key);
        if (Objects.isNull(value) || value.isBlank()) {
            return defaultValue;
        }
        return Boolean.parseBoolean(value.trim());
    }

    public String adminBaseUrl() {
        return str("app.adminBaseUrl");
    }

    public String portalBaseUrl() {
        return str("app.portalBaseUrl");
    }

    public String loginPath() {
        return str("app.loginPath");
    }

    public String apiBaseUrl() {
        return str("api.baseUrl");
    }

    public String usersMode() {
        return str("users.mode");
    }

    public String usersCsvPath() {
        return str("users.csv");
    }

    public String usersPassword() {
        return str("users.password", "");
    }

    public boolean headless() {
        return asBool("sim.headless", true);
    }

    public long defaultTimeoutMillis() {
        return asLong("sim.defaultTimeoutMillis", 20_000L);
    }

    public long durationMillis() {
        return asLong("sim.durationMillis", 300_000L);
    }

    public long tickMillis() {
        return asLong("sim.tickMillis", 2_000L);
    }

    public double stepMeters() {
        return asDouble("sim.stepMeters", 40.0);
    }

    public long staggerMillis() {
        return asLong("sim.staggerMillis", 0L);
    }

    public int concurrency() {
        return asInt("sim.concurrency", 1);
    }

    public List<String> chatDriverEmails() {
        return csvList("scenario.chat.drivers", "");
    }

    public List<String> chatDrivers() {
        return chatDriverEmails();
    }

    public String chatAdminMessage() {
        return str("scenario.chat.adminMessage", "Automation admin chat check");
    }

    public String chatDriverMessage() {
        return str("scenario.chat.driverMessage", "Automation driver chat check");
    }

    public long chatPresenceTimeoutMillis() {
        return asLong("scenario.chat.presenceTimeoutMillis", 30_000L);
    }

    public long chatMessageTimeoutMillis() {
        return asLong("scenario.chat.messageTimeoutMillis", 20_000L);
    }

    public List<String> liveDriverEmails() {
        return csvList("scenario.live.drivers", "");
    }

    /**
     * Legacy/unused: {@code SimulateLiveDriverMonitoring} now starts every driver at the shared
     * route origin. Retained for configuration compatibility.
     */
    public double liveStartSpacingMeters() {
        return asDouble("scenario.live.startSpacingMeters", 120.0);
    }

    public long liveMarkerTimeoutMillis() {
        return asLong("scenario.live.markerTimeoutMillis", 30_000L);
    }

    public long liveMovementDurationMillis() {
        return asLong("scenario.live.movementDurationMillis", 60_000L);
    }

    public long liveUpdateTimeoutMillis() {
        return asLong("scenario.live.updateTimeoutMillis", 45_000L);
    }

    public List<double[]> waypoints() {
        return Arrays.stream(str("route.waypoints").split(";"))
                .map(String::trim)
                .filter(part -> !part.isEmpty())
                .map(SimulationConfig::parseWaypoint)
                .toList();
    }

    private List<String> csvList(String key, String defaultValue) {
        return Arrays.stream(str(key, defaultValue).split(","))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .toList();
    }

    private static double[] parseWaypoint(String part) {
        var coordinates = part.split(",");
        if (coordinates.length != 2) {
            throw new IllegalStateException("Invalid route waypoint: " + part);
        }
        try {
            return new double[]{
                    Double.parseDouble(coordinates[0].trim()),
                    Double.parseDouble(coordinates[1].trim())
            };
        } catch (NumberFormatException ex) {
            throw new IllegalStateException("Invalid route waypoint: " + part, ex);
        }
    }
}
