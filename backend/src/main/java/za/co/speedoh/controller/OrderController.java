package za.co.speedoh.controller;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import za.co.speedoh.dto.CancelOrderRequest;
import za.co.speedoh.dto.OrderDetailResponse;
import za.co.speedoh.dto.OrderPageResponse;
import za.co.speedoh.dto.OrderSearchRequest;
import za.co.speedoh.dto.UpdateOrderRequest;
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

    @GetMapping("/{id}")
    public OrderDetailResponse findById(@PathVariable Long id) {
        return orderService.findById(id);
    }

    @PutMapping("/{id}")
    public OrderDetailResponse update(@PathVariable Long id,
                                      @Valid @RequestBody UpdateOrderRequest request) {
        return orderService.update(id, request);
    }

    @PostMapping("/{id}/cancel")
    public OrderDetailResponse cancel(@PathVariable Long id,
                                      @Valid @RequestBody CancelOrderRequest request) {
        return orderService.cancel(id, request);
    }
}
