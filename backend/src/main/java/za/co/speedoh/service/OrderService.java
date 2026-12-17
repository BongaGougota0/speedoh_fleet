package za.co.speedoh.service;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import za.co.speedoh.dto.OrderPageResponse;
import za.co.speedoh.dto.OrderSearchRequest;
import za.co.speedoh.entity.Order;
import za.co.speedoh.mapper.OrderMapper;
import za.co.speedoh.repository.OrderRepository;
import za.co.speedoh.repository.OrderSpecifications;

import java.util.Objects;
import java.util.Optional;

@Service
public class OrderService {

    private static final int DEFAULT_PAGE = 0;
    private static final int DEFAULT_SIZE = 10;

    private final OrderRepository orderRepository;

    public OrderService(OrderRepository orderRepository) {
        this.orderRepository = orderRepository;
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
}
