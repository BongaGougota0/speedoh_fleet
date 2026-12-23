package automation.testing.speedoh.config;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SimulationConfigTest {

    @Test
    void loadsUrlsUsersAndRuntimeValues() throws IOException {
        var cfg = SimulationConfig.load();

        assertEquals("http://localhost:4200", cfg.adminBaseUrl());
        assertEquals("http://localhost:4300", cfg.portalBaseUrl());
        assertEquals("/login", cfg.loginPath());
        assertEquals("http://localhost:9000", cfg.apiBaseUrl());
        assertEquals("csv", cfg.usersMode());
        assertEquals("Speedoh@123", cfg.usersPassword());
        assertEquals("src/main/resources/users.csv", cfg.usersCsvPath());
        assertTrue(cfg.headless());
        assertEquals(20_000L, cfg.defaultTimeoutMillis());
        assertEquals(300_000L, cfg.durationMillis());
        assertEquals(2_000L, cfg.tickMillis());
        assertEquals(40.0, cfg.stepMeters());
        assertEquals(1_500L, cfg.staggerMillis());
        assertEquals(6, cfg.concurrency());
    }

    @Test
    void loadsScenarioKeys() throws IOException {
        var cfg = SimulationConfig.load();

        assertEquals(
                List.of(
                        "thabo.mokoena@speedoh.co.za",
                        "pieter.vandermerwe@speedoh.co.za",
                        "lerato.dlamini@speedoh.co.za"
                ),
                cfg.chatDrivers()
        );
        assertEquals("Automation admin chat check", cfg.chatAdminMessage());
        assertEquals("Automation driver chat check", cfg.chatDriverMessage());
        assertEquals(30_000L, cfg.chatPresenceTimeoutMillis());
        assertEquals(20_000L, cfg.chatMessageTimeoutMillis());
        assertEquals(cfg.chatDrivers(), cfg.liveDriverEmails());
        assertEquals(120.0, cfg.liveStartSpacingMeters());
        assertEquals(30_000L, cfg.liveMarkerTimeoutMillis());
        assertEquals(60_000L, cfg.liveMovementDurationMillis());
        assertEquals(45_000L, cfg.liveUpdateTimeoutMillis());
    }

    @Test
    void loadsWaypoints() throws IOException {
        var cfg = SimulationConfig.load();

        var waypoints = cfg.waypoints();

        assertEquals(7, waypoints.size());
        assertEquals(-26.2041, waypoints.get(0)[0], 1e-9);
        assertEquals(28.0473, waypoints.get(0)[1], 1e-9);
        assertEquals(-26.2080, waypoints.get(3)[0], 1e-9);
        assertEquals(28.0535, waypoints.get(3)[1], 1e-9);
    }

    @Test
    void removedDriftKeysAreAbsent() throws IOException {
        var raw = readConfigResource();

        assertFalse(raw.contains("app.baseUrl="));
        assertFalse(raw.contains("app.postLoginUrl"));
        assertFalse(raw.contains("app.adminPath"));
        assertFalse(raw.contains("api.registerPath"));
        assertFalse(raw.contains("admin.liveUsersPath"));
        assertFalse(raw.contains("admin.token"));
        assertFalse(raw.contains("scenario.mix."));
        assertFalse(raw.contains("scenario.moveMillis"));

        var cfg = SimulationConfig.load();
        assertThrows(IllegalStateException.class, () -> cfg.str("app.baseUrl"));
        assertThrows(IllegalStateException.class, () -> cfg.str("admin.token"));
    }

    @Test
    void missingKeyThrowsButDefaultsWork() {
        var cfg = new SimulationConfig(new Properties());

        assertThrows(IllegalStateException.class, () -> cfg.str("missing.key"));
        assertEquals("fallback", cfg.str("missing.key", "fallback"));
        assertEquals(7, cfg.asInt("missing.int", 7));
        assertEquals(9L, cfg.asLong("missing.long", 9L));
        assertEquals(1.5, cfg.asDouble("missing.double", 1.5));
        assertTrue(cfg.asBool("missing.bool", true));
        assertFalse(cfg.asBool("missing.bool", false));
        assertTrue(cfg.headless());
        assertEquals(List.of(), cfg.chatDrivers());
        assertEquals(List.of(), cfg.liveDriverEmails());
        assertEquals("Automation admin chat check", cfg.chatAdminMessage());
        assertEquals("Automation driver chat check", cfg.chatDriverMessage());
    }

    @Test
    void propertiesCopyIsIndependentOfInput() {
        var source = new Properties();
        source.setProperty("custom.key", "value");
        var cfg = new SimulationConfig(source);

        source.setProperty("custom.key", "changed");

        assertEquals("value", cfg.str("custom.key"));
    }

    private static String readConfigResource() throws IOException {
        try (var in = SimulationConfigTest.class.getResourceAsStream("/config.properties")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
