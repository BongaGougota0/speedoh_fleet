package za.co.speedoh.entity;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import java.util.Objects;

@Converter
public class RecordStatusConverter implements AttributeConverter<RecordStatus, String> {

    @Override
    public String convertToDatabaseColumn(RecordStatus attribute) {
        return Objects.isNull(attribute) ? null : attribute.getValue();
    }

    @Override
    public RecordStatus convertToEntityAttribute(String dbData) {
        return Objects.isNull(dbData) ? null : RecordStatus.fromValue(dbData);
    }
}
