package automation.testing.speedoh.core;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SeedDirectoryTest {

    @Test
    void mapsSeededOrdersToDrivers() {
        assertOrder("SH0001", 1L, "thabo.mokoena@speedoh.co.za");
        assertOrder("SH0002", 2L, "pieter.vandermerwe@speedoh.co.za");
        assertOrder("SH0003", 3L, "lerato.dlamini@speedoh.co.za");
        assertOrder("SH0005", 5L, "pieter.vandermerwe@speedoh.co.za");
        assertEquals(4, SeedDirectory.ORDERS.size());
        assertTrue(SeedDirectory.ORDERS.stream()
                .noneMatch(order -> order.code().equals("SH0004")));
    }

    @Test
    void firstOrderForDriverReturnsLowestSeededOrder() {
        assertEquals(Optional.of("SH0001"),
                SeedDirectory.firstOrderForDriver("thabo.mokoena@speedoh.co.za")
                        .map(SeedDirectory.OrderAssignment::code));
        assertEquals(Optional.of("SH0002"),
                SeedDirectory.firstOrderForDriver("pieter.vandermerwe@speedoh.co.za")
                        .map(SeedDirectory.OrderAssignment::code));
        assertEquals(Optional.of("SH0003"),
                SeedDirectory.firstOrderForDriver("lerato.dlamini@speedoh.co.za")
                        .map(SeedDirectory.OrderAssignment::code));
    }

    @Test
    void unknownDriverReturnsEmpty() {
        assertTrue(SeedDirectory.firstOrderForDriver("unknown@speedoh.co.za").isEmpty());
        assertTrue(SeedDirectory.firstOrderForDriver("admin@speedoh.co.za").isEmpty());
        assertTrue(SeedDirectory.firstOrderForDriver(null).isEmpty());
        assertTrue(SeedDirectory.firstOrderForDriver("  ").isEmpty());
    }

    @Test
    void displayNamesMatchSeededUsers() {
        assertEquals(Optional.of("Admin Account"),
                SeedDirectory.displayName("admin@speedoh.co.za"));
        assertEquals(Optional.of("Thabo Mokoena"),
                SeedDirectory.displayName("thabo.mokoena@speedoh.co.za"));
        assertEquals(Optional.of("Pieter van der Merwe"),
                SeedDirectory.displayName("pieter.vandermerwe@speedoh.co.za"));
        assertEquals(Optional.of("Lerato Dlamini"),
                SeedDirectory.displayName("lerato.dlamini@speedoh.co.za"));
        assertTrue(SeedDirectory.displayName("unknown@speedoh.co.za").isEmpty());
        assertTrue(SeedDirectory.displayName(null).isEmpty());
    }

    private static void assertOrder(String code, Long id, String driverEmail) {
        var order = SeedDirectory.ORDERS.stream()
                .filter(candidate -> candidate.code().equals(code))
                .findFirst()
                .orElseThrow();
        assertEquals(id, order.id());
        assertEquals(driverEmail, order.driverEmail());
        assertTrue(SeedDirectory.firstOrderForDriver(driverEmail).isPresent());
    }
}
