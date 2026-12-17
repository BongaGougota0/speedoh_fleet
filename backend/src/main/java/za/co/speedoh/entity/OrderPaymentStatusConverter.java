package za.co.speedoh.entity;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import java.util.Objects;

@Converter
public class OrderPaymentStatusConverter implements AttributeConverter<OrderPaymentStatus, String> {

    @Override
    public String convertToDatabaseColumn(OrderPaymentStatus attribute) {
        return Objects.isNull(attribute) ? null : attribute.getValue();
    }

    @Override
    public OrderPaymentStatus convertToEntityAttribute(String dbData) {
        return Objects.isNull(dbData) ? null : OrderPaymentStatus.fromValue(dbData);
    }
}
