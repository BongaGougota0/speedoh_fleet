package automation.testing.speedoh.core;

import automation.testing.speedoh.config.SimulationConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

public final class TestUserProvider {

    private static final Logger log = LoggerFactory.getLogger(TestUserProvider.class);
    private static final List<String> EXPECTED_HEADER = List.of("email", "password", "role");
    private static final String CLASSPATH_CSV = "/users.csv";

    private final SimulationConfig cfg;

    public TestUserProvider(SimulationConfig cfg) {
        this.cfg = cfg;
    }

    public List<TestUser> provision() throws IOException {
        var mode = cfg.str("users.mode");
        if (!"csv".equalsIgnoreCase(mode)) {
            throw new UnsupportedOperationException(
                    "Unsupported users.mode '" + mode + "'; only 'csv' is supported");
        }
        var users = parse(readCsvLines());
        var seen = new HashSet<String>();
        for (var user : users) {
            var key = user.email().toLowerCase(Locale.ROOT);
            if (!seen.add(key)) {
                throw new IllegalArgumentException("Duplicate user email in users.csv: " + user.email());
            }
        }
        log.info("Provisioned {} unique users", users.size());
        return users;
    }

    private List<String> readCsvLines() throws IOException {
        var path = Path.of(cfg.str("users.csv"));
        if (Files.isRegularFile(path)) {
            return Files.readAllLines(path, StandardCharsets.UTF_8);
        }
        try (InputStream in = TestUserProvider.class.getResourceAsStream(CLASSPATH_CSV)) {
            if (Objects.isNull(in)) {
                throw new IllegalStateException(
                        "users.csv not found at " + path + " or on the classpath");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8)
                    .lines()
                    .toList();
        }
    }

    private List<TestUser> parse(List<String> rawLines) {
        var lines = rawLines.stream()
                .map(String::trim)
                .filter(line -> !line.isEmpty())
                .toList();
        if (lines.isEmpty()) {
            throw new IllegalArgumentException("users.csv is empty");
        }
        var rawHeader = lines.get(0);
        var header = splitColumns(rawHeader)
                .stream()
                .map(column -> column.toLowerCase(Locale.ROOT))
                .toList();
        if (!EXPECTED_HEADER.equals(header)) {
            throw new IllegalArgumentException(
                    "users.csv header must be email,password,role but was: " + rawHeader);
        }
        var users = new ArrayList<TestUser>();
        for (var index = 1; index < lines.size(); index++) {
            var columns = splitColumns(lines.get(index));
            if (columns.size() != EXPECTED_HEADER.size()) {
                throw new IllegalArgumentException(
                        "Invalid users.csv row " + (index + 1) + ": expected "
                                + EXPECTED_HEADER.size() + " columns");
            }
            var email = columns.get(0);
            var password = columns.get(1);
            var role = columns.get(2).toLowerCase(Locale.ROOT);
            if (email.isEmpty() || password.isEmpty() || role.isEmpty()) {
                throw new IllegalArgumentException("Blank value in users.csv row " + (index + 1));
            }
            users.add(new TestUser(email, password, role));
        }
        return users;
    }

    private static List<String> splitColumns(String line) {
        return Arrays.stream(line.split(",", -1))
                .map(String::trim)
                .toList();
    }
}
