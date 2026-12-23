package automation.testing.speedoh.models;

import automation.testing.speedoh.dto.ImageReport;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Objects;

@Converter
public class ImageReportListConverter implements AttributeConverter<List<ImageReport>, String> {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final TypeReference<List<ImageReport>> TYPE = new TypeReference<>() {
    };

    @Override
    public String convertToDatabaseColumn(List<ImageReport> attribute) {
        if (Objects.isNull(attribute) || attribute.isEmpty()) {
            return "[]";
        }
        try {
            return MAPPER.writeValueAsString(attribute);
        } catch (JacksonException ex) {
            throw new IllegalStateException("Unable to serialize report screenshots", ex);
        }
    }

    @Override
    public List<ImageReport> convertToEntityAttribute(String dbData) {
        if (Objects.isNull(dbData) || dbData.isBlank()) {
            return List.of();
        }
        try {
            var parsed = MAPPER.readValue(dbData, TYPE);
            if (Objects.isNull(parsed)) {
                return List.of();
            }
            return List.copyOf(parsed);
        } catch (JacksonException ex) {
            throw new IllegalStateException("Unable to deserialize report screenshots", ex);
        }
    }
}
