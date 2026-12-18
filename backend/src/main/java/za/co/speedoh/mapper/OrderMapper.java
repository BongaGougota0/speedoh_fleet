package za.co.speedoh.mapper;

import za.co.speedoh.dto.OrderDetailResponse;
import za.co.speedoh.dto.OrderResponse;
import za.co.speedoh.entity.Order;

import java.util.List;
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

    public static OrderDetailResponse toDetailResponse(Order order) {
        var user = order.getUser();
        var driver = order.getDriver();
        var packageType = order.getPackageType();
        var paymentMethod = order.getPaymentMethod();
        return new OrderDetailResponse(
                order.getId(),
                order.getCode(),
                user.getName(),
                user.getEmail(),
                user.getPhone(),
                order.getPaymentStatus().getValue(),
                Objects.isNull(driver) ? null : driver.getId(),
                Objects.isNull(driver) ? null : driver.getName(),
                Objects.isNull(packageType) ? null : packageType.getId(),
                Objects.isNull(packageType) ? null : packageType.getName(),
                Objects.isNull(paymentMethod) ? null : paymentMethod.getName(),
                order.getSubTotal(),
                order.getDiscount(),
                order.getDeliveryFee(),
                order.getCommission(),
                order.getTotal(),
                order.getPickupDate(),
                order.getPickupTime(),
                order.getDeliveryDate(),
                order.getDeliveryTime(),
                order.getWeight(),
                order.getWidth(),
                order.getLength(),
                order.getHeight(),
                order.isPayer(),
                order.getNote(),
                order.getReason(),
                order.getCreatedAt(),
                order.getUpdatedAt(),
                List.of()
        );
    }
}
