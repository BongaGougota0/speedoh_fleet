package za.co.speedoh.entity;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import java.util.Objects;

@Converter
public class DeliveryStatusConverter implements AttributeConverter<DeliveryStatus, String> {

    @Override
    public String convertToDatabaseColumn(DeliveryStatus attribute) {
        return Objects.isNull(attribute) ? null : attribute.getValue();
    }

    @Override
    public DeliveryStatus convertToEntityAttribute(String dbData) {
        return Objects.isNull(dbData) ? null : DeliveryStatus.fromValue(dbData);
    }
}
