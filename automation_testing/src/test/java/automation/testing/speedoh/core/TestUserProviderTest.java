package automation.testing.speedoh.core;

import automation.testing.speedoh.config.SimulationConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TestUserProviderTest {

    @TempDir
    Path tempDir;

    @Test
    void parsesSeededCsvAccounts() throws IOException {
        var provider = new TestUserProvider(configFor("src/main/resources/users.csv", "csv"));

        var users = provider.provision();

        assertEquals(4, users.size());
        var emails = users.stream()
                .map(TestUser::email)
                .collect(Collectors.toSet());
        assertEquals(
                Set.of(
                        "admin@speedoh.co.za",
                        "thabo.mokoena@speedoh.co.za",
                        "pieter.vandermerwe@speedoh.co.za",
                        "lerato.dlamini@speedoh.co.za"
                ),
                emails);
        assertTrue(users.stream().allMatch(user -> user.password().equals("Speedoh@123")));
        var admin = users.stream()
                .filter(user -> user.email().equals("admin@speedoh.co.za"))
                .findFirst()
                .orElseThrow();
        assertEquals("admin", admin.role());
        assertEquals(3, users.stream()
                .filter(user -> user.role().equals("driver"))
                .count());
    }

    @Test
    void fallsBackToClasspathCsvWhenPathIsMissing() throws IOException {
        var provider = new TestUserProvider(configFor("does/not/exist/users.csv", "csv"));

        var users = provider.provision();

        assertEquals(4, users.size());
        assertTrue(users.stream().anyMatch(user -> user.email().equals("admin@speedoh.co.za")));
    }

    @Test
    void parsesBlankLinesAndNormalizesRoleCase() throws IOException {
        var csv = tempDir.resolve("users.csv");
        Files.writeString(csv, """

                email,password,role

                 thabo@example.com , secret , DRIVER

                admin@example.com,secret,ADMIN
                """);

        var users = new TestUserProvider(configFor(csv.toString(), "csv")).provision();

        assertEquals(
                List.of(
                        new TestUser("thabo@example.com", "secret", "driver"),
                        new TestUser("admin@example.com", "secret", "admin")
                ),
                users
        );
    }

    @Test
    void rejectsDuplicateEmailIgnoringCase() throws IOException {
        var csv = tempDir.resolve("duplicate.csv");
        Files.writeString(csv, """
                email,password,role
                duplicate@example.com,secret,driver
                DUPLICATE@example.com,secret,driver
                """);

        var provider = new TestUserProvider(configFor(csv.toString(), "csv"));

        assertThrows(IllegalArgumentException.class, provider::provision);
    }

    @Test
    void rejectsBlankEmail() throws IOException {
        var csv = tempDir.resolve("blank-email.csv");
        Files.writeString(csv, """
                email,password,role
                ,secret,driver
                """);

        var provider = new TestUserProvider(configFor(csv.toString(), "csv"));

        assertThrows(IllegalArgumentException.class, provider::provision);
    }

    @Test
    void rejectsInvalidHeaderAndColumnCount() throws IOException {
        var badHeader = tempDir.resolve("bad-header.csv");
        Files.writeString(badHeader, """
                email,password
                user@example.com,secret
                """);
        assertThrows(IllegalArgumentException.class,
                () -> new TestUserProvider(configFor(badHeader.toString(), "csv")).provision());

        var badColumns = tempDir.resolve("bad-columns.csv");
        Files.writeString(badColumns, """
                email,password,role
                user@example.com,secret
                """);
        assertThrows(IllegalArgumentException.class,
                () -> new TestUserProvider(configFor(badColumns.toString(), "csv")).provision());
    }

    @Test
    void rejectsUnsupportedOrRegisterMode() {
        var registerProvider = new TestUserProvider(configFor("unused.csv", "register"));
        var otherProvider = new TestUserProvider(configFor("unused.csv", "other"));

        assertThrows(UnsupportedOperationException.class, registerProvider::provision);
        assertThrows(UnsupportedOperationException.class, otherProvider::provision);
    }

    private static SimulationConfig configFor(String csvPath, String mode) {
        var properties = new Properties();
        properties.setProperty("users.mode", mode);
        properties.setProperty("users.csv", csvPath);
        return new SimulationConfig(properties);
    }
}
