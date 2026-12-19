package za.co.speedoh.fleet;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import za.co.speedoh.fleet.model.FleetViewport;

import static org.assertj.core.api.Assertions.assertThat;

class FleetValidationTest {

    private static final double MAX_RADIUS_KM = 50;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void parsesValidViewport() throws Exception {
        var frame = objectMapper.readTree(
                "{\"type\":\"VIEWPORT\",\"latitude\":-26.2041,\"longitude\":28.0473,\"radiusKm\":15}"
        );

        var viewport = FleetValidation.parseViewport(frame, MAX_RADIUS_KM);

        assertThat(viewport).isPresent();
        assertThat(viewport.get()).isEqualTo(new FleetViewport(-26.2041, 28.0473, 15));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"type\":\"VIEWPORT\",\"latitude\":90,\"longitude\":28,\"radiusKm\":15}",
            "{\"type\":\"VIEWPORT\",\"latitude\":-90,\"longitude\":28,\"radiusKm\":15}",
            "{\"type\":\"VIEWPORT\",\"latitude\":-26,\"longitude\":180,\"radiusKm\":15}",
            "{\"type\":\"VIEWPORT\",\"latitude\":-26,\"longitude\":-180,\"radiusKm\":15}",
            "{\"type\":\"VIEWPORT\",\"latitude\":-26,\"longitude\":28,\"radiusKm\":50}"
    })
    void acceptsBoundaryCoordinatesAndRadiusAtMax(String json) throws Exception {
        var frame = objectMapper.readTree(json);

        assertThat(FleetValidation.parseViewport(frame, MAX_RADIUS_KM)).isPresent();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"longitude\":28.0473,\"radiusKm\":15}",
            "{\"latitude\":-26.2041,\"radiusKm\":15}",
            "{\"latitude\":-26.2041,\"longitude\":28.0473}",
            "{\"latitude\":\"-26.2041\",\"longitude\":28.0473,\"radiusKm\":15}",
            "{\"latitude\":-26.2041,\"longitude\":\"28.0473\",\"radiusKm\":15}",
            "{\"latitude\":-26.2041,\"longitude\":28.0473,\"radiusKm\":\"15\"}",
            "{\"latitude\":null,\"longitude\":28.0473,\"radiusKm\":15}",
            "{\"latitude\":-26.2041,\"longitude\":null,\"radiusKm\":15}",
            "{\"latitude\":-26.2041,\"longitude\":28.0473,\"radiusKm\":null}",
            "{\"latitude\":true,\"longitude\":28.0473,\"radiusKm\":15}",
            "{\"latitude\":-26.2041,\"longitude\":28.0473,\"radiusKm\":false}",
            "{\"latitude\":90.0001,\"longitude\":28,\"radiusKm\":15}",
            "{\"latitude\":-90.0001,\"longitude\":28,\"radiusKm\":15}",
            "{\"latitude\":-26,\"longitude\":180.0001,\"radiusKm\":15}",
            "{\"latitude\":-26,\"longitude\":-180.0001,\"radiusKm\":15}",
            "{\"latitude\":-26,\"longitude\":28,\"radiusKm\":0}",
            "{\"latitude\":-26,\"longitude\":28,\"radiusKm\":-1}",
            "{\"latitude\":-26,\"longitude\":28,\"radiusKm\":50.0001}"
    })
    void rejectsMissingNonNumericOutOfRangeAndAboveMaxValues(String json) throws Exception {
        var frame = objectMapper.readTree(json);

        assertThat(FleetValidation.parseViewport(frame, MAX_RADIUS_KM)).isEmpty();
    }

    @Test
    void rejectsNonFiniteNumbers() {
        for (var value : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            var frame = viewportNode(value, 28.0473, 15);
            assertThat(FleetValidation.parseViewport(frame, MAX_RADIUS_KM)).isEmpty();
        }
        for (var value : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            var frame = viewportNode(-26.2041, value, 15);
            assertThat(FleetValidation.parseViewport(frame, MAX_RADIUS_KM)).isEmpty();
        }
        for (var value : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            var frame = viewportNode(-26.2041, 28.0473, value);
            assertThat(FleetValidation.parseViewport(frame, MAX_RADIUS_KM)).isEmpty();
        }
    }

    @Test
    void rejectsNullAndNonObjectNodes() throws Exception {
        assertThat(FleetValidation.parseViewport(null, MAX_RADIUS_KM)).isEmpty();
        assertThat(FleetValidation.parseViewport(objectMapper.readTree("[]"), MAX_RADIUS_KM)).isEmpty();
        assertThat(FleetValidation.parseViewport(objectMapper.readTree("\"viewport\""), MAX_RADIUS_KM))
                .isEmpty();
    }

    private ObjectNode viewportNode(double latitude, double longitude, double radiusKm) {
        var frame = objectMapper.createObjectNode();
        frame.put("type", "VIEWPORT");
        frame.put("latitude", latitude);
        frame.put("longitude", longitude);
        frame.put("radiusKm", radiusKm);
        return frame;
    }
}
