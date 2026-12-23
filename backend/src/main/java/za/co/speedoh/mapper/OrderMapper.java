package za.co.speedoh.mapper;

import za.co.speedoh.dto.ClientOrderDetailResponse;
import za.co.speedoh.dto.ClientOrderResponse;
import za.co.speedoh.dto.DriverOrderResponse;
import za.co.speedoh.dto.OrderDetailResponse;
import za.co.speedoh.dto.OrderResponse;
import za.co.speedoh.dto.StopDetailResponse;
import za.co.speedoh.entity.Order;
import za.co.speedoh.entity.OrderStop;

import java.util.List;
import java.util.Objects;

public final class OrderMapper {

    private OrderMapper() {
    }

    public static OrderResponse toResponse(Order order) {
        var paymentMethod = order.getPaymentMethod();
        var driver = order.getDriver();
        return new OrderResponse(
                order.getId(),
                order.getCode(),
                order.getUser().getName(),
                order.getPaymentStatus().getValue(),
                order.getTotal(),
                Objects.isNull(paymentMethod) ? null : paymentMethod.getName(),
                order.getCreatedAt(),
                Objects.isNull(driver) ? null : driver.getId(),
                Objects.isNull(driver) ? null : driver.getName()
        );
    }

    public static OrderDetailResponse toDetailResponse(Order order,
                                                       List<OrderStop> stops,
                                                       List<String> images) {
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
                deliveryStatusValue(order),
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
                order.getCompletedAt(),
                findStopDetail(stops, true),
                findStopDetail(stops, false),
                Objects.isNull(images) ? List.<String>of() : List.copyOf(images)
        );
    }

    public static ClientOrderResponse toClientOrderResponse(Order order) {
        var packageType = order.getPackageType();
        return new ClientOrderResponse(
                order.getId(),
                order.getCode(),
                order.getPaymentStatus().getValue(),
                deliveryStatusValue(order),
                order.getTotal(),
                Objects.isNull(packageType) ? null : packageType.getName(),
                order.getPickupDate(),
                order.getPickupTime(),
                order.getDeliveryDate(),
                order.getDeliveryTime(),
                order.getCompletedAt(),
                order.getCreatedAt()
        );
    }

    public static ClientOrderDetailResponse toClientOrderDetailResponse(Order order,
                                                                       List<OrderStop> stops,
                                                                       List<String> images) {
        var packageType = order.getPackageType();
        var paymentMethod = order.getPaymentMethod();
        return new ClientOrderDetailResponse(
                order.getId(),
                order.getCode(),
                order.getPaymentStatus().getValue(),
                deliveryStatusValue(order),
                Objects.isNull(packageType) ? null : packageType.getId(),
                Objects.isNull(packageType) ? null : packageType.getName(),
                Objects.isNull(paymentMethod) ? null : paymentMethod.getName(),
                order.getSubTotal(),
                order.getDiscount(),
                order.getDeliveryFee(),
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
                findStopDetail(stops, true),
                findStopDetail(stops, false),
                Objects.isNull(images) ? List.<String>of() : List.copyOf(images),
                order.getCompletedAt(),
                order.getCreatedAt(),
                order.getUpdatedAt()
        );
    }

    public static DriverOrderResponse toDriverOrderResponse(Order order,
                                                            List<OrderStop> stops,
                                                            List<String> images) {
        var user = order.getUser();
        var packageType = order.getPackageType();
        var paymentMethod = order.getPaymentMethod();
        return new DriverOrderResponse(
                order.getId(),
                order.getCode(),
                user.getName(),
                user.getPhone(),
                order.getPaymentStatus().getValue(),
                deliveryStatusValue(order),
                Objects.isNull(paymentMethod) ? null : paymentMethod.getName(),
                Objects.isNull(packageType) ? null : packageType.getName(),
                order.getTotal(),
                order.getWeight(),
                order.getPickupDate(),
                order.getPickupTime(),
                order.getDeliveryDate(),
                order.getDeliveryTime(),
                order.getNote(),
                findStopDetail(stops, true),
                findStopDetail(stops, false),
                Objects.isNull(images) ? List.<String>of() : List.copyOf(images),
                order.getCompletedAt(),
                order.getCreatedAt()
        );
    }

    private static String deliveryStatusValue(Order order) {
        return Objects.isNull(order.getDeliveryStatus()) ? null : order.getDeliveryStatus().getValue();
    }

    private static StopDetailResponse findStopDetail(List<OrderStop> stops, boolean first) {
        if (Objects.isNull(stops)) {
            return null;
        }
        return stops.stream()
                .filter(stop -> stop.isFirst() == first)
                .findFirst()
                .map(OrderMapper::toStopDetail)
                .orElse(null);
    }

    private static StopDetailResponse toStopDetail(OrderStop orderStop) {
        var address = orderStop.getStop();
        return new StopDetailResponse(
                orderStop.getName(),
                orderStop.getPhone(),
                Objects.isNull(address) ? null : address.getAddress(),
                orderStop.getNote()
        );
    }
}
