package automation.testing.speedoh.models;

import automation.testing.speedoh.dto.ImageReport;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ImageReportListConverterTest {

    private final ImageReportListConverter converter = new ImageReportListConverter();

    @Test
    void serializesMessageAndImagePath() {
        var json = converter.convertToDatabaseColumn(List.of(new ImageReport("captured", "/tmp/a.png")));

        assertTrue(json.contains("\"message\":\"captured\""));
        assertTrue(json.contains("\"imagePath\":\"/tmp/a.png\""));
    }

    @Test
    void roundTripPreservesOrder() {
        var reports = List.of(
                new ImageReport("first", "/tmp/first.png"),
                new ImageReport("second", "/tmp/second.png"),
                new ImageReport("third", "/tmp/third.png")
        );

        var json = converter.convertToDatabaseColumn(reports);

        assertEquals(reports, converter.convertToEntityAttribute(json));
    }

    @Test
    void nullAndEmptySerializeToEmptyArray() {
        assertEquals("[]", converter.convertToDatabaseColumn(null));
        assertEquals("[]", converter.convertToDatabaseColumn(List.of()));
    }

    @Test
    void blankDatabaseValueDeserializesToEmptyList() {
        assertEquals(List.of(), converter.convertToEntityAttribute(null));
        assertEquals(List.of(), converter.convertToEntityAttribute(""));
        assertEquals(List.of(), converter.convertToEntityAttribute("   "));
    }

    @Test
    void emptyArrayDeserializesToEmptyList() {
        assertEquals(List.of(), converter.convertToEntityAttribute("[]"));
    }

    @Test
    void invalidJsonFails() {
        assertThrows(IllegalStateException.class,
                () -> converter.convertToEntityAttribute("not-json"));
    }
}
