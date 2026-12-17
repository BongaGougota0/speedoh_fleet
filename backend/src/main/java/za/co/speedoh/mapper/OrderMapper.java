package za.co.speedoh.mapper;

import za.co.speedoh.dto.OrderResponse;
import za.co.speedoh.entity.Order;

import java.util.Objects;

public final class OrderMapper {

    private OrderMapper() {
    }

    public static OrderResponse toResponse(Order order) {
        var paymentMethod = order.getPaymentMethod();
        return new OrderResponse(
                order.getId(),
                order.getCode(),
                order.getUser().getName(),
                order.getPaymentStatus().getValue(),
                order.getTotal(),
                Objects.isNull(paymentMethod) ? null : paymentMethod.getName(),
                order.getCreatedAt()
        );
    }
}
