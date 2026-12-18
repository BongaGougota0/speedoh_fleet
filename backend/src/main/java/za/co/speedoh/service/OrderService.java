package za.co.speedoh.service;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import za.co.speedoh.dto.CancelOrderRequest;
import za.co.speedoh.dto.OrderDetailResponse;
import za.co.speedoh.dto.OrderPageResponse;
import za.co.speedoh.dto.OrderSearchRequest;
import za.co.speedoh.dto.UpdateOrderRequest;
import za.co.speedoh.entity.ModelHasRole;
import za.co.speedoh.entity.Order;
import za.co.speedoh.entity.OrderImage;
import za.co.speedoh.entity.OrderPaymentStatus;
import za.co.speedoh.entity.User;
import za.co.speedoh.exceptions.InvalidOrderStateException;
import za.co.speedoh.exceptions.ResourceNotFoundException;
import za.co.speedoh.mapper.OrderMapper;
import za.co.speedoh.repository.OrderImageRepository;
import za.co.speedoh.repository.OrderRepository;
import za.co.speedoh.repository.OrderSpecifications;
import za.co.speedoh.repository.OrderStopRepository;
import za.co.speedoh.repository.RoleRepository;
import za.co.speedoh.repository.UserRepository;

import java.util.Objects;
import java.util.Optional;

@Service
public class OrderService {

    private static final int DEFAULT_PAGE = 0;
    private static final int DEFAULT_SIZE = 10;
    private static final String DRIVER_ROLE = "driver";
    private static final String GUARD_NAME = "web";

    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final OrderStopRepository orderStopRepository;
    private final OrderImageRepository orderImageRepository;

    public OrderService(OrderRepository orderRepository,
                        UserRepository userRepository,
                        RoleRepository roleRepository,
                        OrderStopRepository orderStopRepository,
                        OrderImageRepository orderImageRepository) {
        this.orderRepository = orderRepository;
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.orderStopRepository = orderStopRepository;
        this.orderImageRepository = orderImageRepository;
    }

    @Transactional(readOnly = true)
    public OrderPageResponse findAll(OrderSearchRequest request) {
        var search = Optional.ofNullable(request.search())
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .orElse(null);
        var page = Objects.isNull(request.page()) ? DEFAULT_PAGE : request.page();
        var size = Objects.isNull(request.size()) ? DEFAULT_SIZE : request.size();
        var specification = Specification.<Order>where(OrderSpecifications.notDeleted())
                .and(OrderSpecifications.matchesSearch(search))
                .and(OrderSpecifications.withDetails());
        var pageable = PageRequest.of(
                page,
                size,
                Sort.by(
                        Sort.Order.desc("createdAt"),
                        Sort.Order.desc("id")
                )
        );
        var result = orderRepository.findAll(specification, pageable);
        var content = result.getContent()
                .stream()
                .map(OrderMapper::toResponse)
                .toList();
        var totalElements = result.getTotalElements();
        var totalPages = (int) Math.ceil((double) totalElements / size);
        return new OrderPageResponse(
                content,
                page,
                size,
                totalElements,
                totalPages
        );
    }

    @Transactional(readOnly = true)
    public OrderDetailResponse findById(Long id) {
        return orderRepository.findDetailedById(id)
                .map(this::toDetailResponse)
                .orElseThrow(() -> new ResourceNotFoundException("Order", id));
    }

    @Transactional
    public OrderDetailResponse update(Long id, UpdateOrderRequest request) {
        var order = orderRepository.findDetailedById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Order", id));
        if (order.getPaymentStatus() == OrderPaymentStatus.CANCELLED) {
            throw new InvalidOrderStateException("Cancelled orders cannot be modified");
        }
        if (Objects.isNull(request.driverId())) {
            order.setDriver(null);
        } else {
            order.setDriver(resolveDriver(request.driverId()));
        }
        order.setPaymentStatus(OrderPaymentStatus.fromValue(request.status()));
        order.setNote(trimToNull(request.note()).orElse(null));
        var savedOrder = orderRepository.saveAndFlush(order);
        return toDetailResponse(savedOrder);
    }

    @Transactional
    public OrderDetailResponse cancel(Long id, CancelOrderRequest request) {
        var order = orderRepository.findDetailedById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Order", id));
        if (order.getPaymentStatus() == OrderPaymentStatus.CANCELLED) {
            throw new InvalidOrderStateException("Order is already cancelled");
        }
        order.setPaymentStatus(OrderPaymentStatus.CANCELLED);
        order.setReason(trimToNull(request.reason()).orElse(null));
        var savedOrder = orderRepository.saveAndFlush(order);
        return toDetailResponse(savedOrder);
    }

    private OrderDetailResponse toDetailResponse(Order order) {
        var stops = orderStopRepository.findByOrderId(order.getId());
        var images = orderImageRepository.findByOrderIdOrderByIdAsc(order.getId())
                .stream()
                .map(OrderImage::getUrl)
                .toList();
        return OrderMapper.toDetailResponse(order, stops, images);
    }

    private User resolveDriver(Long driverId) {
        var role = roleRepository.findByNameAndGuardName(DRIVER_ROLE, GUARD_NAME)
                .orElseThrow(() -> new IllegalStateException("Driver role is not configured"));
        return userRepository.findByIdAndRoleIdAndModelType(driverId, role.getId(), ModelHasRole.USER_MODEL_TYPE)
                .orElseThrow(() -> new ResourceNotFoundException("Driver", driverId));
    }

    private Optional<String> trimToNull(String value) {
        return Optional.ofNullable(value)
                .map(String::trim)
                .filter(trimmed -> !trimmed.isEmpty());
    }
}
