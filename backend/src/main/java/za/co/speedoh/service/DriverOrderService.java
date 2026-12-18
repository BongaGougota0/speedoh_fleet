package za.co.speedoh.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import za.co.speedoh.dto.DriverOrderResponse;
import za.co.speedoh.entity.DeliveryStatus;
import za.co.speedoh.entity.Order;
import za.co.speedoh.entity.OrderImage;
import za.co.speedoh.entity.OrderPaymentStatus;
import za.co.speedoh.exceptions.InvalidOrderStateException;
import za.co.speedoh.exceptions.ResourceNotFoundException;
import za.co.speedoh.mapper.OrderMapper;
import za.co.speedoh.repository.OrderImageRepository;
import za.co.speedoh.repository.OrderRepository;
import za.co.speedoh.repository.OrderStopRepository;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
public class DriverOrderService {

    private static final Comparator<Order> DRIVER_ORDER_COMPARATOR = Comparator
            .comparingInt((Order order) -> deliverySortKey(order))
            .thenComparing(Order::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(Order::getId, Comparator.reverseOrder());

    private final OrderRepository orderRepository;
    private final OrderStopRepository orderStopRepository;
    private final OrderImageRepository orderImageRepository;

    public DriverOrderService(OrderRepository orderRepository,
                              OrderStopRepository orderStopRepository,
                              OrderImageRepository orderImageRepository) {
        this.orderRepository = orderRepository;
        this.orderStopRepository = orderStopRepository;
        this.orderImageRepository = orderImageRepository;
    }

    @Transactional(readOnly = true)
    public List<DriverOrderResponse> findAssignedOrders(Long driverId) {
        var orders = orderRepository.findDriverOrders(driverId, OrderPaymentStatus.CANCELLED);
        if (orders.isEmpty()) {
            return List.of();
        }
        var orderIds = orders.stream()
                .map(Order::getId)
                .toList();
        var stopsByOrderId = orderStopRepository.findByOrderIds(orderIds)
                .stream()
                .collect(Collectors.groupingBy(stop -> stop.getOrder().getId()));
        var imagesByOrderId = orderImageRepository.findByOrderIdInOrderByIdAsc(orderIds)
                .stream()
                .collect(Collectors.groupingBy(
                        image -> image.getOrder().getId(),
                        Collectors.mapping(OrderImage::getUrl, Collectors.toList())
                ));
        return orders.stream()
                .sorted(DRIVER_ORDER_COMPARATOR)
                .map(order -> OrderMapper.toDriverOrderResponse(
                        order,
                        stopsByOrderId.getOrDefault(order.getId(), List.of()),
                        imagesByOrderId.getOrDefault(order.getId(), List.of())
                ))
                .toList();
    }

    @Transactional
    public DriverOrderResponse complete(Long orderId, Long driverId) {
        var order = orderRepository.findDetailedByIdAndDriverId(orderId, driverId)
                .orElseThrow(() -> new ResourceNotFoundException("Order", orderId));
        if (order.getPaymentStatus() == OrderPaymentStatus.CANCELLED) {
            throw new InvalidOrderStateException("Cancelled orders cannot be completed");
        }
        if (order.getDeliveryStatus() == DeliveryStatus.COMPLETED) {
            throw new InvalidOrderStateException("Order is already completed");
        }
        order.setDeliveryStatus(DeliveryStatus.COMPLETED);
        order.setCompletedAt(LocalDateTime.now().truncatedTo(ChronoUnit.MICROS));
        var savedOrder = orderRepository.saveAndFlush(order);
        var stops = orderStopRepository.findByOrderId(orderId);
        var imageUrls = orderImageRepository.findByOrderIdOrderByIdAsc(orderId)
                .stream()
                .map(OrderImage::getUrl)
                .toList();
        return OrderMapper.toDriverOrderResponse(savedOrder, stops, imageUrls);
    }

    private static int deliverySortKey(Order order) {
        return Objects.nonNull(order.getDeliveryStatus())
                && order.getDeliveryStatus() == DeliveryStatus.COMPLETED ? 1 : 0;
    }
}
