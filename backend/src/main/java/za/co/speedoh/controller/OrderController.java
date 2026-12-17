package za.co.speedoh.controller;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import za.co.speedoh.dto.OrderPageResponse;
import za.co.speedoh.dto.OrderSearchRequest;
import za.co.speedoh.service.OrderService;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @GetMapping
    public OrderPageResponse findAll(@Valid OrderSearchRequest request) {
        return orderService.findAll(request);
    }
}
